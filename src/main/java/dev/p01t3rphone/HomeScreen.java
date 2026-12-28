package dev.p01t3rphone;

import net.minecraft.resources.Identifier;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * The home screen: clock, date and the app grid. Apps open when the click is let go over them.
 * Holding an app (or pressing Edit) enters edit mode: icons jiggle, drag one and the others make room,
 * and it snaps into the grid slot you drop it on. Done (or a tap on empty space) leaves edit mode.
 */
final class HomeScreen {
    /** An app: its id, name, how it opens, a line for the App Store, and whether it's a game. */
    record App(String id, String name, Runnable open, String about, boolean game) {
    }

    static final List<App> APPS = List.of(
            new App("chat", "Chat", () -> PhoneUI.open(PhoneUI.Page.LIST), "Your Essential chats", false),
            new App("photos", "Photos", () -> PhoneUI.open(PhoneUI.Page.PHOTOS), "Screenshots and saved pictures", false),
            new App("settings", "Settings", () -> PhoneUI.open(PhoneUI.Page.SETTINGS), "How the phone looks and works", false),
            new App("store", "App Store", () -> PhoneUI.open(PhoneUI.Page.STORE), "Add and remove apps", false),
            new App("calc", "Calculator", () -> PhoneUI.open(PhoneUI.Page.CALC), "Sums", false),
            new App("notes", "Notes", () -> PhoneUI.open(PhoneUI.Page.NOTES), "Notes that save themselves", false),
            new App("calls", "Phone", () -> PhoneUI.open(PhoneUI.Page.CALLS), "Voice chat calls", false),
            new App("contacts", "Contacts", () -> PhoneUI.open(PhoneUI.Page.CONTACTS), "Friends and requests", false),
            new App("camera", "Camera", () -> PhoneUI.open(PhoneUI.Page.CAMERA), "Square photos and selfies", false),
            new App("paint", "Paint", () -> PhoneUI.open(PhoneUI.Page.PAINT), "Pixel art in 16 colours", false),
            new App("minefinder", "MineFinder", () -> PhoneUI.open(PhoneUI.Page.MINEFINDER), "How similar are you and a friend?", false),
            new App("spotify", "Spotify", () -> PhoneUI.open(PhoneUI.Page.SPOTIFY), "Control Spotify on your computer", false),
            new App("maps", "Maps", () -> PhoneUI.open(PhoneUI.Page.MAPS), "Where you've been, and your waypoints", false),
            new App("compass", "Compass", () -> PhoneUI.open(PhoneUI.Page.COMPASS), "Which way you're facing, and where you are", false),
            new App("health", "Health", () -> PhoneUI.open(PhoneUI.Page.HEALTH), "Walked, mined, placed and killed", false),
            new App("server", "Server", () -> PhoneUI.open(PhoneUI.Page.SERVER), "Who's on, and a ping when friends join", false),
            new App("clock", "Clock", () -> PhoneUI.open(PhoneUI.Page.CLOCK), "The time, and a timer", false),
            new App("browser", "Browser", () -> PhoneUI.open(PhoneUI.Page.BROWSER), "Web pages (needs MCEF Modern)", false),
            new App("snake", "Snake", () -> PhoneUI.open(PhoneUI.Page.SNAKE), "Eat apples, don't bite yourself", true),
            new App("tetris", "Tetris", () -> PhoneUI.open(PhoneUI.Page.TETRIS), "Stack the blocks, clear the lines", true),
            new App("flappy", "Flappy", () -> PhoneUI.open(PhoneUI.Page.FLAPPY), "Flap through the pipes", true),
            new App("pong", "Pong", () -> PhoneUI.open(PhoneUI.Page.PONG), "Beat the phone to 7", true),
            new App("crossy", "Crossy", () -> PhoneUI.open(PhoneUI.Page.CROSSY), "Hop across roads and rivers", true),
            new App("chess", "Chess", () -> PhoneUI.open(PhoneUI.Page.CHESS), "Play the phone: easy, medium or hard", true),
            new App("connect4", "Connect 4", () -> PhoneUI.open(PhoneUI.Page.CONNECT4), "Four in a row before the phone", true),
            new App("tictactoe", "Tic Tac Toe", () -> PhoneUI.open(PhoneUI.Page.TICTACTOE), "Three in a row before the phone", true),
            new App("craftmine", "CraftMine", () -> PhoneUI.open(PhoneUI.Page.CRAFTMINE), "A small world to build in", true));
    /** Always on the home screen. */
    static final java.util.Set<String> FIXED = java.util.Set.of("settings", "store", "photos");
    /** On the home screen until removed (the rest come from the App Store). */
    static final String DEFAULT_INSTALLED = "chat,photos,settings,store,calc,notes,calls,contacts,camera,paint,snake";

    static boolean installed(String id) {
        if (FIXED.contains(id)) return true;
        for (String s : PhoneConfig.installedApps.split(",")) if (s.trim().equals(id)) return true;
        return false;
    }

    static void setInstalled(String id, boolean on) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String s : PhoneConfig.installedApps.split(",")) if (!s.isBlank()) set.add(s.trim());
        if (on) set.add(id);
        else set.remove(id);
        PhoneConfig.installedApps = String.join(",", set);
        PhoneUI.settingsChanged();
        PhoneUI.saveIfChanged();
    }

    private static final long HOLD_MS = 450;
    private static final int GRID_TOP = 18;   // just under the status bar (the clock and date are on the lock screen)

    static boolean editing;
    private static String dragging;               // app being moved
    private static float dragX, dragY, grabX, grabY;
    private static final Map<String, float[]> shown = new HashMap<>();   // animated icon positions
    // pages, like a phone's: which one, where the swipe has got to (in pages), and the edge timer while dragging an app
    private static int page;
    private static float pageShown, swipe;
    private static boolean swiping;
    private static long edgeSince;

    private HomeScreen() {
    }

    static void reset() {
        editing = false;
        dragging = null;
        shown.clear();
        swiping = false;
        swipe = 0;
    }

    static void firstPage() {
        page = 0;
    }

    /** Esc in edit mode leaves it. */
    static boolean back() {
        if (!editing) return false;
        editing = false;
        dragging = null;
        return true;
    }

    private static List<App> order() {
        List<App> out = new ArrayList<>();
        for (List<App> pg : pages()) out.addAll(pg);
        return out;
    }

    /** Apps per page: as many rows as fit above the page dots. */
    private static int perPage() {
        int rows = Math.max(1, (int) Math.floor((PhoneUI.H - GRID_TOP - 10) / step()));
        return rows * cols();
    }

    /**
     * The pages: the saved order, "|" starting a new page. Apps not placed yet go on the last page; a page with too
     * many (turned sideways, say) passes its last ones on to the start of the next.
     */
    private static List<List<App>> pages() {
        List<List<App>> out = new ArrayList<>();
        List<App> cur = new ArrayList<>(), seen = new ArrayList<>();
        for (String id : PhoneConfig.appOrder.split(",")) {
            id = id.trim();
            if (id.equals("|")) {
                out.add(cur);
                cur = new ArrayList<>();
                continue;
            }
            for (App a : APPS)
                if (a.id.equals(id) && !seen.contains(a) && installed(a.id)) {
                    cur.add(a);
                    seen.add(a);
                }
        }
        for (App a : APPS) if (!seen.contains(a) && installed(a.id)) cur.add(a);   // new apps: at the end
        out.add(cur);
        out.removeIf(List::isEmpty);
        if (out.isEmpty()) out.add(new ArrayList<>());
        overflow(out);
        return out;
    }

    private static void savePages(List<List<App>> pgs) {
        StringBuilder b = new StringBuilder();
        boolean first = true;
        for (List<App> pg : pgs) {
            if (pg.isEmpty()) continue;
            if (!first) b.append(",|");
            for (App a : pg) b.append(b.length() == 0 ? "" : ",").append(a.id);
            first = false;
        }
        PhoneConfig.appOrder = b.toString();
        PhoneUI.settingsChanged();
    }

    // grid geometry
    private static float unit() {
        return PhoneUI.icon() / 16F;
    }

    /** Height of one grid row: icon, half-size label and a gap. */
    private static float step() {
        return PhoneUI.icon() + Math.round(6 * unit()) + 8;
    }

    private static int cols() {
        return PhoneUI.W > PhoneUI.H ? 6 : 4;   // sideways there's room for more across
    }

    private static float colW() {
        return (PhoneUI.W - 8) / (float) cols();
    }

    private static float slotX(int i) {
        return Math.round(4 + colW() * (i % cols()) + (colW() - PhoneUI.icon()) / 2F);
    }

    private static float slotY(int i) {
        return GRID_TOP + (i / cols()) * step();
    }

    /** Grid slot nearest a point (for dropping). */
    private static int slotAt(float x, float y, int count) {
        int c = Math.max(0, Math.min(cols() - 1, (int) Math.floor((x - 4) / colW())));
        int r = Math.max(0, (int) Math.floor((y - GRID_TOP + step() / 3F) / step()));
        return Math.max(0, Math.min(count - 1, r * cols() + c));
    }

    // ------------------------------------------------------------------ drawing

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        float icon = PhoneUI.icon();
        Theme.Wallpaper wp = Theme.wallpaper();
        int ink = wp.light() ? 0xFF15151A : 0xFFFFFFFF;
        Theme.paintWallpaper(c, W, H, false);
        // empty space: leaves edit mode when tapped
        c.gesture(0, 0, W, H, new Canvas.Gesture() {
            float sx, lx;
            boolean moved;

            @Override
            public void press(float[] p) {
                sx = lx = p[0];
                moved = false;
            }

            @Override
            public void move(float[] p) {
                if (Math.abs(p[0] - sx) > 3) moved = true;
                if (moved) swipeMove(p[0] - lx);
                lx = p[0];
            }

            @Override
            public void release(float[] p) {
                if (moved) swipeEnd();
                else if (editing) editing = false;
            }
        });
        PhoneUI.statusBar(c, ink);   // edit mode ends with the home button or a tap on empty space

        // the pages: each app's slot on its page; with one being dragged, the rest of its new page close up round it
        List<List<App>> pgs = pages();
        App held = null;
        if (dragging != null) for (List<App> pg : pgs) for (App a : pg) if (a.id.equals(dragging)) held = a;
        if (held != null) {   // dragged to the screen's edge and held there: the next / previous page
            boolean left = dragX < 8, right = dragX > W - 8;
            if (!left && !right) edgeSince = 0;
            else if (edgeSince == 0) edgeSince = Util.getMillis();
            else if (Util.getMillis() - edgeSince > 550) {
                edgeSince = Util.getMillis();
                page = Math.max(0, Math.min(pgs.size(), page + (right ? 1 : -1)));   // past the last: a new, empty page
            }
        }
        page = Math.max(0, Math.min(pgs.size() - (held != null ? 0 : 1), page));
        List<List<App>> layout = new ArrayList<>();
        for (List<App> pg : pgs) {
            List<App> copy = new ArrayList<>(pg);
            if (held != null) copy.remove(held);
            layout.add(copy);
        }
        while (layout.size() <= page) layout.add(new ArrayList<>());
        if (held != null) {
            List<App> target = layout.get(page);
            target.add(Math.min(target.size(), slotAt(dragX - grabX + icon / 2F, dragY - grabY + icon / 2F, target.size() + 1)), held);
            overflow(layout);   // a full page: its last app shows on the next one (as it will when dropped)
        }
        // the swipe: the pages slide along with your finger, then settle on one
        float goal = page - (swiping ? swipe / W : 0);
        pageShown += (goal - pageShown) * (swiping ? 1 : 0.3F);
        if (Math.abs(goal - pageShown) < 0.002F) pageShown = goal;
        long now = Util.getMillis();
        float col = colW();
        for (int pi = 0; pi < layout.size(); pi++) {
            float off = (pi - pageShown) * W;
            if (off <= -W || off >= W) continue;
            List<App> pg = layout.get(pi);
            for (int i = 0; i < pg.size(); i++) {
                App a = pg.get(i);
                float tx = slotX(i), ty = slotY(i);   // its spot on its own page (the page's slide is added below)
                float[] pos = shown.computeIfAbsent(a.id, k -> new float[]{tx, ty});
                pos[0] += (tx - pos[0]) * 0.35F;   // slide into place
                pos[1] += (ty - pos[1]) * 0.35F;
                if (Math.abs(tx - pos[0]) < 0.3F) pos[0] = tx;
                if (Math.abs(ty - pos[1]) < 0.3F) pos[1] = ty;
                if (a == held) continue;
                float x0 = Math.round(pos[0] + off), y0 = Math.round(pos[1]);
                if (x0 < -1 || x0 + icon > W + 1) continue;   // half off the screen mid-swipe: not drawn (it'd spill off the phone)
                if (editing && ((now / 140 + i) % 2 == 0)) y0 -= 1;   // jiggle
                drawApp(c, a, x0, y0, col, ink, false);
                float u = unit();
                c.gesture(x0 - u, y0 - u, x0 + icon + u, y0 + icon + 11, gesture(a, x0, y0));
            }
        }
        // the page dots
        int count = Math.max(pgs.size(), page + 1);
        if (count > 1) {
            float d = 3, gap = 3, total = count * d + (count - 1) * gap, dx = Math.round((W - total) / 2F), dy = H - 7;
            for (int i = 0; i < count; i++)
                c.fill(dx + i * (d + gap), dy, dx + i * (d + gap) + d, dy + d, i == page ? ink : (ink & 0xFFFFFF) | 0x66000000, 2);
        }
        if (held != null) {   // the dragged app floats on top, under the cursor
            float x0 = Math.round(dragX - grabX), y0 = Math.round(dragY - grabY);
            drawApp(c, held, x0, y0, col, ink, true);
            shown.put(held.id, new float[]{x0 - (page - pageShown) * W, y0});   // so it glides from where it was dropped
        }
    }

    /** A swipe across the home screen (on an app or not): the pages follow; let go to settle. */
    static void swipeMove(float dx) {
        if (dragging != null) return;
        swiping = true;
        swipe += dx;
    }

    static void swipeEnd() {
        if (!swiping) return;
        int count = pages().size();
        if (swipe < -PhoneUI.W / 5F) page = Math.min(count - 1, page + 1);
        else if (swipe > PhoneUI.W / 5F) page = Math.max(0, page - 1);
        swiping = false;
        swipe = 0;
    }

    /** Too many on a page: the last one moves to the start of the next (and so on). */
    private static void overflow(List<List<App>> pgs) {
        int per = perPage();
        for (int i = 0; i < pgs.size(); i++)
            while (pgs.get(i).size() > per) {
                if (i + 1 >= pgs.size()) pgs.add(new ArrayList<>());
                pgs.get(i + 1).add(0, pgs.get(i).remove(pgs.get(i).size() - 1));
            }
    }

    /** Drop the dragged app on the page and slot it's over. */
    private static void drop(App a) {
        float icon = PhoneUI.icon();
        List<List<App>> pgs = pages();
        for (List<App> pg : pgs) pg.remove(a);
        while (pgs.size() <= page) pgs.add(new ArrayList<>());
        List<App> target = pgs.get(page);
        target.add(Math.min(target.size(), slotAt(dragX - grabX + icon / 2F, dragY - grabY + icon / 2F, target.size() + 1)), a);
        overflow(pgs);
        savePages(pgs);
        page = Math.min(page, Math.max(0, pages().size() - 1));
    }

    static Identifier icon(String id) {
        return switch (id) {
            case "chat" -> Tex.CHAT_APP;
            case "photos" -> Tex.PHOTOS_APP;
            case "calc" -> Tex.CALC_APP;
            case "notes" -> Tex.NOTES_APP;
            case "calls" -> Tex.PHONE_APP;
            case "contacts" -> Tex.CONTACTS_APP;
            case "camera" -> Tex.CAMERA_APP;
            case "paint" -> Tex.PAINT_APP;
            case "snake" -> Tex.SNAKE_APP;
            case "store" -> Tex.STORE_APP;
            case "minefinder" -> Tex.MINEFINDER_APP;
            case "tetris" -> Tex.TETRIS_APP;
            case "flappy" -> Tex.FLAPPY_APP;
            case "pong" -> Tex.PONG_APP;
            case "crossy" -> Tex.CROSSY_APP;
            case "spotify" -> Tex.SPOTIFY_APP;
            case "maps" -> Tex.MAPS_APP;
            case "compass" -> Tex.COMPASS_APP;
            case "health" -> Tex.HEALTH_APP;
            case "server" -> Tex.SERVER_APP;
            case "clock" -> Tex.CLOCK_APP;
            case "chess" -> Tex.CHESS_APP;
            case "browser" -> Tex.BROWSER_APP;
            case "connect4" -> Tex.CONNECT4_APP;
            case "tictactoe" -> Tex.TICTACTOE_APP;
            case "craftmine" -> Tex.CRAFTMINE_APP;
            default -> Tex.SETTINGS_APP;
        };
    }

    private static void drawApp(Canvas c, App a, float x0, float y0, float col, int ink, boolean lifted) {
        float icon = PhoneUI.icon();
        int layer = lifted ? 8 : 2;
        float u = unit();
        boolean hot = !lifted && dragging == null && PhoneUI.hover(x0 - u, y0 - u, x0 + icon + u, y0 + icon + 11);
        c.exact(true);   // icons keep their own 16px grid at every text size
        c.image(icon(a.id), x0, y0, icon, icon, layer);
        if (hot || lifted) c.tinted(Tex.APP_OUTLINE, x0, y0, icon, icon, ink, layer + 1);
        boolean badge = !editing && (a.id.equals("chat") && EssentialBridge.unreadTotal > 0 || a.id.equals("calls") && VoiceBridge.incoming != null
                || a.id.equals("contacts") && EssentialBridge.incomingRequests > 0);
        if (badge) c.image(Tex.NOTIFICATION, x0 + icon - 5 * u, y0 - 3 * u, 8 * u, 8 * u, layer + 4);
        c.exact(false);
        if (!lifted) {   // normal size when every name fits its column (smaller text sizes), otherwise half size
            float k = labelScale(c, col);
            String label = PhoneUI.fit(c, a.name, (col - 2) / k);
            c.text(Component.literal(label).getVisualOrderText(), x0 + icon / 2F - c.width(label) * k / 2F, y0 + icon + 2, ink, k);
        }
    }

    /** 1 if the longest app name fits a grid column at normal size, else 0.5 (all names the same size either way). */
    private static float labelScale(Canvas c, float col) {
        int widest = 0;
        for (App a : APPS) widest = Math.max(widest, c.width(a.name));
        return widest <= col - 2 ? 1F : 0.5F;
    }

    /** Press, hold and release on one app icon. */
    private static Canvas.Gesture gesture(App a, float x0, float y0) {
        return new Canvas.Gesture() {
            long at;
            float px, py;
            boolean moved;

            @Override
            public void press(float[] p) {
                at = Util.getMillis();
                px = p[0];
                py = p[1];
                lx = Float.NaN;
                moved = false;
                if (editing) startDrag(p);
            }

            private void startDrag(float[] p) {
                dragging = a.id;
                grabX = p[0] - x0;
                grabY = p[1] - y0;
                dragX = p[0];
                dragY = p[1];
            }

            float lx;

            @Override
            public void move(float[] p) {
                if (Math.abs(p[0] - px) > 3 || Math.abs(p[1] - py) > 3) moved = true;
                if (!editing && moved && dragging == null) {   // a swipe that started on an app
                    swipeMove(p[0] - (Float.isNaN(lx) ? px : lx));
                    lx = p[0];
                    return;
                }
                if (!editing && !moved && Util.getMillis() - at >= HOLD_MS) {   // held still: edit mode
                    editing = true;
                    startDrag(p);
                }
                if (a.id.equals(dragging)) {
                    dragX = p[0];
                    dragY = p[1];
                }
            }

            @Override
            public void release(float[] p) {
                if (a.id.equals(dragging)) {
                    drop(a);
                    dragging = null;
                    edgeSince = 0;
                    return;
                }
                if (swiping) {
                    swipeEnd();
                    return;
                }
                float icon = PhoneUI.icon();
                boolean inside = p != null && p[0] >= x0 - 1 && p[0] < x0 + icon + 1 && p[1] >= y0 - 1 && p[1] < y0 + icon + 11;
                if (!editing && inside && Util.getMillis() - at < HOLD_MS) {
                    PhoneUI.clickSound();
                    PhoneUI.growFrom(x0, y0, icon);   // the app grows out of this icon
                    a.open.run();
                }
            }
        };
    }
}
