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
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.util.Util;

/**
 * Server: who's on (you first), their ping and how long they've been on, and a ping for when someone joins. How long
 * counts from when you saw them arrive; people already on when you joined show "+" (at least that long).
 */
final class ServerApp {
    private static final Map<UUID, Long> since = new HashMap<>();
    private static final Set<UUID> before = new HashSet<>();   // already on when you joined
    private static Set<UUID> last = new HashSet<>();
    private static long joinedAt;
    private static float scroll, maxScroll;
    private static final TextField add = new TextField(false, 16);
    static final TextField search = new TextField(false, 16);

    static {
        add.onEnter = ServerApp::addTyped;
    }

    private ServerApp() {
    }

    static void reset() {
        scroll = 0;
        add.set("");
        search.set("");
    }

    static void leave() {
        since.clear();
        before.clear();
        last = new HashSet<>();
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
                Banners.alert(id, name, "Joined the server");
                Sfx.notify(1.4F);
            }
        }
        for (UUID id : last) if (!on.contains(id)) {   // left: a fresh count next time
            since.remove(id);
            before.remove(id);
        }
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
        PhoneUI.searchBar(c, search, 29);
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

        float top = 45, row = 20;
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
                        PhoneUI.toast(alerting(name) ? "Ping when " + name + " joins" : "No ping for " + name);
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
        c.text(PhoneUI.fit(c, "Ping when they join", W - 10), 5, y, Theme.mut);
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
