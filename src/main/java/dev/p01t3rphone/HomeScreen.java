package dev.p01t3rphone;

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
    private record App(String id, String name, Runnable open) {
    }

    private static final List<App> APPS = List.of(
            new App("chat", "Chat", () -> PhoneUI.open(PhoneUI.Page.LIST)),
            new App("photos", "Photos", () -> PhoneUI.open(PhoneUI.Page.PHOTOS)),
            new App("settings", "Settings", () -> PhoneUI.open(PhoneUI.Page.SETTINGS)),
            new App("calc", "Calculator", () -> PhoneUI.open(PhoneUI.Page.CALC)),
            new App("notes", "Notes", () -> PhoneUI.open(PhoneUI.Page.NOTES)),
            new App("calls", "Phone", () -> PhoneUI.open(PhoneUI.Page.CALLS)),
            new App("contacts", "Contacts", () -> PhoneUI.open(PhoneUI.Page.CONTACTS)),
            new App("camera", "Camera", () -> PhoneUI.open(PhoneUI.Page.CAMERA)),
            new App("paint", "Paint", () -> PhoneUI.open(PhoneUI.Page.PAINT)),
            new App("snake", "Snake", () -> PhoneUI.open(PhoneUI.Page.SNAKE)));
    private static final long HOLD_MS = 450;
    private static final int GRID_TOP = 18;   // just under the status bar (the clock and date are on the lock screen)

    static boolean editing;
    private static String dragging;               // app being moved
    private static float dragX, dragY, grabX, grabY;
    private static final Map<String, float[]> shown = new HashMap<>();   // animated icon positions

    private HomeScreen() {
    }

    static void reset() {
        editing = false;
        dragging = null;
        shown.clear();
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
        for (String id : PhoneConfig.appOrder.split(",")) {
            for (App a : APPS) if (a.id.equals(id.trim()) && !out.contains(a)) out.add(a);
        }
        for (App a : APPS) if (!out.contains(a)) out.add(a);   // new apps go at the end
        return out;
    }

    private static void saveOrder(List<App> apps) {
        StringBuilder b = new StringBuilder();
        for (App a : apps) b.append(b.length() == 0 ? "" : ",").append(a.id);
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
        return 4;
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
        c.hit(0, 0, W, H, p -> {
            if (editing) editing = false;
        });
        PhoneUI.statusBar(c, ink);   // edit mode ends with the home button or a tap on empty space

        // where each app sits right now: with one being dragged, the rest close up around the slot it's over
        List<App> apps = order();
        List<App> layout = new ArrayList<>(apps);
        App held = null;
        if (dragging != null) {
            for (App a : apps) if (a.id.equals(dragging)) held = a;
            if (held != null) {
                layout.remove(held);
                layout.add(slotAt(dragX - grabX + icon / 2F, dragY - grabY + icon / 2F, apps.size()), held);
            }
        }
        long now = Util.getMillis();
        float col = colW();
        for (int i = 0; i < layout.size(); i++) {
            App a = layout.get(i);
            float tx = slotX(i), ty = slotY(i);
            float[] pos = shown.computeIfAbsent(a.id, k -> new float[]{tx, ty});
            pos[0] += (tx - pos[0]) * 0.35F;   // slide into place
            pos[1] += (ty - pos[1]) * 0.35F;
            if (Math.abs(tx - pos[0]) < 0.3F) pos[0] = tx;
            if (Math.abs(ty - pos[1]) < 0.3F) pos[1] = ty;
            if (a == held) continue;
            float x0 = Math.round(pos[0]), y0 = Math.round(pos[1]);
            if (editing && ((now / 140 + i) % 2 == 0)) y0 -= 1;   // jiggle
            drawApp(c, a, x0, y0, col, ink, false);
            final int slot = i;
            float u = unit();
            c.gesture(x0 - u, y0 - u, x0 + icon + u, y0 + icon + 11, gesture(a, x0, y0));
        }
        if (held != null) {   // the dragged app floats on top, under the cursor
            float x0 = Math.round(dragX - grabX), y0 = Math.round(dragY - grabY);
            drawApp(c, held, x0, y0, col, ink, true);
            shown.put(held.id, new float[]{x0, y0});   // so it glides from where it was dropped
        }
    }

    private static void drawApp(Canvas c, App a, float x0, float y0, float col, int ink, boolean lifted) {
        float icon = PhoneUI.icon();
        int layer = lifted ? 8 : 2;
        float u = unit();
        boolean hot = !lifted && dragging == null && PhoneUI.hover(x0 - u, y0 - u, x0 + icon + u, y0 + icon + 11);
        c.exact(true);   // icons keep their own 16px grid at every text size
        c.image(switch (a.id) {
            case "chat" -> Tex.CHAT_APP;
            case "photos" -> Tex.PHOTOS_APP;
            case "calc" -> Tex.CALC_APP;
            case "notes" -> Tex.NOTES_APP;
            case "calls" -> Tex.PHONE_APP;
            case "contacts" -> Tex.CONTACTS_APP;
            case "camera" -> Tex.CAMERA_APP;
            case "paint" -> Tex.PAINT_APP;
            case "snake" -> Tex.SNAKE_APP;
            default -> Tex.SETTINGS_APP;
        }, x0, y0, icon, icon, layer);
        if (hot || lifted) c.tinted(Tex.APP_OUTLINE, x0, y0, icon, icon, ink, layer + 1);
        boolean badge = !editing && (a.id.equals("chat") && EssentialBridge.unreadTotal > 0 || a.id.equals("calls") && VoiceBridge.incoming != null);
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

            @Override
            public void move(float[] p) {
                if (Math.abs(p[0] - px) > 3 || Math.abs(p[1] - py) > 3) moved = true;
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
                    List<App> apps = order();
                    apps.remove(a);
                    float icon = PhoneUI.icon();
                    apps.add(slotAt(dragX - grabX + icon / 2F, dragY - grabY + icon / 2F, apps.size() + 1), a);
                    saveOrder(apps);
                    dragging = null;
                    return;
                }
                float icon = PhoneUI.icon();
                boolean inside = p != null && p[0] >= x0 - 1 && p[0] < x0 + icon + 1 && p[1] >= y0 - 1 && p[1] < y0 + icon + 11;
                if (!editing && inside && Util.getMillis() - at < HOLD_MS) {
                    PhoneUI.clickSound();
                    a.open.run();
                }
            }
        };
    }
}
