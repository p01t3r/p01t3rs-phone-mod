package dev.p01t3rphone;

import dev.p01t3rphone.HomeScreen.App;

/**
 * The App Store: every app the phone has, apps then games. Get puts one on the home screen, Remove takes it off
 * (Settings and the App Store itself always stay). Tapping an app that's on your phone opens it.
 */
final class AppStore {
    private static float scroll, maxScroll;
    static final TextField search = new TextField(false, 24);

    private AppStore() {
    }

    static void reset() {
        scroll = 0;
        search.set("");
    }

    static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 24;
        c.fill(0, 0, W, H, Theme.grouped, 0);
        c.fill(0, 0, W, 31, Theme.bg, 1);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold("App Store"), 6, 17, Theme.txt, 1);   // an app: the home button leaves it
        PhoneUI.searchBar(c, search, 29);
        float top = 45;
        c.clip(top, H);
        float y = top + 4 - Math.round(scroll);
        String q = search.get().trim().toLowerCase(java.util.Locale.ROOT);
        boolean any = false;
        for (boolean games : new boolean[]{false, true}) {
            java.util.List<App> list = new java.util.ArrayList<>();
            for (App a : HomeScreen.APPS) {   // Settings, Photos and the App Store are always on the phone: not listed
                if (a.game() != games || HomeScreen.FIXED.contains(a.id())) continue;
                if (!q.isEmpty() && !a.name().toLowerCase(java.util.Locale.ROOT).contains(q) && !a.about().toLowerCase(java.util.Locale.ROOT).contains(q)) continue;
                list.add(a);
            }
            if (list.isEmpty()) continue;
            any = true;
            c.text(games ? "GAMES" : "APPS", 9, y, Theme.mut);
            y += 10;
            c.round(4, y, W - 4, y + row * list.size(), 2, Theme.section, 1);
            for (int i = 0; i < list.size(); i++) {
                App a = list.get(i);
                float ry = y + i * row;
                boolean on = HomeScreen.installed(a.id()), fixed = HomeScreen.FIXED.contains(a.id());
                c.exact(true);
                c.image(HomeScreen.icon(a.id()), 8, ry + 4, 16, 16, 3);
                c.exact(false);
                String btn = fixed ? "" : on ? "Remove" : "Get";
                float bw = btn.isEmpty() ? 0 : c.width(btn) + 10, bx = W - 8 - bw;
                c.text(PhoneUI.fit(c, a.name(), bx - 32), 28, ry + 4, Theme.txt);
                c.text(PhoneUI.fit(c, a.about(), bx - 32), 28, ry + 13, Theme.mut);
                if (on && PhoneUI.my >= top && PhoneUI.hover(4, ry, bx - 2, ry + row)) c.fill(5, ry, bx - 2, ry + row, Theme.hover, 2);
                if (on) c.hit(4, ry, bx - 2, ry + row, p -> a.open().run());   // on your phone: tap to open
                if (!btn.isEmpty()) {
                    boolean hot = PhoneUI.my >= top && PhoneUI.hover(bx, ry + 6, bx + bw, ry + 18);
                    int bg = on ? (hot ? Theme.hover : Theme.card) : (hot ? Theme.dark(Theme.accent) : Theme.accent);
                    c.round(bx, ry + 6, bx + bw, ry + 18, 2, bg, 3);
                    c.text(btn, bx + 5, ry + 8, on ? Theme.txt : 0xFFFFFFFF);
                    c.hit(bx, ry + 6, bx + bw, ry + 18, p -> {
                        HomeScreen.setInstalled(a.id(), !on);
                        if (on) PhoneUI.toast("Removed from Home Screen");
                    });
                }
                if (i < list.size() - 1) c.fill(28, ry + row - 1, W - 4, ry + row, Theme.line, 2);
            }
            y += row * list.size() + 8;
        }
        if (!any) c.text("No results", (W - c.width("No results")) / 2F, top + 20, Theme.mut);
        c.noClip();
        maxScroll = Math.max(0, y + Math.round(scroll) - H);
        scroll = Math.min(scroll, maxScroll);
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }
}
