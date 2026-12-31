package dev.p01t3rphone;

import dev.p01t3rphone.EssentialBridge.Chat;
import dev.p01t3rphone.EssentialBridge.Msg;
import dev.p01t3rphone.MineFinderQuestions.Q;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.ChatFormatting;

/**
 * MineFinder: how similar are you and a friend? You pick an Essential friend; they get a request in their DMs
 * (and a clickable line in game chat). You both answer the same 5 questions on your own phones. Answers are
 * sealed first (a hash), then revealed once both have sealed, so neither side can change theirs after seeing
 * the other's. Then both get the same result.
 * <p>
 * Messages carry a tag like {@code ⟦mf:req:ab12cd:1767000000⟧}; the phone turns them into buttons and short
 * status lines instead of showing the code.
 */
final class MineFinder {
    private static final Pattern TAG = Pattern.compile("⟦mf:([a-z]+):([^⟧]*)⟧");   // the old way (before 1.54)
    // system messages: "{minefinder} answered: " then the code written in Braille, which has no letters for Essential's
    // word filter to star out (it starred whole codes before), and reads plainly as the phone's own message
    private static final Pattern SYS = Pattern.compile("\\{(minefinder|chess|earth)\\}([^\u2800-\u28FF]*)([\u2800-\u28FF]+)");

    /** A system message: {@code {app} label: code}. */
    static String sys(String app, String label, String payload) {
        StringBuilder b = new StringBuilder("{").append(app).append("} ").append(label).append(": ");
        for (char ch : payload.toCharArray()) b.append((char) (0x2800 + (ch & 0xFF)));
        return b.toString();
    }

    private static Tag fromPayload(String payload, String label) {
        String[] k = payload.split(":", 2);
        if (k.length < 2 || !k[0].matches("[a-z]+")) return null;
        String[] a = k[1].split(":");
        if (a.length == 0 || !a[0].matches("[a-z0-9]{4,12}")) return null;
        return new Tag(k[0], a[0], a, label, "mf");
    }
    private static final long DAY = 24 * 3600;
    private static final int KEEP = 40;   // comparisons kept
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_minefinder.properties");

    /** {@code app}: "mf" for MineFinder, "ch" for chess with a friend (see ChessOnline). */
    record Tag(String kind, String id, String[] args, String before, String app) {
    }

    static final class Session {
        String id;
        UUID other;
        boolean mine;          // I sent the request
        long time;             // seconds, when it was sent
        int[] my, theirs;
        String salt, theirSeal;
        boolean accepted, declined, sealSent, revSent, announced, seen;

        boolean done() {
            return my != null && theirs != null;
        }

        boolean expired() {
            return !done() && now() - time > DAY;
        }

        boolean live() {
            return !declined && !expired() && !done();
        }

        /** Can I answer yet? (The one asked has to accept first.) */
        boolean canAnswer() {
            return live() && my == null && (mine || accepted);
        }
    }

    private static final Map<String, Session> sessions = new LinkedHashMap<>();
    private static final Map<Long, Long> scanned = new HashMap<>();
    private static final Map<UUID, List<String>> queued = new HashMap<>();
    private static final SecureRandom RNG = new SecureRandom();
    private static boolean loaded, dirty;
    private static int timer;

    private enum View { HOME, PICK, QUIZ, RESULT, SHARE }

    private static View view = View.HOME;
    private static Session open;
    private static final List<Integer> picks = new ArrayList<>();
    private static float scroll, maxScroll, listTop = 31;
    /** Search on the list pages (comparisons, friends, chats to share to). */
    static final TextField search = new TextField(false, 16);

    private MineFinder() {
    }

    static long now() {
        return System.currentTimeMillis() / 1000;
    }

    // ------------------------------------------------------------------ tags

    static Tag parse(String text) {
        if (text != null && text.indexOf('{') >= 0) {   // "{minefinder} answered: ⠎⠑⠁⠇..." (the code in Braille)
            Matcher s = SYS.matcher(text);
            if (s.find()) {
                StringBuilder payload = new StringBuilder();
                for (char ch : s.group(3).toCharArray()) payload.append((char) (ch - 0x2800));
                String label = s.group(2).trim();
                if (label.endsWith(":")) label = label.substring(0, label.length() - 1).trim();
                if (Addons.byId(s.group(1)) != null) return Addons.tag(s.group(1), payload.toString(), label);
                return s.group(1).equals("chess") ? ChessOnline.fromPayload(payload.toString(), label) : fromPayload(payload.toString(), label);
            }
        }
        Tag ch = ChessOnline.parse(text);
        if (ch != null) return ch;
        if (text == null || !text.contains("⟦mf:")) return null;
        Matcher m = TAG.matcher(text);
        if (!m.find()) return null;
        String[] a = m.group(2).split(":");
        if (a.length == 0 || !a[0].matches("[a-z0-9]{4,12}")) return null;
        return new Tag(m.group(1), a[0], a, text.substring(0, m.start()).trim(), "mf");
    }

    /** Text for the chat list, banners and quotes: no codes. */
    static String clean(String text) {
        Tag t = parse(text);
        if (t == null) return text;
        if (t.app.equals("ch")) return ChessOnline.clean(t);
        if (Addons.byId(t.app) != null) return Addons.byId(t.app).chatText(t.kind);
        return switch (t.kind) {
            case "req" -> "wants to see how similar you are (MineFinder)";
            case "acc" -> "Accepted MineFinder";
            case "dec" -> "Declined MineFinder";
            case "seal" -> "Answered MineFinder";
            default -> "MineFinder result";
        };
    }

    /** A short line shown instead of a bubble, or null to show a bubble (requests), or "" to hide it. */
    static String statusLine(Msg m, Tag t) {
        if (t.app.equals("ch")) return ChessOnline.statusLine(m, t);
        String who = m.mine() ? "You" : People.name(m.sender());
        if (Addons.byId(t.app) != null) return Addons.byId(t.app).chatStatus(t.kind, who);
        return switch (t.kind) {
            case "req" -> null;
            case "acc" -> who + " accepted · MineFinder";
            case "dec" -> who + " declined · MineFinder";
            case "seal" -> who + " answered · MineFinder";
            default -> "";
        };
    }

    /** The words in a request bubble. */
    static String requestText(Msg m) {
        Tag t = parse(m.text());
        if (t != null && t.app.equals("ch")) return ChessOnline.requestText(m);
        if (t != null && Addons.byId(t.app) != null) return m.mine() ? "You asked to trade" : People.name(m.sender()) + " " + Addons.byId(t.app).chatText(t.kind);
        return m.mine() ? "You asked to see how similar you are · MineFinder"
                : People.name(m.sender()) + " wants to see how similar you are · MineFinder";
    }

    /** The button under a request bubble: Accept/Decline, Open, or none. */
    static String[] requestButtons(Tag t) {
        if (t.app.equals("ch")) return ChessOnline.requestButtons(t);
        if (Addons.byId(t.app) != null) return Addons.byId(t.app).chatButtons(t.id);
        Session s = sessions.get(t.id);
        if (s == null) return null;
        if (s.declined || s.expired()) return null;
        if (!s.mine && !s.accepted && s.my == null) return new String[]{"Accept", "Decline"};
        return new String[]{s.done() ? "See result" : "Open"};
    }

    static void button(String id, String which) {
        switch (which) {
            case "Accept" -> accept(id);
            case "Decline" -> decline(id);
            default -> openSession(sessions.get(id));
        }
    }

    // ------------------------------------------------------------------ actions

    /** Ask a friend. One request at a time per person. */
    static void request(UUID friend) {
        load();
        for (Session s : sessions.values())
            if (s.other.equals(friend) && s.live()) {
                PhoneUI.toast("Already comparing");
                openSession(s);
                return;
            }
        Session s = new Session();
        s.id = Long.toString(2_821_109_907_456L + RNG.nextLong(80_000_000_000_000L), 36);   // 9 letters and digits
        s.other = friend;
        s.mine = true;
        s.time = now();
        sessions.put(s.id, s);
        String me = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getName().getString() : "Someone";
        send(s, sys("minefinder", me + " wants to see how similar you are (open MineFinder on the phone)", "req:" + s.id + ":" + s.time));
        save();
        PhoneUI.toast("Request sent");
        openSession(s);
    }

    static void accept(String id) {
        load();
        Session s = sessions.get(id);
        if (s == null || !s.live()) {
            PhoneUI.toast(s == null ? "Request not found" : "Request expired");
            return;
        }
        if (!HomeScreen.installed("minefinder")) HomeScreen.setInstalled("minefinder", true);   // answering puts the app on your phone
        if (!s.accepted && !s.mine) {
            s.accepted = true;
            send(s, sys("minefinder", "accepted", "acc:" + id));
            save();
        }
        openSession(s);
    }

    static void decline(String id) {
        Session s = sessions.get(id);
        if (s == null || s.mine || s.declined) return;
        s.declined = true;
        send(s, sys("minefinder", "declined", "dec:" + id));
        save();
        PhoneUI.toast("Declined");
    }

    /** From the clickable line in game chat: take the phone out and go to it. */
    static void fromChat(String id, boolean accept) {
        Phone.show(PhoneUI.Page.MINEFINDER);
        if (accept) accept(id);
        else openSession(sessions.get(id));
    }

    private static void openSession(Session s) {
        if (s == null) return;
        if (PhoneUI.page != PhoneUI.Page.MINEFINDER) PhoneUI.open(PhoneUI.Page.MINEFINDER);
        open = s;
        picks.clear();
        scroll = 0;
        view = s.canAnswer() || !s.done() ? View.QUIZ : View.RESULT;
        if (s.done()) {
            s.seen = true;
            save();
        }
    }

    private static void submit() {
        Session s = open;
        if (s == null || picks.size() < 5 || s.my != null) return;
        s.my = picks.stream().mapToInt(Integer::intValue).toArray();
        byte[] b = new byte[6];
        RNG.nextBytes(b);
        s.salt = HexFormat.of().formatHex(b);
        s.sealSent = true;
        send(s, sys("minefinder", "answered", "seal:" + s.id + ":" + seal(s.id, s.my, s.salt)));
        save();
        step();
    }

    private static String seal(String id, int[] answers, String salt) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest((id + "|" + digits(answers) + "|" + salt).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h, 0, 8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String digits(int[] a) {
        StringBuilder sb = new StringBuilder();
        for (int v : a) sb.append(v);
        return sb.toString();
    }

    private static int[] undigits(String s) {
        if (s == null || !s.matches("[0-3]{5}")) return null;
        int[] a = new int[5];
        for (int i = 0; i < 5; i++) a[i] = s.charAt(i) - '0';
        return a;
    }

    private static void send(Session s, String text) {
        for (Chat c : EssentialBridge.chats)
            if (!c.group() && c.id() >= 0 && s.other.equals(c.with())) {
                if (!EssentialBridge.send(c.id(), text)) PhoneUI.toast("Couldn't send");
                return;
            }
        boolean first = !queued.containsKey(s.other);
        queued.computeIfAbsent(s.other, k -> new ArrayList<>()).add(text);
        if (first) EssentialBridge.createDm(s.other);
    }

    // ------------------------------------------------------------------ reading chats

    /** Every second: read new messages in DMs, send waiting messages, reveal, and tell you what's new. */
    static void tick() {
        if (--timer > 0) return;
        timer = 20;
        load();
        if (!queued.isEmpty()) {
            for (Chat c : EssentialBridge.chats) {
                if (c.group() || c.id() < 0 || c.with() == null) continue;
                List<String> q = queued.remove(c.with());
                if (q != null) for (String t : q) EssentialBridge.send(c.id(), t);
            }
        }
        for (Chat c : EssentialBridge.chats) {
            if (c.group() || c.id() < 0 || c.with() == null) continue;
            Long last = scanned.get(c.id());
            if (last != null && last == c.lastId()) continue;
            scanned.put(c.id(), c.lastId());
            for (Msg m : EssentialBridge.messages(c.id())) read(c, m);
        }
        step();
        if (dirty) save();
    }

    private static void read(Chat c, Msg m) {
        Tag t = parse(m.text());
        if (t == null || !t.app.equals("mf")) return;
        boolean fromMe = m.mine();
        if (!fromMe && !c.with().equals(m.sender())) return;
        Session s = sessions.get(t.id);
        if (t.kind.equals("req")) {
            if (s != null) return;
            s = new Session();
            s.id = t.id;
            s.other = c.with();
            s.mine = fromMe;
            try {
                s.time = Long.parseLong(t.args.length > 1 ? t.args[1] : "0");
            } catch (NumberFormatException e) {
                s.time = 0;
            }
            s.time = Math.min(s.time, now());
            if (sessions.size() >= KEEP && s.time < oldest().time) return;   // an old one from the chat's history, already dropped
            if (!fromMe && !s.expired()) announce(s);
            else s.announced = true;
            sessions.put(s.id, s);
            dirty = true;
            return;
        }
        if (s == null || !s.other.equals(c.with())) return;
        boolean theirs = !fromMe;
        switch (t.kind) {
            case "acc" -> {
                if (theirs && s.mine && !s.accepted) {
                    s.accepted = true;
                    dirty = true;
                }
                if (fromMe && !s.mine) s.accepted = true;
            }
            case "dec" -> {
                if ((theirs && s.mine || fromMe && !s.mine) && !s.declined) {
                    s.declined = true;
                    dirty = true;
                    if (theirs && !s.done()) note(People.name(s.other) + " declined MineFinder", null);
                }
            }
            case "seal" -> {
                if (fromMe) s.sealSent = true;
                else if (t.args.length > 1 && s.theirSeal == null) {
                    s.theirSeal = t.args[1];
                    dirty = true;
                }
            }
            case "rev" -> {
                if (fromMe) s.revSent = true;
                else if (s.theirs == null && s.theirSeal != null && t.args.length > 2) {
                    int[] a = undigits(t.args[1]);
                    if (a != null && seal(s.id, a, t.args[2]).equals(s.theirSeal)) {
                        s.theirs = a;
                        dirty = true;
                    }
                }
            }
            default -> {
            }
        }
    }

    /** Reveal once both have sealed; say when a result is ready. */
    private static void step() {
        for (Session s : sessions.values()) {
            if (s.my != null && s.salt != null && s.theirSeal != null && !s.revSent && !s.declined) {
                s.revSent = true;
                send(s, sys("minefinder", "revealed", "rev:" + s.id + ":" + digits(s.my) + ":" + s.salt));
                dirty = true;
            }
            if (s.done() && !s.seen) {
                s.seen = true;
                dirty = true;
                boolean looking = Phone.held() && PhoneUI.page == PhoneUI.Page.MINEFINDER && open == s;
                if (looking) view = View.RESULT;
                else note("Your MineFinder result with " + People.name(s.other) + " is ready", s.id);
            }
        }
    }

    private static void announce(Session s) {
        s.announced = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Component accept = Component.literal("[Click here to accept]").withStyle(Style.EMPTY.withColor(ChatFormatting.GREEN)
                .withClickEvent(new ClickEvent.RunCommand("/minefinder accept " + s.id))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Open MineFinder"))));
        Component line = Component.literal("[MineFinder] ").withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal(People.name(s.other) + " wants to see how similar they are to you ").withStyle(ChatFormatting.WHITE))
                .append(accept);
        mc.gui.chatListener().handleSystemMessage(line, false);
    }

    private static void note(String text, String openId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Component line = Component.literal("[MineFinder] ").withStyle(ChatFormatting.LIGHT_PURPLE).append(Component.literal(text + " ").withStyle(ChatFormatting.WHITE));
        if (openId != null) line = ((net.minecraft.network.chat.MutableComponent) line).append(Component.literal("[Open]").withStyle(Style.EMPTY.withColor(ChatFormatting.GREEN)
                .withClickEvent(new ClickEvent.RunCommand("/minefinder open " + openId))));
        mc.gui.chatListener().handleSystemMessage(line, false);
    }

    // ------------------------------------------------------------------ results

    static int score(Session s) {
        List<Q> qs = MineFinderQuestions.pick(s.id);
        float sum = 0;
        for (int i = 0; i < 5; i++) {
            int d = Math.abs(s.my[i] - s.theirs[i]);
            sum += d == 0 ? 1 : qs.get(i).scale() && d == 1 ? 0.5F : 0;
        }
        return Math.round(sum / 5 * 100);
    }

    static String label(int pct) {
        return pct >= 90 ? "Two of a kind" : pct >= 70 ? "Very alike" : pct >= 50 ? "Pretty similar" : pct >= 30 ? "A bit different" : "Total opposites";
    }

    // ------------------------------------------------------------------ saving

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (Exception e) {
            return;
        }
        List<Session> list = new ArrayList<>();
        for (String k : p.stringPropertyNames()) {
            String[] f = p.getProperty(k).split("\\|", -1);
            if (f.length < 9) continue;
            try {
                Session s = new Session();
                s.id = k;
                s.other = UUID.fromString(f[0]);
                s.time = Long.parseLong(f[1]);
                s.my = undigits(f[2]);
                s.salt = f[3].isEmpty() ? null : f[3];
                s.theirSeal = f[4].isEmpty() ? null : f[4];
                s.theirs = undigits(f[5]);
                String flags = f[6];
                s.mine = flags.contains("m");
                s.accepted = flags.contains("a");
                s.declined = flags.contains("d");
                s.sealSent = flags.contains("s");
                s.revSent = flags.contains("r");
                s.announced = flags.contains("n");
                s.seen = flags.contains("v");
                list.add(s);
            } catch (Exception ignored) {
            }
        }
        list.sort((a, b) -> Long.compare(a.time, b.time));
        for (Session s : list) sessions.put(s.id, s);
    }

    private static Session oldest() {
        return java.util.Collections.min(sessions.values(), java.util.Comparator.comparingLong(s -> s.time));
    }

    private static void save() {
        dirty = false;
        while (sessions.size() > KEEP) sessions.values().remove(oldest());
        Properties p = new Properties();
        for (Session s : sessions.values()) {
            String flags = (s.mine ? "m" : "") + (s.accepted ? "a" : "") + (s.declined ? "d" : "") + (s.sealSent ? "s" : "")
                    + (s.revSent ? "r" : "") + (s.announced ? "n" : "") + (s.seen ? "v" : "");
            p.setProperty(s.id, String.join("|", s.other.toString(), String.valueOf(s.time), s.my == null ? "" : digits(s.my),
                    s.salt == null ? "" : s.salt, s.theirSeal == null ? "" : s.theirSeal, s.theirs == null ? "" : digits(s.theirs), flags, "", ""));
        }
        try {
            java.io.StringWriter out = new java.io.StringWriter();
            p.store(out, "MineFinder sessions");
            SaveFile.write(FILE, out.toString());
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save MineFinder: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ screens

    static void reset() {
        load();
        view = View.HOME;
        open = null;
        picks.clear();
        scroll = 0;
        search.set("");
    }

    static void left() {
        open = null;
        view = View.HOME;
    }

    /** Back inside the app; false when already on its first page. */
    static boolean back() {
        if (view == View.HOME) return false;
        view = view == View.SHARE ? View.RESULT : View.HOME;
        scroll = 0;
        search.set("");
        return true;
    }

    static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    static void draw(Canvas c) {
        load();
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        c.fill(0, 0, W, 31, Theme.bg, 1);
        PhoneUI.statusBar(c, Theme.txt);
        String title = switch (view) {
            case HOME -> "MineFinder";
            case PICK -> "Compare with";
            case QUIZ -> open != null ? People.name(open.other) : "";
            case RESULT -> "Result";
            case SHARE -> "Share to";
        };
        if (view == View.HOME) c.text(PhoneUI.bold(title), 6, 17, Theme.txt, 1);
        else {
            PhoneUI.backButton(c, "Back", MineFinder::back);
            String t = PhoneUI.fit(c, title, W - 60);
            var b = PhoneUI.bold(t);
            c.text(b, (W - c.width(b)) / 2F, 18, Theme.txt, 1);
        }
        boolean searching = view == View.HOME || view == View.PICK || view == View.SHARE;
        if (searching) {
            PhoneUI.searchBar(c, search, 29);
            listTop = 45;
        } else {
            c.fill(0, 30, W, 31, Theme.line, 2);
            listTop = 31;
        }
        switch (view) {
            case HOME -> home(c);
            case PICK -> pick(c);
            case QUIZ -> quiz(c);
            case RESULT -> result(c);
            case SHARE -> share(c);
        }
    }

    private static void endList(Canvas c, float y) {
        c.noClip();
        int H = PhoneUI.H;
        maxScroll = Math.max(0, y + Math.round(scroll) - H + 2);
        scroll = Math.min(scroll, maxScroll);
        PhoneUI.scrollbar(c, listTop, H, scroll, maxScroll, v -> scroll = v);
    }

    private static boolean button(Canvas c, float x0, float y0, float x1, float y1, String label, boolean primary, Runnable action) {
        boolean hot = PhoneUI.my >= listTop && PhoneUI.hover(x0, y0, x1, y1);
        int bg = primary ? (hot ? Theme.dark(Theme.accent) : Theme.accent) : hot ? Theme.hover : Theme.card;
        c.round(x0, y0, x1, y1, 2, bg, 3);
        String l = PhoneUI.fit(c, label, x1 - x0 - 6);
        c.text(l, Math.round((x0 + x1 - c.width(l)) / 2), Math.round((y0 + y1) / 2 - 4), primary ? 0xFFFFFFFF : Theme.txt);
        c.hit(x0, y0, x1, y1, p -> action.run());
        return hot;
    }

    private static boolean matches(String name) {
        String q = search.get().trim().toLowerCase(java.util.Locale.ROOT);
        return q.isEmpty() || name.toLowerCase(java.util.Locale.ROOT).contains(q);
    }

    private static String state(Session s) {
        if (s.done()) return score(s) + "% · " + label(score(s));
        if (s.declined) return "Declined";
        if (s.expired()) return "Expired";
        if (!s.mine && !s.accepted) return "Wants to compare";
        if (s.my == null) return "Your turn";
        return "Waiting for " + People.name(s.other);
    }

    private static void home(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 24;
        c.clip(listTop, H);
        float y = listTop + 4 - Math.round(scroll);
        button(c, 4, y, W - 4, y + 14, "Compare with someone", true, () -> {
            view = View.PICK;
            scroll = 0;
            search.set("");
        });
        y += 20;
        List<Session> list = new ArrayList<>();
        for (Session s : sessions.values()) if (matches(People.name(s.other))) list.add(s);
        java.util.Collections.reverse(list);   // newest first
        if (list.isEmpty()) {
            String s = search.get().isBlank() ? "No comparisons yet" : "No results";
            c.text(s, (W - c.width(s)) / 2F, y + 10, Theme.mut);
        }
        for (Session s : list) {
            boolean hot = PhoneUI.my >= listTop && PhoneUI.hover(0, y, W, y + row);
            if (hot) c.fill(0, y, W, y + row, Theme.hover, 1);
            c.face(People.skin(s.other), 5, y + 4, 16, 2);
            c.text(PhoneUI.fit(c, People.name(s.other), W - 32), 26, y + 4, Theme.txt);
            boolean todo = s.live() && s.my == null;
            c.text(PhoneUI.fit(c, state(s), W - 32), 26, y + 13, todo ? Theme.accent : Theme.mut);
            c.hit(0, y, W, y + row, p -> {
                if (!s.mine && !s.accepted && s.live()) accept(s.id);
                else openSession(s);
            });
            c.fill(26, y + row - 1, W, y + row, Theme.line, 1);
            y += row;
        }
        endList(c, y);
    }

    private static void pick(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 22;
        c.clip(listTop, H);
        float y = listTop + 2 - Math.round(scroll);
        List<UUID> friends = new ArrayList<>();
        for (UUID f : EssentialBridge.relations(EssentialBridge.Rel.FRIENDS)) if (matches(People.name(f))) friends.add(f);
        if (friends.isEmpty()) {
            String s = search.get().isBlank() ? "Add Essential friends to compare" : "No results";
            c.text(s, (W - c.width(s)) / 2F, H / 2F, Theme.mut);
        }
        for (UUID f : friends) {
            boolean hot = PhoneUI.my >= listTop && PhoneUI.hover(0, y, W, y + row);
            if (hot) c.fill(0, y, W, y + row, Theme.hover, 1);
            c.face(People.skin(f), 5, y + 3, 16, 2);
            String name = People.name(f);
            c.text(PhoneUI.fit(c, name, W - 40), 26, y + 7, Theme.txt);
            if (Seen.has(f)) {   // seen with the phone, so they can answer
                c.exact(true);
                c.image(HeldRender.PHONE_TEX, 26 + Math.min(c.width(name), W - 40) + 3, y + 7, 8, 8, 2);
                c.exact(false);
            }
            c.hit(0, y, W, y + row, p -> request(f));
            c.fill(26, y + row - 1, W, y + row, Theme.line, 1);
            y += row;
        }
        endList(c, y);
    }

    private static void quiz(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        Session s = open;
        if (s == null) {
            view = View.HOME;
            return;
        }
        if (s.done()) {
            view = View.RESULT;
            return;
        }
        float cy = 40;
        c.face(People.skin(s.other), W / 2F - 8, cy, 16, 2);
        cy += 22;
        if (!s.canAnswer()) {   // waiting, declined or expired
            String a = s.declined ? People.name(s.other) + " declined" : s.expired() ? "This request expired"
                    : !s.mine && !s.accepted ? People.name(s.other) + " wants to see how similar you are"
                    : "Waiting for " + People.name(s.other) + " to answer";
            List<String> lines = PhoneUI.wrap(a, W - 16);
            for (String l : lines) {
                c.text(l, (W - c.width(l)) / 2F, cy, Theme.txt);
                cy += 10;
            }
            if (!s.mine && !s.accepted && s.live()) {
                cy += 6;
                float bw = (W - 12) / 2F;
                button(c, 4, cy, 4 + bw, cy + 14, "Accept", true, () -> accept(s.id));
                button(c, 8 + bw, cy, W - 4, cy + 14, "Decline", false, () -> {
                    decline(s.id);
                    view = View.HOME;
                });
            } else if (s.live()) {
                String b = "You'll both get the result";
                c.text(b, (W - c.width(b)) / 2F, cy + 4, Theme.mut);
            }
            return;
        }
        List<Q> qs = MineFinderQuestions.pick(s.id);
        int i = picks.size();
        if (i >= 5) {
            submit();
            return;
        }
        Q q = qs.get(i);
        String n = (i + 1) + " of 5";
        c.text(n, (W - c.width(n)) / 2F, cy, Theme.mut);
        for (int k = 0; k < 5; k++) c.fill(W / 2F - 14 + k * 6, cy + 10, W / 2F - 10 + k * 6, cy + 11, k <= i ? Theme.accent : Theme.line, 2);
        cy += 16;
        for (String l : PhoneUI.wrap(q.text(), W - 12, true)) {
            var b = PhoneUI.bold(l);
            c.text(b, (W - c.width(b)) / 2F, cy, Theme.txt, 1);
            cy += 10;
        }
        cy += 4;
        boolean land = W > H;
        float bh = 15, gap = 3;
        for (int k = 0; k < 4; k++) {
            int idx = k;
            float x0 = land ? 4 + (k % 2) * ((W - 4) / 2F) : 4, x1 = land ? x0 + (W - 12) / 2F : W - 4;
            float y0 = land ? cy + (k / 2) * (bh + gap) : cy + k * (bh + gap);
            button(c, x0, y0, x1, y0 + bh, q.options()[k], false, () -> picks.add(idx));
        }
        if (i > 0) {   // change the last answer
            String u = "Previous";
            float ux = (W - c.width(u)) / 2F, uy = H - 14;
            boolean hot = PhoneUI.hover(ux - 3, uy - 2, ux + c.width(u) + 3, uy + 10);
            c.text(u, ux, uy, hot ? Theme.txt : Theme.mut);
            c.hit(ux - 3, uy - 2, ux + c.width(u) + 3, uy + 10, p -> picks.remove(picks.size() - 1));
        }
    }

    private static void result(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        Session s = open;
        if (s == null || !s.done()) {
            view = s == null ? View.HOME : View.QUIZ;
            return;
        }
        c.clip(31, H);
        float y = 36 - Math.round(scroll);
        UUID me = EssentialBridge.me;
        float cx = W / 2F;
        if (me != null) c.face(People.skin(me), cx - 22, y, 18, 2);
        c.face(People.skin(s.other), cx + 4, y, 18, 2);
        y += 22;
        int pct = score(s);
        String big = pct + "%";
        var bb = PhoneUI.bold(big);
        c.text(bb, cx - c.width(bb), y, Theme.accent, 2);   // double size, so its width counts twice
        y += 19;
        String lab = label(pct);
        c.text(lab, cx - c.width(lab) / 2F, y, Theme.txt);
        y += 14;
        List<Q> qs = MineFinderQuestions.pick(s.id);
        String other = People.name(s.other);
        for (int i = 0; i < 5; i++) {
            Q q = qs.get(i);
            boolean same = s.my[i] == s.theirs[i];
            boolean near = !same && q.scale() && Math.abs(s.my[i] - s.theirs[i]) == 1;
            List<String> lines = PhoneUI.wrap(q.text(), W - 20);
            float h = lines.size() * 9 + 22;
            c.round(4, y, W - 4, y + h, 2, Theme.section, 1);
            c.fill(4, y + 2, 6, y + h - 2, same ? 0xFF4FC22A : near ? 0xFFFED83D : Theme.line, 2);
            float ty = y + 3;
            for (String l : lines) {
                c.text(l, 10, ty, Theme.txt);
                ty += 9;
            }
            c.text(PhoneUI.fit(c, "You: " + q.options()[s.my[i]], W - 18), 10, ty + 1, Theme.mut);
            c.text(PhoneUI.fit(c, other + ": " + q.options()[s.theirs[i]], W - 18), 10, ty + 10, Theme.mut);
            y += h + 3;
        }
        y += 3;
        button(c, 4, y, W - 4, y + 14, "Share", true, () -> {
            view = View.SHARE;
            scroll = 0;
            search.set("");
        });
        y += 20;
        endList(c, y);
    }

    private static void share(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 20;
        Session s = open;
        if (s == null || !s.done()) {
            view = View.HOME;
            return;
        }
        c.clip(listTop, H);
        float y = listTop + 2 - Math.round(scroll);
        int pct = score(s);
        String text = "MineFinder: " + People.name(EssentialBridge.me) + " and " + People.name(s.other) + " are " + pct + "% similar · " + label(pct);
        for (Chat ch : EssentialBridge.chats) {
            if (ch.id() < 0 || !matches(ch.title())) continue;
            boolean hot = PhoneUI.my >= listTop && PhoneUI.hover(0, y, W, y + row);
            if (hot) c.fill(0, y, W, y + row, Theme.hover, 1);
            c.face(People.skin(ch.face()), 5, y + 3, 14, 2);
            c.text(PhoneUI.fit(c, ch.title(), W - 30), 24, y + 6, Theme.txt);
            c.hit(0, y, W, y + row, p -> {
                PhoneUI.toast(EssentialBridge.send(ch.id(), text) ? "Shared" : "Couldn't send");
                view = View.RESULT;
            });
            y += row;
        }
        endList(c, y);
    }
}
