package dev.p01t3rphone;

import dev.p01t3rphone.EssentialBridge.Chat;
import dev.p01t3rphone.EssentialBridge.Msg;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Chess against a friend, through Essential DMs (no server needed). Each message carries a tag like
 * {@code ⟦ch:mv:123456789:4:12280⟧}: digits only (from, to and promotion as 2+2+1 digits, with the move number), so
 * Essential's word filter has nothing to star out. The phone hides the tags: moves don't show in the chat at all.
 */
final class ChessOnline {
    private static final Pattern TAG = Pattern.compile("⟦ch:([a-z]+):([0-9:]*)⟧");
    private static final long DAY = 24 * 3600;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_chess_online.properties");

    static final class Game {
        String id;
        UUID other;
        boolean mine;           // I sent the challenge
        long time;              // seconds, when it was sent
        int you;                // 1 white, -1 black
        List<String> moves = new ArrayList<>();   // UCI, in order
        boolean accepted, declined;
        int resigned;           // 1 I resigned, -1 they did
        final Map<Integer, String> pending = new HashMap<>();   // their moves that came early (this game only)

        boolean expired() {
            return !accepted && !declined && MineFinder.now() - time > DAY;
        }

        /** Still being played (checkmate and draws are worked out from the moves by the app). */
        boolean live() {
            return accepted && !declined && resigned == 0 && end() == ChessGame.End.NONE;
        }

        ChessGame.End end() {
            return board().end();
        }

        ChessGame board() {
            ChessGame g = ChessGame.fromFen(ChessGame.START);
            for (String u : moves) {
                int m = g.parse(u);
                if (m == 0) break;
                g.play(m);
            }
            return g;
        }

        boolean myTurn() {
            return live() && board().side == you;
        }
    }

    private static final Map<String, Game> games = new LinkedHashMap<>();
    private static final Map<Long, Long> scanned = new HashMap<>(), lastIds = new HashMap<>();
    private static int sweep;
    private static final int KEEP = 30;   // games kept
    private static final Map<UUID, List<String>> queued = new HashMap<>();
    private static final SecureRandom RNG = new SecureRandom();
    private static boolean loaded, dirty;
    private static int timer;

    private ChessOnline() {
    }

    // ------------------------------------------------------------------ tags (read by MineFinder's chat hooks)

    static MineFinder.Tag parse(String text) {
        if (text == null || !text.contains("⟦ch:")) return null;
        Matcher m = TAG.matcher(text);
        if (!m.find()) return null;
        String[] a = m.group(2).split(":");
        if (a.length == 0 || !a[0].matches("[0-9]{6,12}")) return null;
        return new MineFinder.Tag(m.group(1), a[0], a, text.substring(0, m.start()).trim(), "ch");
    }

    /** From a "{chess} ..." system message's code: {@code kind:id:args}. */
    static MineFinder.Tag fromPayload(String payload, String label) {
        String[] k = payload.split(":", 2);
        if (k.length < 2 || !k[0].matches("[a-z]+") || !k[1].matches("[0-9:]*")) return null;
        String[] a = k[1].split(":");
        if (a.length == 0 || !a[0].matches("[0-9]{6,12}")) return null;
        return new MineFinder.Tag(k[0], a[0], a, label, "ch");
    }

    static String clean(MineFinder.Tag t) {
        return switch (t.kind()) {
            case "req" -> "wants to play chess";
            case "acc" -> "Accepted chess";
            case "dec" -> "Declined chess";
            case "res" -> "Resigned chess";
            default -> "Played a chess move";
        };
    }

    static String statusLine(Msg m, MineFinder.Tag t) {
        String who = m.mine() ? "You" : People.name(m.sender());
        return switch (t.kind()) {
            case "req" -> null;
            case "acc" -> who + " accepted · Chess";
            case "dec" -> who + " declined · Chess";
            case "res" -> who + " resigned · Chess";
            default -> "";
        };
    }

    static String requestText(Msg m) {
        return m.mine() ? "You challenged them to chess" : People.name(m.sender()) + " challenged you to chess";
    }

    static String[] requestButtons(MineFinder.Tag t) {
        load();
        Game g = games.get(t.id());
        if (g == null || g.declined || g.expired()) return null;
        if (!g.mine && !g.accepted) return new String[]{"Accept", "Decline"};
        return new String[]{"Open"};
    }

    static void button(String id, String which) {
        switch (which) {
            case "Accept" -> accept(id);
            case "Decline" -> decline(id);
            default -> open(games.get(id));
        }
    }

    // ------------------------------------------------------------------ actions

    static List<Game> list() {
        load();
        List<Game> out = new ArrayList<>();
        for (Game g : games.values()) if (!g.declined && !g.expired()) out.add(0, g);   // newest first
        return out;
    }

    /** Challenge a friend; {@code side} 0 white, 1 black, 2 either. One game at a time with each friend. */
    static void challenge(UUID friend, int side) {
        load();
        for (Game g : games.values())
            if (g.other.equals(friend) && !g.declined && !g.expired() && (g.live() || !g.accepted)) {
                PhoneUI.toast("Already playing them");
                open(g);
                return;
            }
        Game g = new Game();
        g.id = String.valueOf(100_000_000 + RNG.nextInt(900_000_000));
        g.other = friend;
        g.mine = true;
        g.time = MineFinder.now();
        g.you = side == 2 ? (RNG.nextBoolean() ? 1 : -1) : side == 0 ? 1 : -1;
        games.put(g.id, g);
        String me = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getName().getString() : "Someone";
        send(g, MineFinder.sys("chess", me + " wants to play chess (open Chess on the phone)", "req:" + g.id + ":" + g.time + ":" + (g.you == 1 ? 1 : 2)));
        save();
        PhoneUI.toast("Challenge sent");
        open(g);
    }

    static void accept(String id) {
        load();
        Game g = games.get(id);
        if (g == null || g.declined || g.expired()) {
            PhoneUI.toast(g == null ? "Game not found" : "Challenge expired");
            return;
        }
        if (!HomeScreen.installed("chess")) HomeScreen.setInstalled("chess", true);
        if (!g.accepted && !g.mine) {
            g.accepted = true;
            send(g, MineFinder.sys("chess", "accepted", "acc:" + id));
            save();
        }
        open(g);
    }

    static void decline(String id) {
        Game g = games.get(id);
        if (g == null || g.mine || g.declined || g.accepted) return;
        g.declined = true;
        send(g, MineFinder.sys("chess", "declined", "dec:" + id));
        save();
        PhoneUI.toast("Declined");
    }

    static void resign(Game g) {
        if (g == null || !g.live()) return;
        g.resigned = 1;
        send(g, MineFinder.sys("chess", "resigned", "res:" + g.id));
        save();
    }

    /** My move, already checked legal by the app: sent as move number + digits. */
    static void move(Game g, int m) {
        int ply = g.moves.size();
        g.moves.add(ChessGame.uci(m));
        send(g, MineFinder.sys("chess", "moved", "mv:" + g.id + ":" + ply + ":" + code(m)));
        save();
    }

    private static String code(int m) {
        return String.format(java.util.Locale.ROOT, "%02d%02d%d", ChessGame.from(m), ChessGame.to(m), ChessGame.promo(m));
    }

    private static void open(Game g) {
        if (g == null) return;
        Phone.show(PhoneUI.Page.CHESS);
        ChessApp.openOnline(g);
    }

    private static void send(Game g, String text) {
        for (Chat c : EssentialBridge.chats)
            if (!c.group() && c.id() >= 0 && g.other.equals(c.with())) {
                if (!EssentialBridge.send(c.id(), text)) PhoneUI.toast("Couldn't send");
                return;
            }
        boolean first = !queued.containsKey(g.other);
        queued.computeIfAbsent(g.other, k -> new ArrayList<>()).add(text);
        if (first) EssentialBridge.createDm(g.other);
    }

    // ------------------------------------------------------------------ reading chats

    /** Every second: read new messages in DMs and send waiting ones. */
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
        boolean full = ++sweep % 15 == 0;   // every 15 s look again even if nothing's newer (older history loading in)
        for (Chat c : EssentialBridge.chats) {
            if (c.group() || c.id() < 0 || c.with() == null) continue;
            Long last = scanned.get(c.id());
            if (!full && last != null && lastIds.getOrDefault(c.id(), Long.MIN_VALUE) == c.lastId()) continue;   // nothing new: don't read it
            lastIds.put(c.id(), c.lastId());
            List<Msg> msgs = EssentialBridge.messages(c.id());
            long key = c.lastId() * 31 + msgs.size();
            if (last != null && last == key) continue;
            scanned.put(c.id(), key);
            for (Msg m : msgs) read(c, m);
        }
        if (dirty) save();
    }

    private static void read(Chat c, Msg m) {
        MineFinder.Tag t = MineFinder.parse(m.text());   // both the {chess} messages and the old ⟦ch:⟧ ones
        if (t == null || !t.app().equals("ch")) return;
        boolean fromMe = m.mine();
        if (!fromMe && !c.with().equals(m.sender())) return;
        Game g = games.get(t.id());
        if (t.kind().equals("req")) {
            if (g != null || t.args().length < 3) return;
            g = new Game();
            g.id = t.id();
            g.other = c.with();
            g.mine = fromMe;
            try {
                g.time = Math.min(Long.parseLong(t.args()[1]), MineFinder.now());
            } catch (NumberFormatException e) {
                g.time = 0;
            }
            if (games.size() >= KEEP && g.time < oldest().time) return;   // an old one from the chat's history, already dropped
            boolean senderWhite = t.args()[2].equals("1");
            g.you = fromMe == senderWhite ? 1 : -1;
            games.put(g.id, g);
            dirty = true;
            return;
        }
        if (g == null || !g.other.equals(c.with())) return;
        switch (t.kind()) {
            case "acc" -> {
                if (fromMe != g.mine && !g.accepted) {
                    g.accepted = true;
                    dirty = true;
                    if (!fromMe) alert(g, People.name(g.other) + " accepted. " + (g.you == 1 ? "Your move" : "Their move"));
                }
            }
            case "dec" -> {
                if (fromMe != g.mine && !g.declined) {
                    g.declined = true;
                    dirty = true;
                    if (!fromMe) alert(g, People.name(g.other) + " declined");
                }
            }
            case "res" -> {
                if (g.resigned == 0 && g.accepted && g.end() == ChessGame.End.NONE) {
                    g.resigned = fromMe ? 1 : -1;
                    dirty = true;
                    if (!fromMe) alert(g, People.name(g.other) + " resigned. You win!");
                }
            }
            case "mv" -> {
                if (t.args().length < 3) return;
                int ply;
                try {
                    ply = Integer.parseInt(t.args()[1]);
                } catch (NumberFormatException e) {
                    return;
                }
                int mover = ply % 2 == 0 ? 1 : -1;
                if (mover != (fromMe ? g.you : -g.you)) return;   // not that side's turn by its number
                if (ply < g.moves.size()) return;               // already have it
                g.pending.put(ply, t.args()[2]);
                boolean theirs = false;
                while (g.pending.containsKey(g.moves.size()) && g.accepted && g.resigned == 0) {
                    int at = g.moves.size();
                    if (!apply(g, g.pending.remove(at))) break;
                    theirs |= (at % 2 == 0 ? 1 : -1) != g.you;
                }
                if (theirs) {
                    ChessGame.End e = g.end();
                    alert(g, e == ChessGame.End.MATE ? People.name(g.other) + " checkmated you"
                            : e != ChessGame.End.NONE ? "Draw with " + People.name(g.other) : People.name(g.other) + " moved. Your turn");
                }
            }
            default -> {
            }
        }
    }

    private static boolean apply(Game g, String code) {
        if (code == null || !code.matches("[0-9]{5}")) return false;
        int from = Integer.parseInt(code.substring(0, 2)), to = Integer.parseInt(code.substring(2, 4)), promo = code.charAt(4) - '0';
        ChessGame b = g.board();
        if (b.end() != ChessGame.End.NONE) return false;
        for (int m : b.legalList())
            if (ChessGame.from(m) == from && ChessGame.to(m) == to && ChessGame.promo(m) == promo) {
                g.moves.add(ChessGame.uci(m));
                dirty = true;
                return true;
            }
        return false;
    }

    /** A notification, unless you're looking at that game. */
    private static void alert(Game g, String text) {
        if (Phone.held() && PhoneUI.page == PhoneUI.Page.CHESS && ChessApp.showing(g)) {
            Sfx.notify(1.2F);
            return;
        }
        Banners.alert(PhoneUI.Page.CHESS, g.other, "Chess", text);
        Sfx.notify(1.0F);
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
        List<Game> list = new ArrayList<>();
        for (String k : p.stringPropertyNames()) {
            String[] f = p.getProperty(k).split("\\|", -1);
            if (f.length < 6) continue;
            try {
                Game g = new Game();
                g.id = k;
                g.other = UUID.fromString(f[0]);
                g.time = Long.parseLong(f[1]);
                g.you = f[2].equals("1") ? 1 : -1;
                g.mine = f[3].contains("m");
                g.accepted = f[3].contains("a");
                g.declined = f[3].contains("d");
                g.resigned = f[3].contains("R") ? 1 : f[3].contains("r") ? -1 : 0;
                for (String u : f[4].split(" ")) if (!u.isEmpty()) g.moves.add(u);
                list.add(g);
            } catch (Exception ignored) {
            }
        }
        list.sort((a, b) -> Long.compare(a.time, b.time));
        for (Game g : list) games.put(g.id, g);
    }

    private static Game oldest() {
        return java.util.Collections.min(games.values(), java.util.Comparator.comparingLong(g -> g.time));
    }

    private static void save() {
        dirty = false;
        while (games.size() > KEEP) games.values().remove(oldest());
        Properties p = new Properties();
        for (Game g : games.values()) {
            String flags = (g.mine ? "m" : "") + (g.accepted ? "a" : "") + (g.declined ? "d" : "") + (g.resigned == 1 ? "R" : g.resigned == -1 ? "r" : "");
            p.setProperty(g.id, String.join("|", g.other.toString(), String.valueOf(g.time), g.you == 1 ? "1" : "-1", flags, String.join(" ", g.moves), ""));
        }
        try {
            java.io.StringWriter out = new java.io.StringWriter();
            p.store(out, "Chess games with friends");
            SaveFile.write(FILE, out.toString());
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save chess games: {}", e.toString());
        }
    }
}
