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

    // an app still being made: asking for the dev password
    private static App asking;
    private static final TextField pass = new TextField(false, 32), dots = new TextField(false, 32);
    private static boolean wrong, checking;

    static {
        pass.onEnter = AppStore::tryPassword;
    }

    static void reset() {
        scroll = 0;
        search.set("");
        asking = null;
    }

    private static void ask(App a) {
        asking = a;
        wrong = checking = false;
        pass.set("");
        PhoneUI.keepFocus();
        PhoneUI.focus(pass);
    }

    private static void tryPassword() {
        App a = asking;
        if (a == null || checking || pass.get().isEmpty()) return;
        checking = true;
        wrong = false;
        DevLock.enter(pass.get(), ok -> {
            if (asking != a) {   // closed meanwhile
                if (ok) DevLock.forget(a.id());
                return;
            }
            checking = false;
            if (!ok) {
                wrong = true;
                pass.set("");
                PhoneUI.focus(pass);
                return;
            }
            asking = null;
            PhoneUI.unfocus();
            HomeScreen.setInstalled(a.id(), true);
            PhoneUI.toast("Added to Home Screen");
        });
    }

    private static void askBox(Canvas c0) {
        Canvas c = c0.overlay(0.8F);
        int W = PhoneUI.W, H = PhoneUI.H;
        float w = Math.min(W - 12, 130), h = 68, x = Math.round((W - w) / 2), y = Math.round((H - h) / 2);
        c.fill(0, 0, W, H, 0x99000000, 0);
        c.hit(0, 0, W, H, p -> PhoneUI.keepFocus());   // the store behind can't be tapped
        c.round(x, y, x + w, y + h, 3, Theme.card, 1);
        c.outline(x, y, x + w, y + h, Theme.line, 2);
        c.text(PhoneUI.bold(PhoneUI.fit(c, asking.name(), w - 18)), x + 6, y + 6, Theme.txt, 1);
        String say = checking ? "Checking..." : wrong ? "Wrong password" : "Enter dev password";
        c.text(PhoneUI.fit(c, say, w - 12), x + 6, y + 17, wrong ? PhoneUI.RED : Theme.mut);
        float fy = y + 29;
        boolean typing = PhoneUI.field == pass;
        c.round(x + 6, fy, x + w - 6, fy + 14, 2, Theme.field, 2);
        c.outline(x + 6, fy, x + w - 6, fy + 14, typing ? Theme.accent : Theme.line, 3);
        dots.set("*".repeat(pass.get().length()));
        dots.cursor = pass.cursor;
        dots.anchor = pass.anchor;
        dots.drawLine(c, x + 11, fy + 3, (int) (w - 22), typing, "Password", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        c.tap(x + 6, fy, x + w - 6, fy + 14, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(pass);
        });
        float by = y + h - 18, half = (w - 16) / 2;
        for (int i = 0; i < 2; i++) {
            float bx = x + 6 + i * (half + 4);
            boolean get = i == 1, hot = PhoneUI.hover(bx, by, bx + half, by + 12);
            c.round(bx, by, bx + half, by + 12, 2, get ? hot ? Theme.dark(Theme.accent) : Theme.accent : hot ? Theme.hover : Theme.field, 2);
            String l = get ? "OK" : "Cancel";
            c.text(l, Math.round(bx + (half - c.width(l)) / 2), by + 2, get ? 0xFFFFFFFF : Theme.txt);
            c.hit(bx, by, bx + half, by + 12, p -> {
                if (get) {
                    PhoneUI.keepFocus();
                    tryPassword();
                } else {
                    asking = null;
                    PhoneUI.unfocus();
                }
            });
        }
        c.flush();
    }

    static void scroll(double amount) {
        if (asking != null) return;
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
                        if (!on && DevLock.needs(a.id())) {
                            ask(a);
                            return;
                        }
                        HomeScreen.setInstalled(a.id(), !on);
                        if (on) PhoneUI.toast("Removed from Home Screen");
                    });
                }
                if (i < list.size() - 1) c.fill(28, ry + row - 1, W - 4, ry + row, Theme.line, 3);
            }
            y += row * list.size() + 8;
        }
        if (!any) c.text("No results", (W - c.width("No results")) / 2F, top + 20, Theme.mut);
        c.noClip();
        maxScroll = Math.max(0, y + Math.round(scroll) - H);
        scroll = Math.min(scroll, maxScroll);
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
        if (asking != null) askBox(c);
    }
}
