package dev.p01t3rphone;

import com.google.gson.Gson;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Browser: real web pages through the MCEF Modern mod (Chromium), which isn't bundled. Without it the app says
 * where to get it. Tabs, bookmarks and history; pages pause when the phone is put away or another app opens.
 * Downloads don't happen (MCEF has no download handler), and nothing saves passwords.
 */
final class BrowserApp {
    /** The page has the keyboard. */
    static final TextField KEYS = new TextField(false, 1);
    static final TextField address = new TextField(false, 2000);
    private static final Identifier VIEW = Identifier.fromNamespaceAndPath("p01t3rphone", "browser_view");
    private static final String SEARCH = "https://www.google.com/search?q=";
    private static final String MCEF_PAGE = "https://modrinth.com/project/mcef-modern";
    private static final int MAX_TABS = 8, MAX_HISTORY = 100;
    private static final float CSS_WIDTH = 440;   // the page's width in portrait (a big phone's)
    private static final Gson GSON = new Gson();

    // links that open new windows open in the tab instead (the phone has no windows)
    private static final String NO_POPUPS = "(function(){if(window.__p01)return;window.__p01=1;"
            + "window.open=function(u){if(u)location.href=u;return null;};"
            + "document.addEventListener('click',function(e){var a=e.target&&e.target.closest&&e.target.closest('a[target]');"
            + "if(a&&a.target!=='_self')a.target='_self';},true);})();";
    private static final String PAUSE = "document.querySelectorAll('video,audio').forEach(function(m){m.pause();});";
    private static int ticks, sentVolume = -1;

    private static final class Tab {
        Object web;   // MCEF browser, made when first shown
        String url = "";
        boolean loading, back, fwd;
        int bw, bh;

        Tab(String url) {
            this.url = url == null ? "" : url;
        }
    }

    private static final class Mark {
        String url, name;
    }

    private static final class Save {
        List<String> tabs = new ArrayList<>();
        int current;
        List<Mark> bookmarks = new ArrayList<>();
        List<String> history = new ArrayList<>();
    }

    private enum View { PAGE, TABS, MENU, HISTORY, SHARE }

    private static final List<Tab> tabs = new ArrayList<>();
    private static int current;
    private static Save save;
    private static View view = View.PAGE;
    private static boolean shown, accepted;
    private static GpuTextureView lastView;
    private static float scroll, maxScroll;
    private static int px, py;          // last mouse spot on the page, in page pixels
    private static float lastMx = Float.NaN, lastMy = Float.NaN;
    private static long lastPressAt;
    private static int lastPressX, lastPressY;

    static {
        address.onEnter = () -> {
            go(address.get());
            PhoneUI.unfocus();
        };
    }

    private BrowserApp() {
    }

    // ------------------------------------------------------------------ saving

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_browser.json");
    }

    private static void load() {
        if (save != null) return;
        save = new Save();
        try {
            if (Files.exists(file())) {
                Save s = GSON.fromJson(Files.readString(file()), Save.class);
                if (s != null) {
                    if (s.tabs == null) s.tabs = new ArrayList<>();
                    if (s.bookmarks == null) s.bookmarks = new ArrayList<>();
                    if (s.history == null) s.history = new ArrayList<>();
                    s.bookmarks.removeIf(m -> m == null || m.url == null);
                    s.history.removeIf(h -> h == null);
                    save = s;
                }
            }
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't read browser data: {}", e.toString());
        }
        for (String u : save.tabs) if (tabs.size() < MAX_TABS) tabs.add(new Tab(u));
        if (tabs.isEmpty()) tabs.add(new Tab(""));
        current = Math.max(0, Math.min(tabs.size() - 1, save.current));
    }

    private static void store() {
        if (save == null) return;
        save.tabs = new ArrayList<>();
        for (Tab t : tabs) save.tabs.add(t.url);
        save.current = current;
        try {
            Files.writeString(file(), GSON.toJson(save));
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save browser data: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ life

    static void reset() {
        load();
        view = View.PAGE;
        scroll = 0;
        if (Web.present() && Web.installed()) Web.start();   // warm up Chromium while you look at the page
    }

    private static Tab tab() {
        load();
        current = Math.max(0, Math.min(tabs.size() - 1, current));
        return tabs.get(current);
    }

    /** Each client tick; {@code visible} while the phone is out on this app. */
    static void tick(boolean visible) {
        if (save == null || !Web.present()) return;
        if (!HomeScreen.installed("browser")) {   // removed: its pages close
            for (Tab o : tabs) if (o.web != null) {
                closeAll();
                break;
            }
            return;
        }
        Tab t = tab();
        if (t.web != null) {
            String u = Web.url(t.web);
            boolean was = t.loading;
            t.loading = Web.loading(t.web);
            t.back = Web.canBack(t.web);
            t.fwd = Web.canForward(t.web);
            if (u != null && !u.isEmpty() && !u.equals(t.url)) {
                t.url = u;
                remember(u);
                store();
            }
            if (was && !t.loading) Web.js(t.web, NO_POPUPS);
        }
        if (visible != shown) {
            shown = visible;
            for (Tab o : tabs) pace(o);
        }
        if (shown && t.web != null && ++ticks % 20 == 0) {   // once a second: full speed (a new page may not have it yet), and the phone's volume
            Web.fps(t.web, 60);
            sentVolume = -1;
        }
        if (shown && t.web != null && sentVolume != PhoneConfig.volume) {
            sentVolume = PhoneConfig.volume;
            Web.js(t.web, "document.querySelectorAll('video,audio').forEach(function(m){m.volume=" + PhoneConfig.volume / 100F + ";});");
        }
    }

    /** The phone's volume changed: pages pick it up straight away. */
    static void volumeChanged() {
        sentVolume = -1;
    }

    /** The tab on show runs at full speed; the rest (and everything while the phone's away) pause and idle. */
    private static void pace(Tab t) {
        if (t.web == null) return;
        boolean on = shown && t == tab();
        Web.fps(t.web, on ? 60 : 1);
        if (!on) Web.js(t.web, PAUSE);
    }

    /** Leaving the world (or removing the app): browsers close; their tabs stay to reopen. */
    static void closeAll() {
        if (save == null) return;
        for (Tab t : tabs) {
            if (t.web != null) Web.close(t.web);
            t.web = null;
            t.bw = t.bh = 0;
        }
        lastView = null;
        shown = false;
        store();
    }

    private static void remember(String url) {
        if (url.startsWith("data:") || url.startsWith("about:")) return;
        save.history.remove(url);
        save.history.add(0, url);
        while (save.history.size() > MAX_HISTORY) save.history.remove(save.history.size() - 1);
    }

    /** What was typed as a web address: a URL as it is, something with a dot as https://, anything else searched. */
    static String toUrl(String s) {
        s = s.trim();
        if (s.isEmpty()) return "";
        if (s.matches("(?i)^(https?|file|about|data):.*")) return s;
        if (!s.contains(" ") && (s.startsWith("localhost") || s.matches("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$"))) return "http://" + s;
        if (!s.contains(" ") && s.matches("^[^/]+\\.[a-zA-Z]{2,}(:\\d+)?(/.*)?$")) return "https://" + s;
        return SEARCH + URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static void go(String typed) {
        String url = toUrl(typed);
        if (url.isEmpty()) return;
        Tab t = tab();
        t.url = url;
        view = View.PAGE;
        if (t.web != null) Web.load(t.web, url);
        else if (!Web.installed() && !accepted) return;   // asks to download Chromium first
        else Web.start();
        store();
    }

    private static void newTab(String url) {
        load();
        if (tabs.size() >= MAX_TABS) {
            PhoneUI.toast("Up to " + MAX_TABS + " tabs");
            return;
        }
        tabs.add(new Tab(""));
        switchTo(tabs.size() - 1);
        if (url != null) go(url);
        store();
    }

    private static void switchTo(int i) {
        Tab old = tab();
        current = i;
        pace(old);
        pace(tab());
        view = View.PAGE;
        store();
    }

    private static void closeTab(int i) {
        Tab t = tabs.remove(i);
        if (t.web != null) Web.close(t.web);
        if (tabs.isEmpty()) tabs.add(new Tab(""));
        if (current >= i && current > 0) current--;
        pace(tab());
        store();
    }

    private static String host(String url) {
        try {
            String h = URI.create(url).getHost();
            if (h != null) return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception ignored) {
        }
        return url;
    }

    private static Mark mark(String url) {
        for (Mark m : save.bookmarks) if (m.url.equals(url)) return m;
        return null;
    }

    // ------------------------------------------------------------------ input

    static void key(KeyEvent e) {
        Tab t = tab();
        if (t.web == null) return;
        Web.key(t.web, e);
        if (e.isConfirmation()) Web.chr(t.web, 13);   // Enter also types a return, which is what submits forms
        else if (e.key() == InputConstants.KEY_BACKSPACE) Web.chr(t.web, 8);   // like a real keyboard: some pages only listen for this
    }

    static void keyUp(KeyEvent e) {
        Tab t = tab();
        if (t.web != null) Web.keyUp(t.web, e);
    }

    static void typed(int codepoint) {
        Tab t = tab();
        if (t.web != null) Web.chr(t.web, codepoint);
    }

    static void scroll(double amount) {
        Tab t = tab();
        if (view == View.PAGE && t.web != null && t.bw > 0) {
            if (!Float.isNaN(PhoneUI.mx)) Web.wheel(t.web, px, py, amount);
            return;
        }
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    // ------------------------------------------------------------------ drawing

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        if (!Web.present()) {
            if (Web.broken) notice(c, 30, H, "This MCEF Modern version doesn't work with the phone.", "Get MCEF Modern", () -> openOutside(MCEF_PAGE));
            else notice(c, 30, H, "Browsing needs the MCEF Modern mod.", "Get MCEF Modern", () -> openOutside(MCEF_PAGE));
            return;
        }
        load();
        switch (view) {
            case PAGE -> drawPage(c, W, H);
            case TABS -> drawTabs(c, W, H);
            case MENU -> drawMenu(c, W, H);
            case HISTORY -> drawHistory(c, W, H);
            case SHARE -> drawShare(c, W, H);
        }
    }

    private static void drawPage(Canvas c, int W, int H) {
        Tab t = tab();
        // address bar
        float x0 = 4, y0 = 14, x1 = W - 4, y1 = 27;
        boolean typing = PhoneUI.field == address;
        c.round(x0, y0, x1, y1, 2, Theme.field, 1);
        c.outline(x0, y0, x1, y1, typing ? Theme.accent : PhoneUI.hover(x0, y0, x1, y1) ? Theme.mut : Theme.line, 2);
        if (typing) address.drawLine(c, x0 + 5, y0 + 3, (int) (x1 - x0 - 10), true, "Search or address", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        else {
            String shown = t.url.isEmpty() ? "Search or address" : host(t.url);
            shown = PhoneUI.fit(c, shown, x1 - x0 - 10);
            c.text(shown, (x0 + x1 - c.width(shown)) / 2, y0 + 3, t.url.isEmpty() ? Theme.fnt : Theme.txt);
        }
        c.tap(x0, y0, x1, y1, p -> {
            PhoneUI.keepFocus();
            if (PhoneUI.field != address) {   // first click: the whole address selected, so typing replaces it
                address.set(t.url);
                address.anchor = 0;
                address.cursor = address.text.length();
                PhoneUI.focus(address);
                return;
            }
            address.clickLine(p[0] - x0 - 5);   // already typing: put the cursor there
        });
        if (t.loading) {   // a moving bar while loading
            float w = W * 0.3F, at = (Util.getMillis() % 1200) / 1200F * (W + w) - w;
            c.fill(Math.max(0, at), 28, Math.min(W, at + w), 29, Theme.accent, 2);
        }
        c.fill(0, 29, W, 30, Theme.line, 1);

        float top = 30, bottom = H - 15;
        if (t.url.isEmpty()) startPage(c, W, top, bottom);
        else if (t.web == null && !Web.ready()) waiting(c, W, top, bottom);
        else {
            if (t.web == null) {
                t.web = Web.create(t.url);
                t.bw = t.bh = 0;
                pace(t);
            }
            if (t.web != null) page(c, t, W, top, bottom);
        }
        bottomBar(c, t, W, H);
    }

    private static void page(Canvas c, Tab t, int W, float top, float bottom) {
        float k = CSS_WIDTH / Math.min(PhoneUI.W, PhoneUI.H);
        int bw = Math.round(W * k), bh = Math.round((bottom - top) * k);
        if (bw != t.bw || bh != t.bh) {
            t.bw = bw;
            t.bh = bh;
            Web.resize(t.web, bw, bh);
        }
        GpuTextureView v = Web.view(t.web);
        if (v != null) {
            if (v != lastView) {
                Platform.P.external(VIEW, v, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                lastView = v;
            }
            c.image(VIEW, 0, top, W, bottom, 0, 0, 1, 1, 2);
        } else {
            String s = "Loading...";
            c.text(s, (W - c.width(s)) / 2F, (top + bottom) / 2 - 4, Theme.mut);
        }
        float sx = bw / (float) W, sy = bh / (bottom - top);
        // the pointer moving over the page (hover menus, links lighting up)
        float mx = PhoneUI.mx, my = PhoneUI.my;
        if (!PhoneUI.pressing() && !Float.isNaN(mx) && my >= top && my < bottom && (mx != lastMx || my != lastMy)) {
            px = (int) (mx * sx);
            py = (int) ((my - top) * sy);
            Web.move(t.web, px, py);
        }
        lastMx = mx;
        lastMy = my;
        c.gesture(0, top, W, bottom, new Canvas.Gesture() {
            @Override
            public void press(float[] p) {
                PhoneUI.keepFocus();
                PhoneUI.focus(KEYS);
                Web.focus(t.web);
                px = (int) (p[0] * sx);
                py = (int) ((p[1] - top) * sy);
                long now = Util.getMillis();
                boolean twice = now - lastPressAt < 350 && Math.abs(px - lastPressX) < 8 && Math.abs(py - lastPressY) < 8;
                lastPressAt = twice ? 0 : now;
                lastPressX = px;
                lastPressY = py;
                Web.click(t.web, px, py, true, twice);
            }

            @Override
            public void move(float[] p) {
                int x = (int) (p[0] * sx), y = (int) ((p[1] - top) * sy);
                if (x != px || y != py) {
                    px = x;
                    py = y;
                    Web.drag(t.web, px, py);   // with the button held (scrollbars, selecting text)
                }
            }

            @Override
            public void release(float[] p) {
                Web.click(t.web, px, py, false, false);
            }
        });
    }

    private static void bottomBar(Canvas c, Tab t, int W, int H) {
        float y0 = H - 15;
        c.fill(0, y0, W, y0 + 1, Theme.line, 1);
        float slot = W / 5F;
        boolean live = t.web != null;
        button(c, 0, slot, y0, null, Tex.SMALL_ARROW_LEFT, live && t.back, () -> Web.back(t.web));
        button(c, 1, slot, y0, null, Tex.SMALL_ARROW_RIGHT, live && t.fwd, () -> Web.forward(t.web));
        button(c, 2, slot, y0, null, t.loading ? Tex.BROWSER_STOP : Tex.BROWSER_RELOAD, live, () -> {
            if (t.loading) Web.stop(t.web);
            else Web.reload(t.web);
        });
        button(c, 3, slot, y0, null, Tex.BROWSER_BOOKMARK, true, () -> {
            view = View.MENU;
            scroll = 0;
        });
        // tabs
        float cx = 4.5F * slot;
        boolean hot = PhoneUI.hover(4 * slot, y0, W, H);
        int col = hot ? Theme.dark(Theme.accent) : Theme.accent;
        c.tinted(Tex.BROWSER_TABS, cx - 4, y0 + 4, 8, 8, col, 3);
        c.hit(4 * slot, y0, W, H, p -> {
            view = View.TABS;
            scroll = 0;
        });
    }

    private static void button(Canvas c, int i, float slot, float y0, String glyph, Identifier icon, boolean on, Runnable action) {
        float x0 = i * slot, x1 = x0 + slot, cx = x0 + slot / 2;
        boolean hot = on && PhoneUI.hover(x0, y0, x1, y0 + 15);
        int col = !on ? Theme.fnt : hot ? Theme.dark(Theme.accent) : Theme.accent;
        if (icon != null) c.tinted(icon, cx - 4, y0 + 4, 8, 8, col, 3);
        else c.text(glyph, cx - c.width(glyph) / 2F, y0 + 4, col);
        if (on) c.hit(x0, y0, x1, y0 + 15, p -> {
            PhoneUI.clickSound();
            action.run();
        });
    }

    /** Chromium isn't running yet: ask to download it (first time), show progress, or say it failed. */
    private static void waiting(Canvas c, int W, float top, float bottom) {
        if (!Web.installed() && !accepted && !Web.started()) {
            notice(c, top, bottom, "The browser needs Chromium, a one-time download.", "Download", () -> {
                accepted = true;
                Web.start();
            });
            return;
        }
        Web.start();
        if (Web.failed()) {
            notice(c, top, bottom, "Chromium couldn't start. Restart the game to try again.", null, null);
            return;
        }
        float pct = Web.percent();
        String stage = switch (Web.stage()) {
            case "DOWNLOADING" -> "Downloading Chromium";
            case "EXTRACTING" -> "Unpacking";
            case "INSTALL" -> "Installing";
            default -> "Starting";
        };
        float mid = (top + bottom) / 2;
        c.text(stage, (W - c.width(stage)) / 2F, mid - 12, Theme.txt);
        float bx0 = 20, bx1 = W - 20;
        c.round(bx0, mid, bx1, mid + 4, 2, Theme.field, 1);
        if (pct >= 0) c.round(bx0, mid, bx0 + (bx1 - bx0) * Math.min(1, pct / 100F), mid + 4, 2, Theme.accent, 2);
        if (pct >= 0) {
            String s = Math.round(pct) + "%";
            c.text(s, (W - c.width(s)) / 2F, mid + 8, Theme.mut);
        }
    }

    private static void notice(Canvas c, float top, float bottom, String text, String action, Runnable run) {
        int W = PhoneUI.W;
        List<String> lines = PhoneUI.wrap(text, W - 24);
        float y = (top + bottom) / 2 - lines.size() * 5 - (action != null ? 10 : 0);
        for (String l : lines) {
            c.text(l, (W - c.width(l)) / 2F, y, Theme.mut);
            y += 10;
        }
        if (action == null) return;
        float w = c.width(action) + 16, x0 = (W - w) / 2, y0 = y + 6;
        boolean hot = PhoneUI.hover(x0, y0, x0 + w, y0 + 15);
        c.round(x0, y0, x0 + w, y0 + 15, 3, hot ? Theme.dark(Theme.accent) : Theme.accent, 2);
        c.text(action, x0 + 8, y0 + 4, Theme.onAccent);
        c.hit(x0, y0, x0 + w, y0 + 15, p -> {
            PhoneUI.clickSound();
            run.run();
        });
    }

    /** A new tab: bookmarks, then recent pages. */
    private static void startPage(Canvas c, int W, float top, float bottom) {
        List<Row> rows = new ArrayList<>();
        if (!save.bookmarks.isEmpty()) {
            rows.add(new Row("Bookmarks", null, null));
            for (Mark m : save.bookmarks) rows.add(new Row(m.name == null || m.name.isBlank() ? host(m.url) : m.name, m.url, () -> go(m.url)));
        }
        if (!save.history.isEmpty()) {
            rows.add(new Row("Recent", null, null));
            for (int i = 0; i < Math.min(8, save.history.size()); i++) {
                String u = save.history.get(i);
                rows.add(new Row(host(u), u, () -> go(u)));
            }
        }
        if (rows.isEmpty()) {
            String s = "Type an address or search above";
            c.text(PhoneUI.fit(c, s, W - 8), 4, top + 8, Theme.mut);
            return;
        }
        list(c, W, top + 2, bottom, rows);
    }

    private record Row(String title, String sub, Runnable open) {
    }

    /** A scrolling list; rows without an action are headings. */
    private static void list(Canvas c, int W, float top, float bottom, List<Row> rows) {
        float h = 0;
        for (Row r : rows) h += r.open == null ? 14 : 22;
        maxScroll = Math.max(0, h - (bottom - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, bottom);
        float y = top - scroll;
        for (Row r : rows) {
            if (r.open == null) {
                c.text(PhoneUI.bold(r.title), 6, y + 4, Theme.mut, 1);
                y += 14;
                continue;
            }
            float ry = y;
            boolean hot = PhoneUI.hover(0, ry, W, ry + 22) && PhoneUI.my >= top && PhoneUI.my < bottom;
            if (hot) c.fill(0, ry, W, ry + 22, Theme.hover, 1);
            c.text(PhoneUI.fit(c, r.title, W - 12), 6, ry + 3, Theme.txt);
            if (r.sub != null) c.text(PhoneUI.fit(c, r.sub, W - 12), 6, ry + 12, Theme.fnt);
            c.hit(0, ry, W, ry + 22, p -> {
                PhoneUI.clickSound();
                r.open.run();
            });
            y += 22;
        }
        c.noClip();
        if (maxScroll > 0) PhoneUI.scrollbar(c, top, bottom, scroll, maxScroll, v -> scroll = v);
    }

    private static void drawTabs(Canvas c, int W, int H) {
        PhoneUI.backButton(c, "Back", () -> view = View.PAGE);
        String add = "+ New";
        boolean hot = PhoneUI.hover(W - c.width(add) - 10, 12, W, 30);
        c.text(add, W - 6 - c.width(add), 18, hot ? Theme.dark(Theme.accent) : Theme.accent);
        c.hit(W - c.width(add) - 10, 12, W, 30, p -> newTab(null));
        c.fill(0, 30, W, 31, Theme.line, 1);
        float top = 31, bottom = H;
        maxScroll = Math.max(0, tabs.size() * 24 - (bottom - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, bottom);
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            float y = top + i * 24 - scroll;
            int idx = i;
            boolean on = i == current;
            boolean rowHot = PhoneUI.hover(0, y, W - 18, y + 24) && PhoneUI.my >= top;
            if (on || rowHot) c.fill(0, y, W, y + 24, on ? Theme.card : Theme.hover, 1);
            String title = t.url.isEmpty() ? "New tab" : host(t.url);
            c.text(PhoneUI.fit(c, title, W - 28), 6, y + 4, on ? Theme.accent : Theme.txt);
            if (!t.url.isEmpty()) c.text(PhoneUI.fit(c, t.url, W - 28), 6, y + 13, Theme.fnt);
            c.hit(0, y, W - 18, y + 24, p -> {
                PhoneUI.clickSound();
                switchTo(idx);
            });
            boolean xHot = PhoneUI.hover(W - 18, y, W, y + 24) && PhoneUI.my >= top;
            c.text("\u2715", W - 13, y + 8, xHot ? PhoneUI.RED : Theme.mut);
            c.hit(W - 18, y, W, y + 24, p -> {
                PhoneUI.clickSound();
                closeTab(idx);
            });
        }
        c.noClip();
    }

    private static void drawMenu(Canvas c, int W, int H) {
        PhoneUI.backButton(c, "Back", () -> view = View.PAGE);
        c.fill(0, 30, W, 31, Theme.line, 1);
        Tab t = tab();
        List<Row> rows = new ArrayList<>();
        if (!t.url.isEmpty()) {
            Mark m = mark(t.url);
            rows.add(new Row(m == null ? "Add bookmark" : "Remove bookmark", null, () -> {
                if (m == null) {
                    Mark n = new Mark();
                    n.url = t.url;
                    n.name = host(t.url);
                    save.bookmarks.add(n);
                    PhoneUI.toast("Bookmarked");
                } else save.bookmarks.remove(m);
                store();
            }));
            rows.add(new Row("Share to chat", null, () -> {
                view = View.SHARE;
                scroll = 0;
            }));
            rows.add(new Row("Copy link", null, () -> {
                Minecraft.getInstance().keyboardHandler.setClipboard(t.url);
                PhoneUI.toast("Copied");
            }));
            rows.add(new Row("Open on computer", null, () -> openOutside(t.url)));
        }
        rows.add(new Row("History", null, () -> {
            view = View.HISTORY;
            scroll = 0;
        }));
        if (!save.bookmarks.isEmpty()) {
            rows.add(new Row("Bookmarks", null, null));
            for (Mark m : save.bookmarks) rows.add(new Row(m.name == null || m.name.isBlank() ? host(m.url) : m.name, m.url, () -> go(m.url)));
        }
        list(c, W, 31, H, rows);
    }

    private static void drawHistory(Canvas c, int W, int H) {
        PhoneUI.backButton(c, "Back", () -> {
            view = View.MENU;
            scroll = 0;
        });
        if (!save.history.isEmpty()) {
            String clear = "Clear";
            boolean hot = PhoneUI.hover(W - c.width(clear) - 10, 12, W, 30);
            c.text(clear, W - 6 - c.width(clear), 18, hot ? Theme.dark(PhoneUI.RED) : PhoneUI.RED);
            c.hit(W - c.width(clear) - 10, 12, W, 30, p -> {
                save.history.clear();
                store();
            });
        }
        c.fill(0, 30, W, 31, Theme.line, 1);
        List<Row> rows = new ArrayList<>();
        for (String u : save.history) rows.add(new Row(host(u), u, () -> go(u)));
        if (rows.isEmpty()) c.text("Nothing yet", 6, 38, Theme.mut);
        else list(c, W, 31, H, rows);
    }

    /** Pick a chat to send this page's link to. */
    private static void drawShare(Canvas c, int W, int H) {
        PhoneUI.backButton(c, "Back", () -> {
            view = View.MENU;
            scroll = 0;
        });
        String title = "Send to";
        c.text(PhoneUI.bold(title), (W - c.width(title)) / 2F, 18, Theme.txt, 1);
        c.fill(0, 30, W, 31, Theme.line, 1);
        String url = tab().url;
        List<Row> rows = new ArrayList<>();
        for (EssentialBridge.Chat ch : EssentialBridge.chats) {
            if (ch.id() < 0) continue;
            rows.add(new Row(ch.title(), null, () -> {
                if (EssentialBridge.send(ch.id(), url)) {
                    view = View.PAGE;
                    PhoneUI.openChat(ch);
                } else PhoneUI.toast("Couldn't send");
            }));
        }
        if (rows.isEmpty()) c.text("No chats", 6, 38, Theme.mut);
        else list(c, W, 31, H, rows);
    }

    /** A link tapped in a chat: opens here, in a new tab (or this one, if it's empty). */
    static void openLink(String url) {
        if (!HomeScreen.installed("browser")) {
            PhoneUI.toast("Get Browser from the App Store");
            return;
        }
        PhoneUI.open(PhoneUI.Page.BROWSER);
        if (!tab().url.isEmpty() && tabs.size() < MAX_TABS) {
            tabs.add(new Tab(""));
            switchTo(tabs.size() - 1);
        }
        go(url);
    }

    private static void openOutside(String url) {
        try {
            ConfirmLinkScreen.confirmLinkNow(null, URI.create(url));   // the game's own "open this link?" screen
        } catch (Exception e) {
            PhoneUI.toast("Can't open that link");
        }
    }

    // ------------------------------------------------------------------ MCEF, by reflection (it's optional)

    /** MCEF Modern's API, reached by name so the phone runs without it. */
    private static final class Web {
        private static Boolean present;
        private static boolean linked, broken;
        private static Method init, stage, percent, future, create;
        private static Method resize, focus, clicked, released, scrolled, moved, keyPressed, keyReleased, charTyped, view, close, cef;
        private static Method loadUrl, goBack, goForward, canBack, canForward, reload, stop, loading, getUrl, js, fps;
        private static Object initialization;
        private static volatile Object api;
        private static volatile boolean failed;

        static boolean present() {
            if (present == null) present = FabricLoader.getInstance().isModLoaded("mcef-modern");
            return present && !broken;
        }

        /** Chromium has been downloaded before (MCEF keeps it under config/mcef-modern/jcef). */
        static boolean installed() {
            Path dir = FabricLoader.getInstance().getConfigDir().resolve("mcef-modern").resolve("jcef");
            try (var s = Files.list(dir)) {
                return s.findAny().isPresent();
            } catch (Exception e) {
                return false;
            }
        }

        private static boolean link() {
            if (linked) return !broken;
            linked = true;
            try {
                ClassLoader l = BrowserApp.class.getClassLoader();
                Class<?> a = Class.forName("net.dimaskama.mcef.api.MCEFApi", true, l);
                Class<?> i = Class.forName("net.dimaskama.mcef.api.MCEFApi$Initialization", true, l);
                Class<?> b = Class.forName("net.dimaskama.mcef.api.MCEFBrowser", true, l);
                Class<?> c = Class.forName("org.cef.browser.CefBrowser", true, l);
                init = a.getMethod("initialize");
                create = a.getMethod("createBrowser", String.class, boolean.class);
                stage = i.getMethod("getStage");
                percent = i.getMethod("getPercentage");
                future = i.getMethod("getFuture");
                resize = b.getMethod("resize", int.class, int.class);
                focus = b.getMethod("setFocus", boolean.class);
                clicked = b.getMethod("onMouseClicked", MouseButtonEvent.class, boolean.class);
                released = b.getMethod("onMouseReleased", MouseButtonEvent.class);
                scrolled = b.getMethod("onMouseScrolled", int.class, int.class, double.class);
                moved = b.getMethod("onMouseMoved", int.class, int.class);
                keyPressed = b.getMethod("onKeyPressed", KeyEvent.class);
                keyReleased = b.getMethod("onKeyReleased", KeyEvent.class);
                charTyped = b.getMethod("onCharTyped", CharacterEvent.class);
                view = b.getMethod("getTextureView");
                close = b.getMethod("close");
                cef = b.getMethod("getCefBrowser");
                loadUrl = c.getMethod("loadURL", String.class);
                goBack = c.getMethod("goBack");
                goForward = c.getMethod("goForward");
                canBack = c.getMethod("canGoBack");
                canForward = c.getMethod("canGoForward");
                reload = c.getMethod("reload");
                stop = c.getMethod("stopLoad");
                loading = c.getMethod("isLoading");
                getUrl = c.getMethod("getURL");
                js = c.getMethod("executeJavaScript", String.class, String.class, int.class);
                fps = c.getMethod("setWindowlessFrameRate", int.class);
                return true;
            } catch (Throwable e) {
                Phone.LOG.warn("MCEF Modern doesn't match what the phone expects: {}", e.toString());
                broken = true;
                return false;
            }
        }

        private static Object call(Method m, Object on, Object... args) {
            if (m == null || on == null) return null;
            try {
                return m.invoke(on, args);
            } catch (Throwable e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                Phone.LOG.warn("Browser: {} failed: {}", m.getName(), cause.toString());
                return null;
            }
        }

        static boolean started() {
            return initialization != null;
        }

        /** Starts Chromium (downloading it the first time). */
        @SuppressWarnings("unchecked")
        static void start() {
            if (initialization != null || !link()) return;
            try {
                initialization = init.invoke(null);
                ((CompletableFuture<Object>) future.invoke(initialization)).whenComplete((a, e) -> {
                    if (e != null) failed = true;
                    else api = a;
                });
            } catch (Throwable e) {
                Phone.LOG.warn("Couldn't start MCEF: {}", e.toString());
                failed = true;
            }
        }

        static boolean ready() {
            return api != null;
        }

        static boolean failed() {
            return failed || broken;
        }

        static String stage() {
            Object s = call(stage, initialization);
            return s == null ? "" : s.toString();
        }

        static float percent() {
            Object p = call(percent, initialization);
            return p instanceof Float f ? f : -1;
        }

        static Object create(String url) {
            if (api == null) return null;
            return call(create, api, url, false);
        }

        private static Object cef(Object web) {
            return call(cef, web);
        }

        static void resize(Object web, int w, int h) {
            call(resize, web, w, h);
        }

        static void focus(Object web) {
            call(focus, web, true);
        }

        static void click(Object web, int x, int y, boolean down, boolean twice) {
            MouseButtonEvent e = new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            if (down) call(clicked, web, e, twice);
            else call(released, web, e);
        }

        static void wheel(Object web, int x, int y, double amount) {
            call(scrolled, web, x, y, amount);
        }

        static void move(Object web, int x, int y) {
            call(moved, web, x, y);
        }

        private static Method sendMouse, uiComponent;
        private static boolean noDrag;

        /** A move with the left button held. MCEF sends these without the "button down" flag, so Chromium ignores
         * them as drags (scrollbars, selecting text); send the event the way a real mouse does instead. */
        static void drag(Object web, int x, int y) {
            Object b = cef(web);
            if (!noDrag && b != null) {
                try {
                    if (sendMouse == null) {
                        ClassLoader l = BrowserApp.class.getClassLoader();
                        sendMouse = Class.forName("org.cef.browser.CefBrowser_N", true, l).getDeclaredMethod("sendMouseEvent", java.awt.event.MouseEvent.class);
                        sendMouse.setAccessible(true);
                        uiComponent = Class.forName("org.cef.browser.CefBrowser", true, l).getMethod("getUIComponent");
                    }
                    java.awt.Component comp = (java.awt.Component) uiComponent.invoke(b);
                    sendMouse.invoke(b, new java.awt.event.MouseEvent(comp, java.awt.event.MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(),
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x, y, 0, false, java.awt.event.MouseEvent.BUTTON1));
                    return;
                } catch (Throwable e) {
                    Phone.LOG.warn("Browser: dragging falls back to plain moves: {}", e.toString());
                    noDrag = true;
                }
            }
            move(web, x, y);
        }

        static void key(Object web, KeyEvent e) {
            call(keyPressed, web, e);
        }

        static void keyUp(Object web, KeyEvent e) {
            call(keyReleased, web, e);
        }

        static void chr(Object web, int codepoint) {
            call(charTyped, web, new CharacterEvent(codepoint));
        }

        static GpuTextureView view(Object web) {
            return (GpuTextureView) call(view, web);
        }

        static void close(Object web) {
            call(close, web);
        }

        static void load(Object web, String url) {
            call(loadUrl, cef(web), url);
        }

        static void back(Object web) {
            call(goBack, cef(web));
        }

        static void forward(Object web) {
            call(goForward, cef(web));
        }

        static boolean canBack(Object web) {
            return Boolean.TRUE.equals(call(canBack, cef(web)));
        }

        static boolean canForward(Object web) {
            return Boolean.TRUE.equals(call(canForward, cef(web)));
        }

        static void reload(Object web) {
            call(reload, cef(web));
        }

        static void stop(Object web) {
            call(stop, cef(web));
        }

        static boolean loading(Object web) {
            return Boolean.TRUE.equals(call(loading, cef(web)));
        }

        static String url(Object web) {
            return (String) call(getUrl, cef(web));
        }

        static void js(Object web, String code) {
            call(js, cef(web), code, "", 0);
        }

        static void fps(Object web, int rate) {
            call(fps, cef(web), rate);
        }
    }
}
