package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelSummary;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Server: the scoreboard, who's on (you first), their ping and how long they've been on, and a ping for when someone joins. How long
 * counts from when you saw them arrive; people already on when you joined show "+" (at least that long).
 */
final class ServerApp {
    private static final Map<UUID, Long> since = new HashMap<>();
    private static final Set<UUID> before = new HashSet<>();   // already on when you joined
    private static Set<UUID> last = new HashSet<>();
    private static final Map<UUID, String> names = new HashMap<>();   // who was on last tick, by name (to say who left)
    private static long joinedAt;
    private static float scroll, maxScroll;
    private static final TextField add = new TextField(false, 16);
    static final TextField search = new TextField(false, 16);

    static {
        add.onEnter = ServerApp::addTyped;
    }

    private ServerApp() {
    }

    // the pages: the scoreboard, who's on, your worlds, your servers
    private static int tab;
    private static final String[] TABS = {"Scoreboard", "Players", "Single", "Multi"};
    private static List<LevelSummary> worlds;     // null: loading
    private static boolean worldsFailed, worldsLoading;
    private static List<ServerData> servers;
    // switching: asked first, then done at the start of a tick, one at a time
    private static String askTitle, askWhat;
    private static Runnable askJoin, pendingJoin;
    private static boolean switching;

    static void reset() {
        tab = 0;
        scroll = 0;
        askJoin = null;
        worlds = null;   // read again: new ones since last time
        servers = null;
        add.set("");
        search.set("");
    }

    static void leave() {
        since.clear();
        before.clear();
        last = new HashSet<>();
        names.clear();
        joinedAt = 0;
    }

    static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    // ------------------------------------------------------------------ join alerts

    private static Set<String> alerts() {
        Set<String> out = new LinkedHashSet<>();
        for (String s : PhoneConfig.joinAlerts.split(",")) if (!s.isBlank()) out.add(s.trim().toLowerCase(Locale.ROOT));
        return out;
    }

    private static boolean alerting(String name) {
        return alerts().contains(name.toLowerCase(Locale.ROOT));
    }

    private static void setAlert(String name, boolean on) {
        Set<String> a = alerts();
        if (on) a.add(name.toLowerCase(Locale.ROOT));
        else a.remove(name.toLowerCase(Locale.ROOT));
        PhoneConfig.joinAlerts = String.join(",", a);
        PhoneUI.settingsChanged();
        PhoneUI.saveIfChanged();
    }

    private static void addTyped() {
        String n = add.get().trim();
        if (n.matches("[A-Za-z0-9_]{1,16}")) {
            setAlert(n, true);
            PhoneUI.toast("Ping when " + n + " joins");
            add.set("");
        } else if (!n.isEmpty()) PhoneUI.toast("Not a player name");
        PhoneUI.unfocus();
    }

    /** Each tick: notice who joined and left. */
    static void tick(Minecraft mc) {
        if (pendingJoin != null && !switching) {   // as a task of its own, like the game's own disconnects (not inside the phone's tick)
            switching = true;
            mc.schedule(() -> switchNow(mc));
        }
        var conn = mc.getConnection();
        if (conn == null || mc.player == null) return;
        long now = Util.getMillis();
        if (joinedAt == 0) joinedAt = now;
        Set<UUID> on = new HashSet<>();
        for (PlayerInfo p : conn.getListedOnlinePlayers()) {
            UUID id = p.getProfile().id();
            on.add(id);
            if (last.contains(id)) continue;
            since.put(id, now);
            if (now - joinedAt < 4000) {   // the list arriving as you join
                before.add(id);
                continue;
            }
            String name = p.getProfile().name();
            if (alerting(name) && HomeScreen.installed("server")) {   // silent: still on the lock screen, just no pop-up or sound
                Banners.alert(PhoneUI.Page.SERVER, id, name, "Joined the server");
                Sfx.notify(1.4F);
            }
        }
        for (UUID id : last) if (!on.contains(id)) {   // left: a fresh count next time
            since.remove(id);
            before.remove(id);
            String name = names.get(id);
            if (name != null && alerting(name) && HomeScreen.installed("server") && now - joinedAt >= 4000) {
                Banners.alert(PhoneUI.Page.SERVER, id, name, "Left the server");
                Sfx.notify(0.9F);
            }
        }
        names.clear();
        for (PlayerInfo p : conn.getListedOnlinePlayers()) names.put(p.getProfile().id(), p.getProfile().name());
        last = on;
    }

    private static String time(long ms) {
        long m = ms / 60000;
        return m < 60 ? m + "m" : (m / 60) + "h " + (m % 60) + "m";
    }

    // ------------------------------------------------------------------ drawing

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        Minecraft mc = Minecraft.getInstance();
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold("Server"), 6, 17, Theme.txt, 1);
        var conn = mc.getConnection();
        if (conn == null || mc.player == null) return;
        Collection<PlayerInfo> all = conn.getListedOnlinePlayers();
        String count = all.size() + " on";
        c.text(count, W - 6 - c.width(count), 18, Theme.mut);
        tabs(c, W);
        if (tab == 0) {
            scoreboardPage(c, W, H, mc);
            return;
        }
        if (tab == 2) {
            worldsPage(c, W, H, mc);
            confirm(c, W, H);
            return;
        }
        if (tab == 3) {
            serversPage(c, W, H, mc);
            confirm(c, W, H);
            return;
        }
        PhoneUI.searchBar(c, search, tabsEnd);
        String query = search.get().trim().toLowerCase(Locale.ROOT);
        String where = mc.getSingleplayerServer() != null ? "Single player" : mc.getCurrentServer() != null ? mc.getCurrentServer().name : "";

        // you first, then everyone else by name
        UUID me = mc.player.getUUID();
        List<PlayerInfo> list = new ArrayList<>(all);
        list.sort((a, b) -> {
            boolean am = a.getProfile().id().equals(me), bm = b.getProfile().id().equals(me);
            if (am != bm) return am ? -1 : 1;
            return a.getProfile().name().compareToIgnoreCase(b.getProfile().name());
        });
        if (list.stream().noneMatch(p -> p.getProfile().id().equals(me))) {   // hidden from the list: still you first
            PlayerInfo mine = conn.getPlayerInfo(me);
            if (mine != null) list.add(0, mine);
        }
        if (!query.isEmpty()) list.removeIf(p -> !p.getProfile().name().toLowerCase(Locale.ROOT).contains(query));   // the search
        // alerts for people who aren't on
        List<String> away = new ArrayList<>();
        Set<String> onNames = new HashSet<>();
        for (PlayerInfo p : list) onNames.add(p.getProfile().name().toLowerCase(Locale.ROOT));
        for (String a : alerts()) if (!onNames.contains(a) && (query.isEmpty() || a.contains(query))) away.add(a);

        float top = tabsEnd + 16, row = 20;
        float content = 12 + list.size() * row + 16 + away.size() * 14 + 20;
        maxScroll = Math.max(0, content - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        float y = top + 2 - Math.round(scroll);
        if (!where.isEmpty()) c.text(PhoneUI.fit(c, where, W - 10), 5, y, Theme.mut);
        y += 10;
        if (list.isEmpty() && !query.isEmpty()) {
            c.text(PhoneUI.fit(c, "No one called that", W - 10), 5, y + 2, Theme.mut);
            y += 14;
        }
        long now = Util.getMillis();
        for (PlayerInfo p : list) {
            UUID id = p.getProfile().id();
            String name = p.getProfile().name();
            boolean mine = id.equals(me);
            if (y + row >= top && y <= H) {
                if (mine) c.fill(0, y, W, y + row, Canvas.lerp(Theme.bg, Theme.accent, 0.12F), 1);
                c.face(p.getSkin().body().texturePath(), 5, y + 3, 14, 2);
                // ping: bars and ms
                int ms = p.getLatency();
                float bx = W - 6 - 9;
                int bars = ms < 0 ? 0 : ms < 150 ? 4 : ms < 300 ? 3 : ms < 600 ? 2 : 1;
                int bc = bars >= 4 ? 0xFF5BD46A : bars == 3 ? 0xFFB6D45B : bars == 2 ? 0xFFFFB13D : 0xFFE0333F;
                for (int i = 0; i < 4; i++) c.fill(bx + i * 2, y + 9 - i * 2, bx + i * 2 + 1, y + 11, i < bars ? bc : Theme.line, 2);
                String pms = ms < 0 ? "?" : ms + "ms";
                c.text(pms, W - 6 - c.width(pms), y + 11, Theme.fnt);
                // join ping (not for yourself)
                float nameRoom = W - 24 - 6 - Math.max(c.width(pms), 9) - (mine ? 0 : 12);
                if (!mine) {
                    float bellX = W - 6 - Math.max(c.width(pms), 9) - 12, bellY = y + 6;
                    boolean on = alerting(name), hot = PhoneUI.hover(bellX - 2, y, bellX + 9, y + row);
                    bell(c, bellX, bellY, on ? Theme.accent : hot ? Theme.mut : Theme.line, on);
                    c.hit(bellX - 2, y, bellX + 9, y + row, q -> {
                        setAlert(name, !alerting(name));
                        PhoneUI.toast(alerting(name) ? "Ping when " + name + " joins or leaves" : "No ping for " + name);
                    });
                }
                c.text(PhoneUI.fit(c, name + (mine ? " (you)" : ""), nameRoom), 24, y + 2, Theme.txt);
                Long at = since.get(id);
                String t = mine ? time(now - (joinedAt == 0 ? now : joinedAt)) : at == null ? "" : time(now - at) + (before.contains(id) ? "+" : "");
                c.text(PhoneUI.fit(c, t, nameRoom), 24, y + 11, Theme.mut);
            }
            y += row;
        }
        // pings for people not on now, and adding one by name
        y += 4;
        c.fill(5, y, W - 5, y + 1, Theme.line, 1);
        y += 4;
        c.text(PhoneUI.fit(c, "Ping when they join or leave", W - 10), 5, y, Theme.mut);
        y += 12;
        for (String a : away) {
            if (y + 14 >= top && y <= H) {
                bell(c, 5, y + 1, Theme.accent, true);
                c.text(PhoneUI.fit(c, a, W - 34), 16, y, Theme.txt);
                boolean hot = PhoneUI.hover(W - 16, y - 2, W, y + 11);
                c.text("x", W - 9, y, hot ? 0xFFE0333F : Theme.mut);
                c.hit(W - 16, y - 2, W, y + 11, q -> setAlert(a, false));
            }
            y += 14;
        }
        float fx0 = 4, fx1 = W - 4;
        boolean typing = PhoneUI.field == add;
        c.round(fx0, y, fx1, y + 13, 2, Theme.field, 1);
        c.outline(fx0, y, fx1, y + 13, typing ? Theme.accent : PhoneUI.hover(fx0, y, fx1, y + 13) ? Theme.mut : Theme.line, 2);
        add.drawLine(c, fx0 + 5, y + 3, (int) (fx1 - fx0 - 10), typing, "Add a name", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        final float fy = y;
        c.tap(fx0, fy, fx1, fy + 13, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(add);
            add.clickLine(p[0] - fx0 - 5);
        });
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    // ------------------------------------------------------------------ switching worlds and servers

    private static float tabsEnd = 44;   // where the page starts, under the tabs

    /** The tabs: in a row, or two rows of two when they don't fit (the phone upright). */
    private static void tabs(Canvas c, int W) {
        float gap = 2, need = 0;
        for (String t : TABS) need += c.width(t) + 6 + gap;
        int per = need - gap <= W - 8 ? TABS.length : 2;
        float y = 29;
        for (int from = 0; from < TABS.length; from += per, y += 14) {
            // each as wide as its name needs, the room left over shared out
            float used = gap * (per - 1);
            for (int i = from; i < from + per; i++) used += c.width(TABS[i]);
            float pad = (W - 8 - used) / per, x = 4;
            for (int i = from; i < from + per; i++) {
                float w = c.width(TABS[i]) + pad, x0 = Math.round(x), x1 = Math.round(x + w), y0 = y;
                x += w + gap;
                boolean on = tab == i, hot = PhoneUI.hover(x0, y0, x1, y0 + 12);
                c.round(x0, y0, x1, y0 + 12, 2, on ? Theme.accent : hot ? Theme.hover : Theme.section, 1);
                c.text(TABS[i], Math.round((x0 + x1 - c.width(TABS[i])) / 2), y0 + 2, on ? Theme.onAccent : Theme.txt);
                final int t = i;
                c.hit(x0, y0, x1, y0 + 12, p -> {
                    if (tab == t) return;
                    tab = t;
                    scroll = 0;
                    PhoneUI.unfocus();
                    if (t == 2) loadWorlds();
                    if (t == 3) loadServers();
                });
            }
        }
        tabsEnd = y + 1;
    }

    // ------------------------------------------------------------------ the scoreboard

    private static final int BOARD = 0xFF151517;   // the dark page colour (in light mode too: the lines are made for a dark background)
    private static final java.util.Comparator<PlayerScoreEntry> ORDER = java.util.Comparator.comparing(PlayerScoreEntry::value).reversed()
            .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER);   // the game's own

    private static void scoreboardPage(Canvas c, int W, int H, Minecraft mc) {
        float ty = tabsEnd - 1, tx = W - 7 - 24;
        c.text(PhoneUI.fit(c, "Show Sidebar", tx - 8), 6, ty + 4, Theme.txt);
        c.image(PhoneConfig.sidebar ? Tex.TOGGLE_ON : Tex.TOGGLE_OFF, tx, ty, 24, 16, 4);
        c.hit(0, ty, W, ty + 16, p -> {
            PhoneConfig.sidebar = !PhoneConfig.sidebar;
            if (PhoneConfig.sidebar) Sidebar.announce(mc);
            PhoneUI.settingsChanged();
            PhoneUI.saveIfChanged();
        });
        float top = ty + 17;
        c.fill(0, top, W, H, BOARD, 1);
        maxScroll = 0;
        Objective o = mc.level == null ? null : Sidebar.shown(mc);
        if (o == null) {
            String m = "No scoreboard here";
            c.text(m, Math.round((W - c.width(m)) / 2F), Math.round((top + H) / 2F - 4), 0xFFD0D0D4);
            return;
        }
        Scoreboard sb = o.getScoreboard();
        var format = o.numberFormatOrDefault(StyledFormat.SIDEBAR_DEFAULT);
        var title = o.getDisplayName().getVisualOrderText();
        List<FormattedCharSequence[]> lines = new ArrayList<>();
        float widest = c.width(title);
        for (PlayerScoreEntry e : sb.listPlayerScores(o).stream().filter(e -> !e.isHidden()).sorted(ORDER).limit(15).toList()) {
            var name = PlayerTeam.formatNameForTeam(sb.getPlayersTeam(e.owner()), e.ownerName()).getVisualOrderText();
            var score = e.formatValue(format).getVisualOrderText();
            lines.add(new FormattedCharSequence[]{name, score});
            float sw = c.width(score);
            widest = Math.max(widest, c.width(name) + (sw > 0 ? c.width(": ") + sw : 0));
        }
        // made smaller when it's wider than the phone, so no line is cut
        float room = W - 10, k = Math.min(1, room / Math.max(1, widest)), row = 9 * k;
        float content = 6 + row + 2 + lines.size() * row + 4;
        maxScroll = Math.max(0, content - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        float x0 = (W - Math.max(widest * k, Math.min(room, 80))) / 2, x1 = W - x0, y = top + 6 - scroll;
        c.text(title, (W - c.width(title) * k) / 2, y, 0xFFFFFFFF, k);
        y += row + 2;
        for (FormattedCharSequence[] l : lines) {
            c.text(l[0], x0, y, 0xFFFFFFFF, k);
            c.text(l[1], x1 - c.width(l[1]) * k, y, 0xFFFFFFFF, k);
            y += row;
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    private static void loadWorlds() {
        worlds = null;
        worldsFailed = false;
        if (worldsLoading) return;   // asked every frame until they're in: one read at a time
        worldsLoading = true;
        Minecraft mc = Minecraft.getInstance();
        try {
            mc.getLevelSource().loadLevelSummaries(mc.getLevelSource().findLevelCandidates()).whenComplete((list, err) -> mc.execute(() -> {
                worldsLoading = false;
                if (err != null || list == null) worldsFailed = true;
                else worlds = new ArrayList<>(list);
            }));
        } catch (Exception e) {
            worldsFailed = true;
            worldsLoading = false;
        }
    }

    private static void loadServers() {
        ServerList l = new ServerList(Minecraft.getInstance());
        l.load();
        servers = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) servers.add(l.get(i));
    }

    /** The world you're in (its folder), or null on a server. */
    private static String currentWorld(Minecraft mc) {
        var sp = mc.getSingleplayerServer();
        if (sp == null) return null;
        try {
            var root = sp.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            return root.getFileName() != null ? root.getFileName().toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String here(Minecraft mc) {
        if (mc.getSingleplayerServer() != null) return "your world";
        return mc.getCurrentServer() != null ? mc.getCurrentServer().name : "this server";
    }

    private static void worldsPage(Canvas c, int W, int H, Minecraft mc) {
        if (worlds == null && !worldsFailed) loadWorlds();
        float top = tabsEnd, row = 22;
        if (worlds == null) {
            String m = worldsFailed ? "Couldn't read your worlds" : "Loading...";
            c.text(m, (W - c.width(m)) / 2F, H / 2F, Theme.mut);
            return;
        }
        String cur = currentWorld(mc);
        // the game leaves the world you're in out of its list (it's in use): shown on top here
        boolean missing = cur != null && worlds.stream().noneMatch(w -> w.getLevelId().equals(cur));
        if (worlds.isEmpty() && !missing) {
            String m = "No worlds yet";
            c.text(m, (W - c.width(m)) / 2F, H / 2F, Theme.mut);
            return;
        }
        maxScroll = Math.max(0, (worlds.size() + (missing ? 1 : 0)) * row + 4 - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        float y = top + 2 - Math.round(scroll);
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ROOT);
        if (missing) {
            c.fill(0, y, W, y + row, Canvas.lerp(Theme.bg, Theme.accent, 0.12F), 1);
            c.text(PhoneUI.fit(c, mc.getSingleplayerServer().getWorldData().getLevelName(), W - 12), 6, y + 3, Theme.txt);
            c.text("Playing", 6, y + 12, Theme.accent);
            c.fill(6, y + row - 1, W, y + row, Theme.line, 2);
            y += row;
        }
        for (LevelSummary w : worlds) {
            if (y + row >= top && y <= H) {
                boolean playing = w.getLevelId().equals(cur), locked = w.isLocked() && !playing;
                boolean hot = !playing && !locked && PhoneUI.my >= top && PhoneUI.hover(0, y, W, y + row);
                if (playing) c.fill(0, y, W, y + row, Canvas.lerp(Theme.bg, Theme.accent, 0.12F), 1);
                else if (hot) c.fill(0, y, W, y + row, Theme.hover, 1);
                c.text(PhoneUI.fit(c, w.getLevelName(), W - 12), 6, y + 3, locked ? Theme.mut : Theme.txt);
                String sub = playing ? "Playing" : locked ? "Open somewhere else" : w.getLastPlayed() > 0
                        ? java.time.Instant.ofEpochMilli(w.getLastPlayed()).atZone(java.time.ZoneId.systemDefault()).format(fmt) : "";
                c.text(PhoneUI.fit(c, sub, W - 12), 6, y + 12, playing ? Theme.accent : Theme.mut);
                c.fill(6, y + row - 1, W, y + row, Theme.line, 2);
                if (!playing && !locked) {
                    String id = w.getLevelId(), name = w.getLevelName();
                    c.hit(0, Math.max(y, top), W, y + row, p -> ask("Open " + name + "?", leaving(mc), () -> {
                        Minecraft m = Minecraft.getInstance();
                        m.createWorldOpenFlows().openWorld(id, () -> m.gui.setScreen(new TitleScreen()));
                    }));
                }
            }
            y += row;
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    private static void serversPage(Canvas c, int W, int H, Minecraft mc) {
        if (servers == null) loadServers();
        float top = tabsEnd, row = 22;
        if (servers.isEmpty()) {
            String m = "No servers saved";
            c.text(m, (W - c.width(m)) / 2F, H / 2F, Theme.mut);
            return;
        }
        ServerData cur = mc.getSingleplayerServer() == null ? mc.getCurrentServer() : null;
        maxScroll = Math.max(0, servers.size() * row + 4 - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        float y = top + 2 - Math.round(scroll);
        for (ServerData sd : servers) {
            if (y + row >= top && y <= H) {
                boolean on = cur != null && cur.ip.equalsIgnoreCase(sd.ip);
                boolean hot = !on && PhoneUI.my >= top && PhoneUI.hover(0, y, W, y + row);
                if (on) c.fill(0, y, W, y + row, Canvas.lerp(Theme.bg, Theme.accent, 0.12F), 1);
                else if (hot) c.fill(0, y, W, y + row, Theme.hover, 1);
                c.text(PhoneUI.fit(c, sd.name, W - 12), 6, y + 3, Theme.txt);
                c.text(PhoneUI.fit(c, on ? "Connected" : sd.ip, W - 12), 6, y + 12, on ? Theme.accent : Theme.mut);
                c.fill(6, y + row - 1, W, y + row, Theme.line, 2);
                if (!on) {
                    String name = sd.name, ip = sd.ip;
                    c.hit(0, Math.max(y, top), W, y + row, p -> ask("Join " + name + "?", leaving(mc), () -> {
                        Minecraft m = Minecraft.getInstance();
                        ServerData target = new ServerData(name, ip, ServerData.Type.OTHER);
                        for (ServerData s2 : servers) if (s2.ip.equals(ip) && s2.name.equals(name)) target = s2;   // its saved settings (resource packs...)
                        ConnectScreen.startConnecting(new TitleScreen(), m, ServerAddress.parseString(ip), target, false, null);
                    }));
                }
            }
            y += row;
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    /** What leaving where you are means, for the question. */
    private static String leaving(Minecraft mc) {
        var sp = mc.getSingleplayerServer();
        if (sp != null) return sp.isPublished() ? "Your world is saved first. Players in it will be disconnected." : "Your world is saved first.";
        return "You'll leave " + here(mc) + ".";
    }

    private static void ask(String title, String what, Runnable join) {
        askTitle = title;
        askWhat = what;
        askJoin = join;
    }

    /** "Open X?" over the page: Cancel / Go. */
    private static void confirm(Canvas c0, int W, int H) {
        if (askJoin == null) return;
        Canvas c = c0.overlay(0.8F);
        c.fill(0, 0, W, H, 0xB0000000, 1);
        c.hit(0, 0, W, H, p -> askJoin = null);
        float bw = Math.min(W - 12, 130), x0 = Math.round((W - bw) / 2F), x1 = x0 + bw;
        List<String> lines = PhoneUI.wrap(askWhat, (int) bw - 10);
        float bh = 30 + lines.size() * 9 + 16, y0 = Math.round((H - bh) / 2F);
        c.round(x0, y0, x1, y0 + bh, 3, Theme.card, 2);
        c.hit(x0, y0, x1, y0 + bh, p -> {
        });
        var t = PhoneUI.bold(PhoneUI.fit(c, askTitle, bw - 10));
        c.text(t, Math.round((W - c.width(t)) / 2F), y0 + 6, Theme.txt, 1);
        for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), Math.round((W - c.width(lines.get(i))) / 2F), y0 + 19 + i * 9, Theme.mut);
        float mid = Math.round((x0 + x1) / 2F), by = y0 + bh - 17;
        boolean ch = PhoneUI.hover(x0 + 4, by, mid - 2, by + 13), gh = PhoneUI.hover(mid + 2, by, x1 - 4, by + 13);
        c.round(x0 + 4, by, mid - 2, by + 13, 2, ch ? Theme.hover : Theme.section, 3);
        c.round(mid + 2, by, x1 - 4, by + 13, 2, gh ? Theme.dark(Theme.accent) : Theme.accent, 3);
        c.text("Cancel", Math.round((x0 + 4 + mid - 2 - c.width("Cancel")) / 2F), by + 3, Theme.txt);
        c.text("Go", Math.round((mid + 2 + x1 - 4 - c.width("Go")) / 2F), by + 3, Theme.onAccent);
        c.hit(x0 + 4, by, mid - 2, by + 13, p -> askJoin = null);
        c.hit(mid + 2, by, x1 - 4, by + 13, p -> {
            if (switching || pendingJoin != null) return;   // one at a time
            pendingJoin = askJoin;
            askJoin = null;
        });
        c.flush();
    }

    /**
     * Leave, then go. Leaving is the game's own Save and Quit: a world is saved in full, and its server stopped,
     * before anything else is opened, so nothing can be carried or doubled between worlds. Done at the start of a
     * tick (not mid-click), once.
     */
    private static void switchNow(Minecraft mc) {
        Runnable join = pendingJoin;
        pendingJoin = null;
        if (join == null) {
            switching = false;
            return;
        }
        try {
            Phone.putAwayNow();
            if (mc.level != null) mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);   // waits for the world to finish saving
            if (mc.getSingleplayerServer() != null && !mc.getSingleplayerServer().isShutdown()) {   // somehow still running: don't open another
                Phone.LOG.warn("World still saving; not switching");
                return;
            }
            join.run();
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't switch: {}", t.toString());
            mc.gui.setScreen(new TitleScreen());
        } finally {
            switching = false;
            worlds = null;
            servers = null;
            tab = 0;
        }
    }

    /** A 7 x 7 bell (filled when the ping is on). */
    static void bell(Canvas c, float x, float y, int col, boolean filled) {
        x = Math.round(x);
        y = Math.round(y);
        c.fill(x + 3, y, x + 4, y + 1, col, 3);
        if (filled) {
            c.fill(x + 2, y + 1, x + 5, y + 2, col, 3);
            c.fill(x + 1, y + 2, x + 6, y + 5, col, 3);
        } else {
            c.fill(x + 2, y + 1, x + 5, y + 2, col, 3);
            c.fill(x + 1, y + 2, x + 2, y + 5, col, 3);
            c.fill(x + 5, y + 2, x + 6, y + 5, col, 3);
        }
        c.fill(x, y + 5, x + 7, y + 6, col, 3);
        c.fill(x + 3, y + 6, x + 4, y + 7, col, 3);
    }
}
