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
 * Folders: in edit mode, drag an app onto another and hold it there a moment, then let go: they go in a folder
 * together (drop more onto it the same way). Tap a folder to open it; tap its name to rename it; in edit mode the
 * minus on an app takes it back out. A folder with one app left becomes that app again.
 */
final class HomeScreen {
    /** An app: its id, name, how it opens, a line for the App Store, and whether it's a game. */
    record App(String id, String name, Runnable open, String about, boolean game) {
    }

    static final List<App> APPS = new ArrayList<>(List.of(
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
            new App("chess", "Chess", () -> PhoneUI.open(PhoneUI.Page.CHESS), "Play the phone or a friend", true),
            new App("connect4", "Connect 4", () -> PhoneUI.open(PhoneUI.Page.CONNECT4), "Four in a row before the phone", true),
            new App("tictactoe", "Tic Tac Toe", () -> PhoneUI.open(PhoneUI.Page.TICTACTOE), "Three in a row before the phone", true),
            new App("craftmine", "CraftMine", () -> PhoneUI.open(PhoneUI.Page.CRAFTMINE), "A small world to build in", true)));   // add-ons join at the end (see Addons)
    /** Always on the home screen. */
    static final java.util.Set<String> FIXED = java.util.Set.of("settings", "store", "photos");
    /** On the home screen until removed (the rest come from the App Store). */
    static final String DEFAULT_INSTALLED = "chat,photos,settings,store,calc,notes,calls,contacts,camera,paint,snake";

    static boolean installed(String id) {
        if (FIXED.contains(id)) return true;
        if (DevLock.locked(id)) return false;
        for (String s : PhoneConfig.installedApps.split(",")) if (s.trim().equals(id)) return true;
        return false;
    }

    static void setInstalled(String id, boolean on) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String s : PhoneConfig.installedApps.split(",")) if (!s.isBlank()) set.add(s.trim());
        if (on) set.add(id);
        else {
            set.remove(id);
            DevLock.forget(id);
        }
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

    // folders: saved in the app order as "folder~key~name~app+app+..."
    private record Folder(String key, String name, List<App> apps) {
    }

    private static final Map<String, Folder> folders = new HashMap<>();   // by its App id ("folder:" + key), rebuilt with pages()
    private static String openFolder;            // the folder open on screen (its App id), or null
    private static long openedAt;
    private static String closingFolder;   // zooming back into its icon
    private static long closingAt;
    private static int folderPage;
    private static float folderShown, folderDrag;   // the page on show (slides toward folderPage); a swipe in progress
    private static boolean folderSwiping;
    private static long folderEdgeSince;   // an app held at the open folder's side edge: since when
    private static boolean folderTurned;   // that has turned a page (so it isn't taken out until it's been back over the panel)
    private static App innerDrag;          // an app picked up inside the open folder
    private static float fPx, fPy, fPad, fCw, fRowH;   // the open folder's grid, as last drawn
    private static int fCols, fRows, fFirst;
    private static float innerX, innerY, innerGX, innerGY;
    private static final float OPEN_MS = 240, CLOSE_MS = 200;
    private static String mergeHover;            // the app the dragged one is over, and since when
    private static long mergeSince;
    private static List<List<App>> frozen;       // the layout while hovering over an app (so it doesn't slide away)
    private static final TextField folderName = new TextField(false, 24);
    private static boolean renaming;   // the folder's name is being typed (kept however the typing ends)
    private static final long MERGE_MS = 350;
    private static final long REORDER_MS = 220;
    private static int insertAt = -1, insertPage, pendingSlot = -1;   // where the dragged app sits among the others
    private static long pendingSince;

    static {
        folderName.onEnter = PhoneUI::unfocus;
    }

    private static boolean isFolder(App a) {
        return a != null && a.id.startsWith("folder:");
    }

    private static String clean(String name) {
        String n = name.replaceAll("[,~+|]", " ").trim();
        return n.isEmpty() ? "Folder" : n;
    }

    private static App folderApp(String key, String name, List<App> apps) {
        String id = "folder:" + key;
        App a = new App(id, name, () -> {
            openFolder = id;
            openedAt = Util.getMillis();
            HomeBlur.clear();   // a fresh picture of the home screen behind it
            closingFolder = null;
            folderPage = 0;
            folderShown = folderDrag = 0;
            folderSwiping = false;
            innerDrag = null;
        }, "", false);
        folders.put(id, new Folder(key, name, apps));
        return a;
    }

    private HomeScreen() {
    }

    static void reset() {
        editing = false;
        dragging = null;
        keepName();
        openFolder = closingFolder = null;
        innerDrag = null;
        shown.clear();
        swiping = false;
        swipe = 0;
    }

    static void firstPage() {
        page = 0;
    }

    /** Esc in edit mode leaves it. */
    static boolean back() {
        if (openFolder != null) {   // a folder open: close it first
            closeFolder();
            return true;
        }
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
        folders.clear();
        for (String id : PhoneConfig.appOrder.split(",")) {
            id = id.trim();
            if (id.equals("|")) {
                out.add(cur);
                cur = new ArrayList<>();
                continue;
            }
            if (id.startsWith("folder~")) {   // a folder: its installed apps (one left: just that app; none: gone)
                String[] f = id.split("~", 4);
                if (f.length < 4) continue;
                List<App> in = new ArrayList<>();
                for (String aid : f[3].split("\\+"))
                    for (App a : APPS) if (a.id.equals(aid) && !seen.contains(a) && installed(a.id)) in.add(a);
                seen.addAll(in);
                if (in.size() >= 2) cur.add(folderApp(f[1], f[2], in));
                else cur.addAll(in);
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
            for (App a : pg) b.append(b.length() == 0 ? "" : ",").append(token(a));
            first = false;
        }
        PhoneConfig.appOrder = b.toString();
        PhoneUI.settingsChanged();
    }

    /** How an app (or folder) is saved in the order. */
    private static String token(App a) {
        Folder f = folders.get(a.id);
        if (f == null) return a.id;
        StringBuilder b = new StringBuilder("folder~").append(f.key).append('~').append(clean(f.name)).append('~');
        for (int i = 0; i < f.apps.size(); i++) b.append(i == 0 ? "" : "+").append(f.apps.get(i).id);
        return b.toString();
    }

    /** Saves the pages with one folder changed (null apps: the folder's gone, its apps put back in its place). */
    private static void changeFolder(String id, String name, List<App> apps) {
        List<List<App>> pgs = pages();
        Folder f = folders.get(id);
        if (f == null) return;
        for (List<App> pg : pgs) {
            int at = -1;
            for (int i = 0; i < pg.size(); i++) if (pg.get(i).id.equals(id)) at = i;
            if (at < 0) continue;
            pg.remove(at);
            if (apps != null && apps.size() >= 2) pg.add(at, folderApp(f.key, name, apps));
            else if (apps != null) pg.addAll(at, apps);
        }
        overflow(pgs);
        savePages(pgs);
    }

    /** Done typing the folder's name (Enter, a tap elsewhere, closing it): keep it. */
    private static void keepName() {
        if (!renaming) return;
        renaming = false;
        renameOpenFolder(folderName.get());
        PhoneUI.saveIfChanged();
    }

    private static void renameOpenFolder(String name) {
        Folder f = openFolder == null ? null : folders.get(openFolder);
        if (f != null) changeFolder(openFolder, clean(name), new ArrayList<>(f.apps));
    }

    /** The minus in an open folder: the app goes back on the home screen, right after the folder. */
    private static void takeOut(App a) {
        Folder f = folders.get(openFolder);
        if (f == null) return;
        List<App> rest = new ArrayList<>(f.apps);
        rest.remove(a);
        List<List<App>> pgs = pages();
        for (List<App> pg : pgs) {
            int at = -1;
            for (int i = 0; i < pg.size(); i++) if (pg.get(i).id.equals(openFolder)) at = i;
            if (at < 0) continue;
            pg.remove(at);
            if (rest.size() >= 2) {
                pg.add(at, folderApp(f.key, f.name, rest));
                pg.add(at + 1, a);
            } else {
                pg.addAll(at, rest);
                pg.add(at + rest.size(), a);
                openFolder = null;   // one left: no folder any more
            }
        }
        overflow(pgs);
        savePages(pgs);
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
        // over another app's middle: hold still a moment to put them in a folder together (the rest stay put meanwhile).
        // Checked against where the apps were placed last frame, so the one under the cursor can't slide away first.
        float cx = dragX - grabX + icon / 2F, cy = dragY - grabY + icon / 2F;
        App over = null;
        if (held != null && !isFolder(held) && frozen != null && page < frozen.size()) {
            List<App> fp = frozen.get(page);
            for (int i = 0; i < fp.size(); i++) {
                App a = fp.get(i);
                if (a == held) continue;
                if (Math.abs(cx - (slotX(i) + icon / 2F)) < icon * 0.35F && Math.abs(cy - (slotY(i) + icon / 2F)) < icon * 0.35F) over = a;
            }
        }
        if (over == null) mergeHover = null;
        else if (!over.id.equals(mergeHover)) {
            mergeHover = over.id;
            mergeSince = Util.getMillis();
        }
        boolean mergeReady = over != null && Util.getMillis() - mergeSince >= MERGE_MS;
        List<List<App>> layout = new ArrayList<>();
        for (List<App> pg : pgs) {
            List<App> copy = new ArrayList<>(pg);
            if (held != null) copy.remove(held);
            layout.add(copy);
        }
        while (layout.size() <= page) layout.add(new ArrayList<>());
        if (held == null) insertAt = -1;
        else if (over != null) layout = frozen;   // hovering to make a folder: nothing moves
        else {
            // the others make room only once the cursor rests between them a moment (passing over an app on the way to
            // its middle doesn't shove it aside)
            List<App> target = layout.get(page);
            int s = slotAt(cx, cy, target.size() + 1);
            long now0 = Util.getMillis();
            if (s != pendingSlot || page != insertPage) {
                pendingSlot = s;
                pendingSince = now0;
            }
            if (insertAt < 0 || page != insertPage || now0 - pendingSince >= REORDER_MS) {
                insertAt = s;
                insertPage = page;
            }
            target.add(Math.min(target.size(), insertAt), held);
            overflow(layout);   // a full page: its last app shows on the next one (as it will when dropped)
        }
        frozen = held != null ? layout : null;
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
                if (mergeReady && a == over) {   // ready to go in a folder together: a folder-shaped glow round it
                    float g = 3 * unit();
                    c.round(x0 - g, y0 - g, x0 + icon + g, y0 + icon + g, 4, (ink & 0xFFFFFF) | 0x55000000, 1);
                }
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
            Canvas o = c.overlay(0.8F);   // over the names of the ones it passes
            drawApp(o, held, x0, y0, col, ink, true);
            o.flush();
            shown.put(held.id, new float[]{x0 - (page - pageShown) * W, y0});   // so it glides from where it was dropped
        }
        if ((openFolder != null || closingFolder != null) && !ControlCentre.isOpen()) {   // an open folder, in front of everything on the home screen
            Canvas o = c.overlay(0.8F);
            drawFolder(o, W, H, ink);
            o.flush();
        }
    }

    /**
     * An open folder, as on an iPhone: it zooms out of its icon over the blurred home screen, a nearly solid panel with its
     * apps 3 by 3 (swipe for more), its name above (tap to rename). Hold an app to jiggle; drag it out of the panel to
     * put it back on the home screen. Tap outside to close (it zooms back into its icon).
     */
    private static void drawFolder(Canvas c, int W, int H, int ink) {
        if (renaming && PhoneUI.field != folderName) keepName();
        String id = openFolder != null ? openFolder : closingFolder;
        Folder f = id == null ? null : folders.get(id);
        if (f == null) {
            openFolder = closingFolder = null;
            return;
        }
        long now = Util.getMillis();
        boolean closing = openFolder == null;
        float t = closing ? 1 - (now - closingAt) / CLOSE_MS : (now - openedAt) / OPEN_MS;
        if (closing && t <= 0) {
            closingFolder = null;
            return;
        }
        t = Math.max(0, Math.min(1, t));
        float e = 1 - (1 - t) * (1 - t) * (1 - t);
        boolean live = !closing && t >= 1;
        float icon = PhoneUI.icon();
        boolean wide = W > H;
        int cols = wide ? 4 : 3, rows = wide ? 2 : 3, per = cols * rows;
        int pageCount = Math.max(1, (f.apps.size() + per - 1) / per);
        folderPage = Math.max(0, Math.min(folderPage, pageCount - 1));
        float cw = icon + 12, rowH = icon + 14, pad = 6;
        float pw = cols * cw + pad * 2, ph = rows * rowH + pad * 2 - 3;
        float px = Math.round((W - pw) / 2F), py = Math.round(Math.max(30, (H - ph) / 2F + 4));

        // behind: the home screen, out of focus and a little darker
        if (!HomeBlur.ready(W, H)) blurHome(c, W, H, ink);
        HomeBlur.draw(c, W, H, e);
        PhoneUI.statusBar(c, ink);
        if (live) c.hit(0, 0, W, H, p -> closeFolder());   // tap outside: close

        // the name, above the panel (fading in)
        int nameInk = Math.round(0xFF * e) << 24 | 0xFFFFFF;
        if (live && PhoneUI.field == folderName)
            folderName.drawLine(c, px + 2, py - 17, (int) pw - 4, true, "Folder name", 0xFFFFFFFF, 0xFFB8B8C0, 0xFF8A8A92);
        else if (e > 0.05F) {
            var n = PhoneUI.bold(PhoneUI.fit(c, f.name, pw - 8));
            float nw = c.width(n) / 2F + 4;
            c.round(W / 2F - nw, py - 17, W / 2F + nw, py - 4, 3, Math.round(0xF0 * e) << 24 | 0x4A4A50, 2);
            c.text(n, W / 2F - c.width(n) / 2F, py - 14, nameInk, 1);
            if (live) c.hit(px, py - 19, px + pw, py - 3, p -> {
                PhoneUI.keepFocus();
                folderName.set(f.name);
                renaming = true;
                folderName.anchor = 0;
                folderName.cursor = folderName.text.length();
                PhoneUI.focus(folderName);
            });
        }

        // the panel: zooms from the folder's icon on the home screen to its full size (and back when closing)
        float[] from = shown.get(id);
        float fx = from != null ? from[0] : W / 2F - icon / 2F, fy = from != null ? from[1] : H / 2F - icon / 2F;
        Canvas k;
        float ox, oy;
        if (live) {
            k = c;
            ox = px;
            oy = py;
        } else {
            float sc = icon / pw + (1 - icon / pw) * e;
            k = c.scaled(fx + (px - fx) * e, fy + (py - fy) * e, sc);
            ox = oy = 0;
        }
        k.round(ox, oy, ox + pw, oy + ph, 6, 0xF04A4A50, 2);   // nearly solid
        if (live) {
            k.gesture(ox, oy, ox + pw, oy + ph, new Canvas.Gesture() {   // between apps: swipe for the next page
                float sx;

                @Override
                public void press(float[] p) {
                    sx = p[0];
                    folderSwiping = true;
                    folderDrag = 0;
                }

                @Override
                public void move(float[] p) {
                    if (p != null) folderDrag = p[0] - sx;
                }

                @Override
                public void release(float[] p) {
                    folderSwiping = false;
                    folderDrag = 0;
                    if (p != null) flip(p[0] - sx, pageCount);
                }
            });
        }
        float u = unit();
        int first = folderPage * per;
        fPx = px;
        fPy = py;
        fPad = pad;
        fCw = cw;
        fRowH = rowH;
        fCols = cols;
        fRows = rows;
        fFirst = first;
        // an app picked up and held over the panel: the others make room where it would go
        List<App> order = new ArrayList<>(f.apps);
        if (innerDrag != null && live) {
            order.remove(innerDrag);
            order.add(Math.min(order.size(), folderSlot(innerX, innerY)), null);
        }
        // the pages slide along with your finger, then settle on one
        float goal = folderPage - (folderSwiping && live ? folderDrag / pw : 0);
        goal = Math.max(-0.25F, Math.min(pageCount - 0.75F, goal));
        if (!live) folderShown = folderPage;
        folderShown += (goal - folderShown) * (folderSwiping ? 1 : 0.3F);
        if (Math.abs(goal - folderShown) < 0.002F) folderShown = goal;
        for (int i = 0; i < order.size(); i++) {
            App a = order.get(i);
            if (a == null) continue;   // the gap for the one being moved
            int pg = i / per, slot = i % per;
            float off = (pg - folderShown) * pw;
            if (off <= -pw || off >= pw) continue;
            float x0 = Math.round(ox + pad + (slot % cols) * cw + (cw - icon) / 2F + off), y0 = Math.round(oy + pad + (slot / cols) * rowH);
            if (x0 < ox || x0 + icon > ox + pw) continue;   // past the panel's edge mid-swipe: not drawn
            if (a == innerDrag) continue;   // drawn under the cursor instead
            if (editing && ((now / 140 + i) % 2 == 0)) y0 -= 1;   // jiggle
            drawApp(k, a, x0, y0, cw, 0xFFFFFFFF, false, 3);
            if (live && pg == folderPage) k.gesture(x0 - u, y0 - u, x0 + icon + u, y0 + icon + 11, folderGesture(a, x0, y0, px, py, pw, ph, pageCount));
        }
        if (!live) k.flush();
        // the page dots under the panel
        if (pageCount > 1 && e > 0.5F) {
            float d = 3, gap = 3, total = pageCount * d + (pageCount - 1) * gap, dx = Math.round((W - total) / 2F), dy = py + ph + 4;
            for (int i = 0; i < pageCount; i++) {
                c.fill(dx + i * (d + gap), dy, dx + i * (d + gap) + d, dy + d, i == folderPage ? 0xFFFFFFFF : 0x66FFFFFF, 3);
                final int pi = i;
                if (live) c.hit(dx + i * (d + gap) - 1, dy - 2, dx + i * (d + gap) + d + 1, dy + d + 2, p -> folderPage = pi);
            }
        }
        // an app being dragged inside the folder floats under the cursor
        if (innerDrag != null && live) {
            Canvas o = c.overlay(0.8F);
            drawApp(o, innerDrag, Math.round(innerX - innerGX), Math.round(innerY - innerGY), cw, 0xFFFFFFFF, true, 3);
            o.flush();
        }
    }

    /** The home screen as it is now, for the blurred picture of it behind the folder. */
    private static void blurHome(Canvas c, int W, int H, int ink) {
        List<HomeBlur.Item> items = new ArrayList<>();
        List<List<App>> pgs = pages();
        float icon = PhoneUI.icon(), col = colW(), k = labelScale(c, col);
        if (page < pgs.size()) for (int i = 0; i < pgs.get(page).size(); i++) {
            App a = pgs.get(page).get(i);
            float x = slotX(i), y = slotY(i);
            Folder in = folders.get(a.id);
            if (in == null) items.add(new HomeBlur.Item(icon(a.id), x, y, icon, icon, 0));
            else {
                items.add(new HomeBlur.Item(Tex.FOLDER, x, y, icon, icon, 0));
                float pad = icon * 0.12F, gap = icon * 0.06F, m = (icon - 2 * pad - 2 * gap) / 3;
                for (int n = 0; n < Math.min(9, in.apps.size()); n++)
                    items.add(new HomeBlur.Item(icon(in.apps.get(n).id), x + pad + (n % 3) * (m + gap), y + pad + (n / 3) * (m + gap), m, m, 0));
            }
            float lw = c.width(PhoneUI.fit(c, a.name, (col - 2) / k)) * k;
            items.add(new HomeBlur.Item(null, x + icon / 2F - lw / 2F, y + icon + 2, lw, 7 * k, ink));
        }
        HomeBlur.make(W, H, items);
    }

    /** A swipe across the open folder's panel: the next or previous page. */
    private static void flip(float dx, int pageCount) {
        if (dx < -12) folderPage = Math.min(pageCount - 1, folderPage + 1);
        else if (dx > 12) folderPage = Math.max(0, folderPage - 1);
    }

    /** An app in the open folder: tap to open; hold to jiggle; drag to the panel's side for another page, out of it to put it on the home screen. */
    private static Canvas.Gesture folderGesture(App a, float ax, float ay, float px, float py, float pw, float ph, int pageCount) {
        return new Canvas.Gesture() {
            long at;
            float sx, sy;
            boolean moved;

            @Override
            public void press(float[] p) {
                at = Util.getMillis();
                sx = p[0];
                sy = p[1];
                moved = false;
                if (editing) lift(p);
            }

            private void lift(float[] p) {
                innerDrag = a;
                innerGX = p[0] - ax;
                innerGY = p[1] - ay;
                innerX = p[0];
                innerY = p[1];
                folderEdgeSince = 0;
                folderTurned = false;
            }

            @Override
            public void move(float[] p) {
                if (Math.abs(p[0] - sx) > 3 || Math.abs(p[1] - sy) > 3) moved = true;
                if (!editing && moved && innerDrag == null) {   // a swipe that started on an app: the pages follow it
                    folderSwiping = true;
                    folderDrag = p[0] - sx;
                }
                if (!editing && !moved && Util.getMillis() - at >= HOLD_MS) {   // held still: jiggle, and it's picked up
                    editing = true;
                    lift(p);
                }
                if (a == innerDrag) {
                    innerX = p[0];
                    innerY = p[1];
                    // held at the panel's side: the next or previous page, when there is one
                    int side = p[0] < px + 6 ? -1 : p[0] > px + pw - 6 ? 1 : 0;
                    boolean more = side < 0 ? folderPage > 0 : side > 0 && folderPage < pageCount - 1;
                    if (side == 0) {
                        folderEdgeSince = 0;
                        folderTurned = false;
                    } else if (!more) folderEdgeSince = 0;
                    else if (folderEdgeSince == 0) folderEdgeSince = Util.getMillis();
                    else if (Util.getMillis() - folderEdgeSince > 450) {
                        folderEdgeSince = Util.getMillis();
                        folderPage += side;
                        folderTurned = true;
                    }
                    boolean out = p[1] < py - 4 || p[1] > py + ph + 4 || !more && !folderTurned && (p[0] < px - 4 || p[0] > px + pw + 4);
                    if (out) {   // dragged out of the panel: the folder closes and it's on the home screen, still held
                        float gx = innerGX, gy = innerGY;
                        innerDrag = null;
                        takeOut(a);
                        if (PhoneUI.field == folderName) PhoneUI.unfocus();
                        openFolder = closingFolder = null;
                        dragging = a.id;
                        grabX = gx;
                        grabY = gy;
                    }
                }
                if (a.id.equals(dragging)) {
                    dragX = p[0];
                    dragY = p[1];
                }
            }

            @Override
            public void release(float[] p) {
                folderSwiping = false;
                folderDrag = 0;
                if (a.id.equals(dragging)) {   // let go on the home screen
                    drop(a);
                    dragging = null;
                    edgeSince = 0;
                    return;
                }
                if (a == innerDrag) {   // let go inside the panel: moved to where it was let go
                    innerDrag = null;
                    if (p != null) reorder(a, folderSlot(p[0], p[1]));
                    return;
                }
                if (p == null) return;
                if (!editing && moved && Math.abs(p[0] - sx) > 12) {   // a swipe that started on an app
                    flip(p[0] - sx, pageCount);
                    return;
                }
                float icon = PhoneUI.icon();
                boolean inside = p[0] >= ax - 1 && p[0] < ax + icon + 1 && p[1] >= ay - 1 && p[1] < ay + icon + 11;
                if (!editing && !moved && inside && Util.getMillis() - at < HOLD_MS) {
                    PhoneUI.clickSound();
                    openFolder = closingFolder = null;   // the app opens over it
                    PhoneUI.growFrom(ax, ay, icon);
                    a.open.run();
                }
            }
        };
    }

    /** The place in the open folder's list under (x, y) (on the page showing). */
    private static int folderSlot(float x, float y) {
        int col = (int) Math.max(0, Math.min(fCols - 1, Math.floor((x - fPx - fPad) / fCw)));
        int row = (int) Math.max(0, Math.min(fRows - 1, Math.floor((y - fPy - fPad) / fRowH)));
        return fFirst + row * fCols + col;
    }

    /** Move an app within the open folder. */
    private static void reorder(App a, int to) {
        Folder f = folders.get(openFolder);
        if (f == null) return;
        List<App> list = new ArrayList<>(f.apps);
        int from = list.indexOf(a);
        list.remove(a);
        to = Math.max(0, Math.min(list.size(), to));
        list.add(to, a);
        if (to == from) return;
        List<List<App>> pgs = pages();
        for (List<App> pg : pgs)
            for (int i = 0; i < pg.size(); i++)
                if (pg.get(i).id.equals(openFolder)) pg.set(i, folderApp(f.key, f.name, list));
        savePages(pgs);
    }

    /** Close the open folder, zooming back into its icon. */
    private static void closeFolder() {
        if (openFolder == null) return;
        keepName();
        closingFolder = openFolder;
        closingAt = Util.getMillis();
        openFolder = null;
        innerDrag = null;
        if (PhoneUI.field == folderName) PhoneUI.unfocus();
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
        if (mergeHover != null && Util.getMillis() - mergeSince >= MERGE_MS && !isFolder(a)) {   // held over an app: a folder
            String target = mergeHover;
            mergeHover = null;
            frozen = null;
            insertAt = -1;
            List<List<App>> pgs = pages();
            for (List<App> pg : pgs) pg.remove(a);
            for (List<App> pg : pgs)
                for (int i = 0; i < pg.size(); i++) {
                    App t = pg.get(i);
                    if (!t.id.equals(target)) continue;
                    Folder f = folders.get(t.id);
                    if (f != null) {   // into a folder
                        List<App> in = new ArrayList<>(f.apps);
                        in.add(a);
                        pg.set(i, folderApp(f.key, f.name, in));
                    } else {   // a new folder of the two, where the one dropped on was
                        String key = Long.toString(Util.getMillis() % 2176782336L, 36);
                        pg.set(i, folderApp(key, a.game() && t.game() ? "Games" : "Folder", new ArrayList<>(List.of(t, a))));
                    }
                }
            pgs.removeIf(List::isEmpty);
            overflow(pgs);
            savePages(pgs);
            page = Math.min(page, Math.max(0, pages().size() - 1));
            return;
        }
        frozen = null;
        mergeHover = null;
        List<List<App>> pgs = pages();
        for (List<App> pg : pgs) pg.remove(a);
        while (pgs.size() <= page) pgs.add(new ArrayList<>());
        List<App> target = pgs.get(page);
        int at = insertAt >= 0 && insertPage == page ? insertAt : slotAt(dragX - grabX + icon / 2F, dragY - grabY + icon / 2F, target.size() + 1);
        insertAt = -1;
        target.add(Math.min(target.size(), at), a);   // where it was shown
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
            case "settings" -> Tex.SETTINGS_APP;
            default -> Addons.icon(id);
        };
    }

    private static void drawApp(Canvas c, App a, float x0, float y0, float col, int ink, boolean lifted) {
        drawApp(c, a, x0, y0, col, ink, lifted, 2);
    }

    private static void drawApp(Canvas c, App a, float x0, float y0, float col, int ink, boolean lifted, int base) {
        float icon = PhoneUI.icon();
        int layer = lifted ? base + 6 : base;
        float u = unit();
        boolean hot = !lifted && dragging == null && (base > 2 || openFolder == null && closingFolder == null) && PhoneUI.hover(x0 - u, y0 - u, x0 + icon + u, y0 + icon + 11);
        c.nudge = Math.floorMod(APPS.indexOf(a), 5) * 0.002F;   // icons sliding past each other don't flicker
        c.exact(true);   // icons keep their own 16px grid at every text size
        Folder folder = folders.get(a.id);
        if (folder != null) {   // a folder: a see-through square with its first nine apps, small
            c.image(Tex.FOLDER, x0, y0, icon, icon, layer);   // your folder texture behind its apps
            float pad = icon * 0.12F, gap = icon * 0.06F, m = (icon - 2 * pad - 2 * gap) / 3;
            for (int i = 0; i < Math.min(9, folder.apps.size()); i++)
                c.image(icon(folder.apps.get(i).id), x0 + pad + (i % 3) * (m + gap), y0 + pad + (i / 3) * (m + gap), m, m, layer + 1);
        } else c.image(icon(a.id), x0, y0, icon, icon, layer);
        if (hot || lifted) c.tinted(Tex.APP_OUTLINE, x0, y0, icon, icon, ink, layer + 1);
        boolean badge = !editing && badged(a);
        if (badge) c.image(Tex.NOTIFICATION, x0 + icon - 5 * u, y0 - 3 * u, 8 * u, 8 * u, layer + 4);
        c.exact(false);
        c.nudge = 0;
        if (!lifted) {   // normal size when every name fits its column (smaller text sizes), otherwise half size
            float k = labelScale(c, col);
            String label = PhoneUI.fit(c, a.name, (col - 2) / k);
            c.text(Component.literal(label).getVisualOrderText(), x0 + icon / 2F - c.width(label) * k / 2F, y0 + icon + 2, ink, k);
        }
    }

    /** Something new in it (a folder: in any of its apps). */
    private static boolean badged(App a) {
        Folder f = folders.get(a.id);
        if (f != null) {
            for (App in : f.apps) if (badged(in)) return true;
            return false;
        }
        return a.id.equals("chat") && EssentialBridge.unreadTotal > 0 || a.id.equals("calls") && VoiceBridge.incoming != null
                || a.id.equals("contacts") && EssentialBridge.incomingRequests > 0;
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
                if (a.id.equals(dragging) && isFolder(a) && !moved && Util.getMillis() - at < HOLD_MS) {   // editing: a tap on a folder opens it
                    dragging = null;
                    frozen = null;
                    insertAt = -1;
                    mergeHover = null;
                    edgeSince = 0;
                    PhoneUI.clickSound();
                    a.open.run();
                    return;
                }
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
                    if (!isFolder(a)) PhoneUI.growFrom(x0, y0, icon);   // the app grows out of this icon (a folder opens over the home screen)
                    a.open.run();
                }
            }
        };
    }
}
