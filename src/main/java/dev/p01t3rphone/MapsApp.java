package dev.p01t3rphone;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Maps: the world seen from above, as far as you've explored it (see MapData), with you in the middle and your
 * waypoints (from Xaero's Minimap / World Map and wWaypoints when you have them). Drag to look around, scroll or
 * the -/+ buttons to zoom, the target button to come back to you. Right click (or +) adds a waypoint; tap one to
 * see how far it is, or to delete it.
 */
final class MapsApp {
    private static final float[] ZOOMS = {0.25F, 0.5F, 1, 2, 4};   // phone pixels per block
    private static int zoom = 2;
    private static double cx, cz;           // the block in the middle
    private static boolean follow = true;
    private static MapWaypoints.Pin selected;
    private static long deleteArmed;
    // adding a waypoint
    private static boolean adding;
    private static int addX, addY, addZ, addColor = 12;
    private static final TextField name = new TextField(false, 24);

    private MapsApp() {
    }

    static void reset() {
        follow = true;
        selected = null;
        adding = false;
    }

    static void scroll(double amount) {
        if (adding) return;
        zoom = Math.max(0, Math.min(ZOOMS.length - 1, zoom + (amount > 0 ? 1 : -1)));
    }

    static boolean back() {
        if (adding) {
            adding = false;
            return true;
        }
        if (selected != null) {
            selected = null;
            return true;
        }
        return false;
    }

    private static void startAdd(int x, int z) {
        Minecraft mc = Minecraft.getInstance();
        addX = x;
        addZ = z;
        addY = mc.player != null ? mc.player.blockPosition().getY() : 64;
        if (mc.level != null && mc.level.hasChunk(x >> 4, z >> 4)) addY = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        name.set("");
        adding = true;
        selected = null;
        PhoneUI.focus(name);
    }

    static void draw(Canvas c) {
        Minecraft mc = Minecraft.getInstance();
        int W = PhoneUI.W, H = PhoneUI.H;
        float top = 31, bottom = H;
        c.fill(0, 0, W, top, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold("Maps"), 6, 17, Theme.txt, 1);
        String src = MapWaypoints.sources();
        if (!src.isEmpty()) c.text(PhoneUI.fit(c, src, W - 46), W - 6 - Math.min(c.width(src), W - 46), 18, Theme.mut);
        c.fill(0, top, W, bottom, 0xFF16161A, 0);   // never-seen ground
        if (mc.player == null) return;
        double px = mc.player.getX(), pz = mc.player.getZ();
        if (follow) {
            cx = px;
            cz = pz;
        }
        float z = ZOOMS[zoom];
        float midX = W / 2F, midY = (top + bottom) / 2F;
        // the tiles in view
        double bx0 = cx - midX / z, bx1 = cx + midX / z, bz0 = cz - (midY - top) / z, bz1 = cz + (bottom - midY) / z;
        VoxyMap.want(MapData.place(), bx0, bz0, bx1, bz1, cx, cz);   // with Voxy: fill in what you haven't seen from here
        int[] uploads = {3};
        c.clip(top, bottom);
        c.exact(true);
        for (int tz = Math.floorDiv((int) Math.floor(bz0), MapData.TILE); tz <= Math.floorDiv((int) Math.floor(bz1), MapData.TILE); tz++)
            for (int tx = Math.floorDiv((int) Math.floor(bx0), MapData.TILE); tx <= Math.floorDiv((int) Math.floor(bx1), MapData.TILE); tx++) {
                MapData.Tile t = MapData.tile(tx, tz, false);
                if (t == null) continue;
                Identifier id = MapData.texture(t, uploads);
                if (id == null) continue;
                float x0 = (float) (midX + (tx * MapData.TILE - cx) * z), y0 = (float) (midY + (tz * MapData.TILE - cz) * z);
                float size = MapData.TILE * z, x1 = x0 + size, y1 = y0 + size;
                float ix0 = Math.max(0, x0), ix1 = Math.min(W, x1);   // cut to the screen sideways (the clip does up and down)
                if (ix1 <= ix0) continue;
                c.image(id, ix0, y0, ix1, y1, (ix0 - x0) / size, 0, (ix1 - x0) / size, 1, 1);
            }
        c.exact(false);
        // drag to look around
        c.gesture(0, top, W, bottom, new Canvas.Gesture() {
            float lx, ly;

            @Override
            public void press(float[] p) {
                lx = p[0];
                ly = p[1];
                selected = null;
            }

            @Override
            public void move(float[] p) {
                if (p[0] == lx && p[1] == ly) return;
                follow = false;
                cx -= (p[0] - lx) / ZOOMS[zoom];
                cz -= (p[1] - ly) / ZOOMS[zoom];
                lx = p[0];
                ly = p[1];
            }
        });
        c.rightClick(0, top, W, bottom, () -> {   // right click: a waypoint there
            if (Float.isNaN(PhoneUI.mx)) return;
            startAdd((int) Math.floor(cx + (PhoneUI.mx - midX) / ZOOMS[zoom]), (int) Math.floor(cz + (PhoneUI.my - midY) / ZOOMS[zoom]));
        });
        // waypoints (off the screen: at its edge, pointing the way)
        List<MapWaypoints.Pin> pins = MapWaypoints.list();
        for (MapWaypoints.Pin p : pins) {
            float sx = (float) (midX + (p.x() + 0.5 - cx) * z), sy = (float) (midY + (p.z() + 0.5 - cz) * z);
            boolean off = sx < 4 || sx > W - 4 || sy < top + 4 || sy > bottom - 4;
            sx = Math.max(4, Math.min(W - 4, sx));
            sy = Math.max(top + 4, Math.min(bottom - 4, sy));
            int col = 0xFF000000 | p.color();
            boolean sel = selected != null && same(selected, p);
            float r = off ? 2 : sel ? 4 : 3;
            c.fill(sx - r - 1, sy - r - 1, sx + r + 1, sy + r + 1, sel ? 0xFFFFFFFF : 0xFF101010, 3);
            c.fill(sx - r, sy - r, sx + r, sy + r, col, 4);
            if (!off && z >= 1 && !p.name().isEmpty() && (sel || zoom >= 3)) {
                String n = PhoneUI.fit(c, p.name(), 60);
                c.text(n, Math.round(sx - c.width(n) / 2F), Math.round(sy - r - 11), 0xFFFFFFFF);
            }
            c.hit(sx - 5, sy - 5, sx + 5, sy + 5, h -> {
                selected = p;
                deleteArmed = 0;
            });
        }
        for (Addons.AddonApp a : Addons.LIST) {   // what add-ons have on the map
            if (!HomeScreen.installed(a.id)) continue;
            int n0 = 0;
            for (Addons.Pin p : a.pins()) {
                float sx = (float) (midX + (p.x() - cx) * z), sy = (float) (midY + (p.z() - cz) * z);
                if (sx < 4 || sx > W - 4 || sy < top + 4 || sy > bottom - 4) continue;
                c.nudge = n0++ % 5 * 0.002F;   // overlapping ones don't flicker
                c.image(p.icon(), sx - 4, sy - 4, 8, 8, 3);
                c.nudge = 0;
                if (zoom >= 3) {
                    String n = PhoneUI.fit(c, p.name(), 60);
                    c.text(n, Math.round(sx - c.width(n) / 2F), Math.round(sy - 14), 0xFFFFFFFF);
                }
            }
        }
        // you: an arrow pointing the way you face
        float yx = (float) (midX + (px - cx) * z), yy = (float) (midY + (pz - cz) * z);
        if (yx > -4 && yx < W + 4 && yy > top - 4 && yy < bottom + 4) arrow(c, yx, yy, mc.player.getYRot());
        c.noClip();
        // buttons: zoom, back to you, add here
        float by = top + 4;
        button(c, W - 16, by, "+", () -> zoom = Math.min(ZOOMS.length - 1, zoom + 1));
        button(c, W - 16, by + 15, "-", () -> zoom = Math.max(0, zoom - 1));
        if (!follow) button(c, W - 16, by + 34, "o", () -> follow = true);
        button(c, 4, by, "Pin", () -> startAdd((int) Math.floor(px), (int) Math.floor(pz)));
        // where you are
        String pos = (int) Math.floor(px) + "  " + mc.player.blockPosition().getY() + "  " + (int) Math.floor(pz);
        float pw = c.width(pos) + 8;
        if (selected == null && !adding) {
            c.round(4, bottom - 14, 4 + pw, bottom - 3, 2, 0xB0101014, 5);
            c.text(pos, 8, bottom - 12, 0xFFFFFFFF);
        }
        Canvas o = c.overlay(0.8F);   // over the map's own buttons and names
        if (selected != null) info(o, W, bottom, px, mc.player.getY(), pz);
        if (adding) addPanel(o, W, H, top);
        o.flush();
    }

    private static boolean same(MapWaypoints.Pin a, MapWaypoints.Pin b) {
        return a.x() == b.x() && a.y() == b.y() && a.z() == b.z() && a.name().equals(b.name()) && a.source() == b.source();
    }

    private static final Identifier PLAYER_ICON = Identifier.withDefaultNamespace("textures/map/decorations/player.png");

    /**
     * You on the map: the game's own map marker, turned to where you face. It's drawn as a turned picture (as on a
     * real map), not redrawn pixel by pixel, so it keeps its shape at every angle.
     */
    private static void arrow(Canvas c, float x, float y, float yaw) {
        Canvas r = c.rotated(Math.round(x), Math.round(y), yaw + 180);
        r.exact(true);
        r.image(PLAYER_ICON, -4, -4, 8, 8, 6);
        r.flush();
    }

    private static void button(Canvas c, float x, float y, String label, Runnable action) {
        float w = Math.max(12, c.width(label) + 6);
        boolean hot = PhoneUI.hover(x, y, x + w, y + 12);
        c.round(x, y, x + w, y + 12, 2, hot ? 0xE0303036 : 0xC0101014, 5);
        c.text(label, Math.round(x + (w - c.width(label)) / 2F), Math.round(y + 2), 0xFFFFFFFF);
        c.hit(x, y, x + w, y + 12, p -> action.run());
    }

    /** The tapped waypoint: name, where, how far, and delete (tap twice). */
    private static void info(Canvas c, int W, float bottom, double px, double py, double pz) {
        MapWaypoints.Pin p = selected;
        float h = 34, y0 = bottom - h - 2;
        c.round(3, y0, W - 3, bottom - 2, 2, 0xE0101014, 6);
        c.fill(7, y0 + 4, 11, y0 + 8, 0xFF000000 | p.color(), 7);
        c.text(PhoneUI.bold(PhoneUI.fit(c, p.name().isEmpty() ? "Waypoint" : p.name(), W - 60)), 14, y0 + 3, 0xFFFFFFFF, 1);
        int dist = (int) Math.round(Math.sqrt(Math.pow(p.x() + 0.5 - px, 2) + Math.pow(p.y() - py, 2) + Math.pow(p.z() + 0.5 - pz, 2)));
        String from = switch (p.source()) {
            case XAERO -> "Xaero's";
            case WWAYPOINTS -> "wWaypoints";
            default -> "Phone";
        };
        c.text(PhoneUI.fit(c, p.x() + " " + p.y() + " " + p.z() + " · " + dist + "m · " + from, W - 14), 7, y0 + 13, 0xFFB4B4BA);
        boolean armed = Util.getMillis() - deleteArmed < 3000;
        String del = armed ? "Tap again" : "Delete";
        float dw = c.width(del) + 8, dx = W - 7 - dw;
        boolean dh = PhoneUI.hover(dx, y0 + 22, dx + dw, y0 + 32);
        c.round(dx, y0 + 22, dx + dw, y0 + 32, 2, armed ? 0xFFB02E26 : dh ? 0xFF4A4A50 : 0xFF333336, 7);
        c.text(del, dx + 4, y0 + 23, 0xFFFFFFFF);
        c.hit(dx, y0 + 22, dx + dw, y0 + 32, q -> {
            if (Util.getMillis() - deleteArmed > 3000) {
                deleteArmed = Util.getMillis();
                return;
            }
            MapWaypoints.remove(p);
            selected = null;
            PhoneUI.toast("Waypoint deleted");
        });
        String close = "Close";
        float cw = c.width(close) + 8, cxx = dx - 4 - cw;
        boolean ch = PhoneUI.hover(cxx, y0 + 22, cxx + cw, y0 + 32);
        c.round(cxx, y0 + 22, cxx + cw, y0 + 32, 2, ch ? 0xFF4A4A50 : 0xFF333336, 7);
        c.text(close, cxx + 4, y0 + 23, 0xFFFFFFFF);
        c.hit(cxx, y0 + 22, cxx + cw, y0 + 32, q -> selected = null);
        c.hit(3, y0, W - 3, bottom - 2, q -> {
        });   // the panel itself isn't the map
    }

    /** Adding a waypoint: a name, a colour (Xaero's 16), Save. */
    private static void addPanel(Canvas c, int W, int H, float top) {
        float y0 = top + 18, h = 64;
        c.fill(0, top, W, H, 0x80000000, 6);
        c.hit(0, top, W, H, p -> {
        });
        c.round(4, y0, W - 4, y0 + h, 2, 0xF0202024, 7);
        c.text(PhoneUI.bold("New waypoint"), 9, y0 + 4, 0xFFFFFFFF, 1);
        c.text(addX + " " + addY + " " + addZ, W - 9 - c.width(addX + " " + addY + " " + addZ), y0 + 4, 0xFFB4B4BA);
        // name
        float fy = y0 + 15;
        boolean typing = PhoneUI.field == name;
        c.round(8, fy, W - 8, fy + 12, 2, 0xFF2E2E34, 8);
        c.outline(8, fy, W - 8, fy + 12, typing ? Theme.accent : 0xFF4A4A50, 9);
        name.drawLine(c, 12, fy + 2, (int) (W - 24), typing, "Name", 0xFFFFFFFF, 0xFF8C8C94, Theme.accent);
        c.tap(8, fy, W - 8, fy + 12, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(name);
            name.clickLine(p[0] - 12);
        });
        // colours
        float cs = Math.min(9, (W - 16) / 16F - 1), cy = fy + 16;
        for (int i = 0; i < 16; i++) {
            float x = 8 + i * (cs + 1);
            if (i == addColor) c.fill(x - 1, cy - 1, x + cs + 1, cy + cs + 1, 0xFFFFFFFF, 8);
            c.fill(x, cy, x + cs, cy + cs, 0xFF000000 | MapWaypoints.COLORS[i], 9);
            int idx = i;
            c.hit(x - 1, cy - 1, x + cs + 1, cy + cs + 1, p -> addColor = idx);
        }
        // cancel / save
        float by = y0 + h - 15;
        String save = "Save", cancel = "Cancel";
        float sw = c.width(save) + 10, cw = c.width(cancel) + 10;
        float sx = W - 8 - sw, cxx = sx - 4 - cw;
        boolean sh = PhoneUI.hover(sx, by, sx + sw, by + 11), ch = PhoneUI.hover(cxx, by, cxx + cw, by + 11);
        c.round(sx, by, sx + sw, by + 11, 2, sh ? Theme.dark(Theme.accent) : Theme.accent, 8);
        c.text(save, sx + 5, by + 2, 0xFFFFFFFF);
        c.round(cxx, by, cxx + cw, by + 11, 2, ch ? 0xFF4A4A50 : 0xFF333336, 8);
        c.text(cancel, cxx + 5, by + 2, 0xFFFFFFFF);
        c.hit(sx, by, sx + sw, by + 11, p -> {
            String n = name.get().trim();
            MapWaypoints.add(n.isEmpty() ? "Waypoint" : n, addX, addY, addZ, addColor);
            adding = false;
            PhoneUI.setFocus(false);
            PhoneUI.toast("Waypoint added");
        });
        c.hit(cxx, by, cxx + cw, by + 11, p -> {
            adding = false;
            PhoneUI.setFocus(false);
        });
    }
}
