package dev.p01t3rphone;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Deque;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.util.Util;

/**
 * Paint: pixel art on a 16x16 or 32x32 grid with Minecraft's 16 dye colours. Pen, fill, eraser, undo, and New
 * (pick the size first). The drawing is kept between sessions; Save puts a big copy in Photos, or makes it the wallpaper.
 */
final class PaintApp {
    /** The 16 dye colours, in creative inventory order. */
    static final int[] COLORS = {
            0xFFF9FFFE, 0xFF9D9D97, 0xFF474F52, 0xFF1D1D21,   // white, light gray, gray, black
            0xFF835432, 0xFFB02E26, 0xFFF9801D, 0xFFFED83D,   // brown, red, orange, yellow
            0xFF80C71F, 0xFF5E7C16, 0xFF169C9C, 0xFF3AB3DA,   // lime, green, cyan, light blue
            0xFF3C44AA, 0xFF8932B8, 0xFFC74EBD, 0xFFF38BAA};  // blue, purple, magenta, pink

    private enum Tool { PEN, FILL, ERASE }

    private record Snapshot(int n, int[] px) {
    }

    private static int n = 16;
    private static int[] px = new int[16 * 16];   // ARGB, 0 = empty
    private static int color = 3;                 // black
    private static Tool tool = Tool.PEN;
    private static final Deque<Snapshot> undo = new ArrayDeque<>();
    private static boolean loaded, dirty, menu, picking, have, wheel;
    // a colour of your own (from the wheel) instead of a dye: its hue / saturation / brightness, 0..1
    private static boolean useCustom;
    private static float hue, sat = 1, val = 1;
    // recent colours (newest first, 20 at most), in a strip under the palette that scrolls sideways
    private static final List<Integer> recent = new ArrayList<>();
    private static boolean recentLoaded;
    private static float recentScroll, recentMax, stripX0, stripX1, stripY0, stripY1;
    // zoom: how many times bigger than fitting, and where the view is (in screen pixels into the zoomed picture)
    private static final int[] ZOOMS = {1, 2, 3, 4, 6, 8, 12, 16};
    private static int zoomAt, panPx, panPy;
    private static float roomX, roomY, roomSide;   // the canvas area last drawn (for zooming at the pointer)
    private static int changes, uploaded = -1, texSize;   // the canvas texture is redrawn when the picture changes   // have: there's a drawing (else New's size page shows)

    private PaintApp() {
    }

    // ------------------------------------------------------------------ the drawing

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_paint.png");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path f = file();
            if (!Files.exists(f)) {
                picking = true;   // first time: choose the size
                return;
            }
            BufferedImage img = ImageIO.read(f.toFile());
            if (img == null || img.getWidth() != img.getHeight() || (img.getWidth() != 16 && img.getWidth() != 32 && img.getWidth() != 64 && img.getWidth() != MapArt.SIZE)) return;
            n = img.getWidth();
            px = img.getRGB(0, 0, n, n, null, 0, n);
            have = true;
            changes++;
            for (int i = 0; i < px.length; i++) if ((px[i] >>> 24) < 128) px[i] = 0;
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't read the drawing: {}", e.toString());
        }
        if (!have) picking = true;
    }

    /** Writes the drawing (small, on a background thread) if it changed. */
    static void save() {
        if (!dirty) return;
        dirty = false;
        BufferedImage img = image(1);
        Path f = file();
        Util.ioPool().execute(() -> {
            try {
                ImageIO.write(img, "png", f.toFile());
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't save the drawing: {}", e.toString());
            }
        });
    }

    /** The drawing, each pixel {@code k} x {@code k}. */
    private static BufferedImage image(int k) {
        BufferedImage img = new BufferedImage(n * k, n * k, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < n; y++)
            for (int x = 0; x < n; x++) {
                int c = px[y * n + x];
                if (c == 0) continue;
                for (int dy = 0; dy < k; dy++) for (int dx = 0; dx < k; dx++) img.setRGB(x * k + dx, y * k + dy, c);
            }
        return img;
    }

    private static void remember() {
        undo.push(new Snapshot(n, px.clone()));
        while (undo.size() > 40) undo.removeLast();
    }

    private static void undo() {
        Snapshot s = undo.poll();
        if (s == null) return;
        n = s.n();
        px = s.px();
        dirty = true;
            changes++;
        save();
    }

    /** The colour being drawn with: a dye, or your own from the wheel. */
    static int ink() {
        if (mapArt()) return MapArt.COLORS[color];   // map art: only the 16 carpet colours
        return useCustom ? hsv(hue, sat, val) : COLORS[color];
    }

    /** A 128 x 128 map art picture: drawn in carpet colours, saved as a schematic too. */
    static boolean mapArt() {
        return n == MapArt.SIZE;
    }

    static int hsv(float h, float s, float v) {
        return 0xFF000000 | (java.awt.Color.HSBtoRGB(h, s, v) & 0xFFFFFF);
    }

    private static void set(int x, int y) {
        if (x < 0 || y < 0 || x >= n || y >= n) return;
        int c = tool == Tool.ERASE ? 0 : ink();
        if (px[y * n + x] != c) {
            if (c != 0) used(c);
            px[y * n + x] = c;
            dirty = true;
            changes++;
        }
    }

    /** A straight run of pixels, so fast strokes don't leave gaps. */
    private static void line(int x0, int y0, int x1, int y1) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
        while (true) {
            set(x0, y0);
            if (x0 == x1 && y0 == y1) return;
            int e2 = 2 * err;
            if (e2 >= dy) {
                err += dy;
                x0 += sx;
            }
            if (e2 <= dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    private static void fill(int x, int y) {
        if (x < 0 || y < 0 || x >= n || y >= n) return;
        int from = px[y * n + x], to = ink();
        if (from == to) return;
        used(to);
        Deque<Integer> todo = new ArrayDeque<>();
        todo.push(y * n + x);
        while (!todo.isEmpty()) {
            int i = todo.pop();
            if (px[i] != from) continue;
            px[i] = to;
            int cx = i % n, cy = i / n;
            if (cx > 0) todo.push(i - 1);
            if (cx < n - 1) todo.push(i + 1);
            if (cy > 0) todo.push(i - n);
            if (cy < n - 1) todo.push(i + n);
        }
        dirty = true;
            changes++;
    }

    /** A new, empty picture of the chosen size (the old one can still be brought back with Undo). */
    private static void start(int size) {
        if (have) remember();
        n = size;
        px = new int[size * size];
        have = true;
        picking = false;
        zoomAt = panPx = panPy = 0;
        dirty = true;
            changes++;
        save();
    }

    /**
     * A picture from Photos to carry on drawing on. A picture saved from Paint (big blocks) comes back exactly at its
     * own size; any other picture is cut square and shrunk to 64 x 64 (16 or 32 if it's that small already). Its own
     * colours are kept; see-through stays empty. Undo brings back what was there before.
     */
    private static boolean importAsMapArt;

    static void importFrom(Path file) {
        PhoneUI.toast("Importing...");
        boolean art = importAsMapArt;
        importAsMapArt = false;
        Util.ioPool().execute(() -> {
            try {
                BufferedImage img = ImageIO.read(file.toFile());
                if (img == null) throw new java.io.IOException("not a picture");
                int[] got = art ? mapArt(img) : grid(img);
                Minecraft.getInstance().execute(() -> {
                    if (have) remember();
                    n = (int) Math.round(Math.sqrt(got.length));
                    zoomAt = panPx = panPy = 0;
                    px = got;
                    have = true;
                    picking = false;
                    menu = false;
                    dirty = true;
                    changes++;
                    save();
                    PhoneUI.toast("Imported");
                });
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't import {}: {}", file, e.toString());
                Minecraft.getInstance().execute(() -> PhoneUI.toast("Couldn't import"));
            }
        });
    }

    /** The picture as 16, 32 or 64 pixels square (ARGB, 0 = empty). */
    static int[] grid(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        // pixel art in blocks (Paint's own saves, or art drawn at 16 / 32 and scaled up): read one pixel per block
        if (w == h)
            for (int g : new int[]{16, 32, 64}) {
                if (w % g != 0) continue;
                int k = w / g;
                if (blocks(img, g, k)) return sample(img, 0, 0, k, g, true);
            }
        // anything else: the middle square, each cell averaged
        int side = Math.min(w, h), g = side <= 16 ? 16 : side <= 32 ? 32 : 64;
        return sample(img, (w - side) / 2, (h - side) / 2, side / (float) g, g, false);
    }

    /** A picture as 128 x 128 map art: Paint's own map art comes back exactly; anything else is shrunk and dithered. */
    static int[] mapArt(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight(), g = MapArt.SIZE;
        int[] src;
        if (w == h && w % g == 0 && blocks(img, g, w / g)) src = sample(img, 0, 0, w / g, g, true);
        else {
            int side = Math.min(w, h);
            src = sample(img, (w - side) / 2, (h - side) / 2, side / (float) g, g, false);
        }
        return MapArt.dither(src);
    }

    /** Is every k x k block one colour (near enough, for pictures saved as JPEG)? */
    private static boolean blocks(BufferedImage img, int g, int k) {
        for (int by = 0; by < g; by++)
            for (int bx = 0; bx < g; bx++) {
                int c0 = img.getRGB(bx * k, by * k);
                for (int y = 0; y < k; y += Math.max(1, k / 4))
                    for (int x = 0; x < k; x += Math.max(1, k / 4)) {
                        int c = img.getRGB(bx * k + x, by * k + y);
                        if (Math.abs((c >>> 24) - (c0 >>> 24)) > 24 || Math.abs((c >> 16 & 255) - (c0 >> 16 & 255)) > 24
                                || Math.abs((c >> 8 & 255) - (c0 >> 8 & 255)) > 24 || Math.abs((c & 255) - (c0 & 255)) > 24) return false;
                    }
            }
        return true;
    }

    private static int[] sample(BufferedImage img, int ox, int oy, float k, int g, boolean centre) {
        int[] out = new int[g * g];
        for (int cy = 0; cy < g; cy++)
            for (int cx = 0; cx < g; cx++) {
                int x0 = ox + (int) Math.floor(cx * k), y0 = oy + (int) Math.floor(cy * k);
                int x1 = Math.max(x0 + 1, ox + (int) Math.floor((cx + 1) * k)), y1 = Math.max(y0 + 1, oy + (int) Math.floor((cy + 1) * k));
                if (centre) {   // the block's middle pixel
                    out[cy * g + cx] = keep(img.getRGB((x0 + x1) / 2, (y0 + y1) / 2));
                    continue;
                }
                long a = 0, r = 0, gr = 0, b = 0, count = 0;
                for (int y = y0; y < y1; y++)
                    for (int x = x0; x < x1; x++) {
                        int c = img.getRGB(x, y), al = c >>> 24;
                        a += al;
                        r += (c >> 16 & 255) * al;
                        gr += (c >> 8 & 255) * al;
                        b += (c & 255) * al;
                        count++;
                    }
                if (a == 0 || a / count < 128) continue;   // mostly see-through: empty
                out[cy * g + cx] = 0xFF000000 | (int) (r / a) << 16 | (int) (gr / a) << 8 | (int) (b / a);
            }
        return out;
    }

    private static int keep(int c) {
        return (c >>> 24) < 128 ? 0 : c | 0xFF000000;
    }

    /** A big copy (about 512 pixels) next to your screenshots, so it shows in Photos. Then {@code done} with it. */
    private static void export(java.util.function.Consumer<Path> done) {
        BufferedImage img = image(512 / n);
        File dir = new File(Minecraft.getInstance().gameDirectory, Screenshot.SCREENSHOT_DIR);
        String base = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"));
        Util.ioPool().execute(() -> {
            try {
                dir.mkdirs();
                File f = new File(dir, base + "_paint.png");
                for (int i = 1; f.exists(); i++) f = new File(dir, base + "_paint_" + i + ".png");
                ImageIO.write(img, "png", f);
                Path p = f.toPath();
                Minecraft.getInstance().execute(() -> done.accept(p));
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't save the picture: {}", e.toString());
                Minecraft.getInstance().execute(() -> PhoneUI.toast("Couldn't save"));
            }
        });
    }

    /** Map art as a Litematica schematic in the schematics folder: carpets, on a stone floor or on their own. */
    private static void litematic(boolean floor) {
        int[] art = px.clone();
        String base = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"));
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("schematics").resolve(".PaintApp");   // always this folder (made if missing)
        int data = net.minecraft.SharedConstants.getCurrentVersion().dataVersion().version();
        Util.ioPool().execute(() -> {
            try {
                Path f = dir.resolve("mapart_" + base + ".litematic");
                MapArt.writeLitematic(art, f, "Map Art " + base, floor ? "minecraft:stone" : null, data);
                Minecraft.getInstance().execute(() -> PhoneUI.toast("Saved to schematics/.PaintApp"));
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't save the schematic: {}", e.toString());
                Minecraft.getInstance().execute(() -> PhoneUI.toast("Couldn't save"));
            }
        });
    }

    // ------------------------------------------------------------------ screen

    static void reset() {
        load();
        menu = false;
        wheel = false;
        picking = !have;
    }

    static void close() {
        save();
        menu = false;
    }

    static void draw(Canvas c) {
        load();
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        if (picking) {
            sizes(c);
            return;
        }
        if (menu) {
            menu(c);
            return;
        }
        if (wheel) {
            wheel(c);
            return;
        }
        c.text(PhoneUI.bold("Paint"), 6, 17, Theme.txt, 1);   // an app: the home button leaves it
        String sv = "Save";
        float svx = W - 5 - c.width(sv);
        boolean sh = PhoneUI.hover(svx - 3, 13, W, 30);
        c.text(sv, svx, 18, sh ? Theme.dark(Theme.accent) : Theme.accent);
        c.hit(svx - 4, 12, W, 31, p -> menu = true);
        c.fill(0, 30, W, 31, Theme.line, 1);

        // Upright: canvas on top, palette (2 rows of 8) and tools below. Sideways: canvas on the left,
        // palette (4 rows of 4) and tools on the right.
        boolean land = W > H;
        float barH = 12, sw, room, px0, py, ax0, aw;
        int perRow = land ? 4 : 8;
        if (land) {
            room = H - 34 - 4;
            ax0 = 4 + room + 6;
            aw = W - 4 - ax0;
            sw = (float) Math.floor(Math.min((aw - 3 * 2) / 4F, (H - 34 - 4 - barH - 4 - 3 * 2 - 6) / 4.75F));
        } else {
            sw = (float) Math.floor((W - 8 - 7 * 2) / 8F);
            room = Math.min(W - 8, H - 34 - 4 - (sw * 2 + 2) - 4 - barH - 3 - (Math.round(sw * 0.75F) + 4));
            ax0 = 4;
            aw = W - 8;
        }
        roomX = land ? 4 : Math.round((W - room) / 2F);
        roomY = 34;
        roomSide = room;
        canvas(c, room);

        float pw = sw * perRow + 2 * (perRow - 1);
        px0 = Math.round(ax0 + (aw - pw) / 2F);
        py = land ? 34 : 34 + room + 4;
        for (int i = 0; i < 16; i++) {
            float x0 = px0 + (i % perRow) * (sw + 2), y0 = py + (i / perRow) * (sw + 2);
            boolean on = i == color && (!useCustom || mapArt()) && tool != Tool.ERASE;
            if (on || i == 0) c.round(x0 - 1, y0 - 1, x0 + sw + 1, y0 + sw + 1, 1, on ? Theme.txt : Theme.line, 2);   // white keeps an edge, to show on the light page
            c.image(mapArt() ? mapPaletteTexture() : paletteTexture(), x0, y0, x0 + sw, y0 + sw, i / 16F, 0, (i + 1) / 16F, 1, 3);   // colours from a texture, not vertex colours
            if (on) c.fill(x0 + sw / 2 - 1, y0 + sw / 2 - 1, x0 + sw / 2 + 1, y0 + sw / 2 + 1, i == 0 || i == 7 ? 0xFF1D1D21 : 0xFFF9FFFE, 4);
            final int idx = i;
            c.hit(x0 - 1, y0 - 1, x0 + sw + 1, y0 + sw + 1, p -> {
                color = idx;
                useCustom = false;
                if (tool == Tool.ERASE) tool = Tool.PEN;
            });
        }

        // recent colours, under the palette
        float rs = Math.round(sw * 0.75F), sy = py + (land ? 4 : 2) * (sw + 2) + 2;
        recentStrip(c, px0, px0 + pw, sy, rs);

        // tools
        int tools = mapArt() ? 5 : 6;   // map art has no colours of your own (carpets only come in 16)
        float by = H - barH - 3, bw = (aw - (tools - 1) * 2) / (float) tools;
        tool(c, ax0, by, bw, barH, Tex.PAINT_PEN, tool == Tool.PEN, () -> tool = Tool.PEN);
        tool(c, ax0 + (bw + 2), by, bw, barH, Tex.PAINT_FILL, tool == Tool.FILL, () -> tool = Tool.FILL);
        tool(c, ax0 + (bw + 2) * 2, by, bw, barH, Tex.PAINT_ERASE, tool == Tool.ERASE, () -> tool = Tool.ERASE);
        tool(c, ax0 + (bw + 2) * 3, by, bw, barH, Tex.PAINT_UNDO, false, PaintApp::undo);
        tool(c, ax0 + (bw + 2) * 4, by, bw, barH, Tex.NEW_NOTE, false, () -> picking = true);   // New: choose its size
        if (!mapArt()) colourButton(c, ax0 + (bw + 2) * 5, by, bw, barH);   // your own colour: opens the wheel
    }

    /** The recent colours strip: tap one to paint with it; drag or scroll sideways for more. */
    private static void recentStrip(Canvas c, float x0, float x1, float y, float rs) {
        loadRecent();
        stripX0 = x0;
        stripX1 = x1;
        stripY0 = y;
        stripY1 = y + rs;
        if (mapArt() || recent.isEmpty()) {   // map art: carpet colours only, all in the palette already
            recentMax = 0;
            return;
        }
        float step = rs + 2;
        recentMax = Math.max(0, recent.size() * step - 2 - (x1 - x0));
        recentScroll = Math.max(0, Math.min(recentMax, recentScroll));
        int now = tool == Tool.ERASE ? 0 : ink();
        for (int i = 0; i < recent.size(); i++) {
            float a = x0 + i * step - Math.round(recentScroll), b = a + rs;
            if (b <= x0 || a >= x1) continue;
            float ca = Math.max(a, x0), cb = Math.min(b, x1);   // cut off at the strip's ends
            int col = recent.get(i);
            if (col == now && a >= x0 && b <= x1) c.round(a - 1, y - 1, b + 1, y + rs + 1, 1, Theme.txt, 2);
            c.fill(ca, y, cb, y + rs, col, 3);
        }
        c.gesture(x0, y - 1, x1, y + rs + 1, new Canvas.Gesture() {
            float sx, start;
            boolean moved;

            @Override
            public void press(float[] p) {
                sx = p[0];
                start = recentScroll;
                moved = false;
            }

            @Override
            public void move(float[] p) {
                if (Math.abs(p[0] - sx) > 2) moved = true;
                if (moved) recentScroll = Math.max(0, Math.min(recentMax, start - (p[0] - sx)));
            }

            @Override
            public void release(float[] p) {
                if (moved || p == null) return;
                int i = (int) Math.floor((p[0] - x0 + Math.round(recentScroll)) / step);
                if (i >= 0 && i < recent.size() && (p[0] - x0 + Math.round(recentScroll)) - i * step <= rs) use(recent.get(i));
            }
        });
    }

    /** Paint with this colour: its dye if it is one, else as your own colour. */
    private static void use(int col) {
        if (tool == Tool.ERASE) tool = Tool.PEN;
        for (int i = 0; i < COLORS.length; i++)
            if (COLORS[i] == col) {
                color = i;
                useCustom = false;
                return;
            }
        float[] hsb = java.awt.Color.RGBtoHSB(col >> 16 & 255, col >> 8 & 255, col & 255, null);
        hue = hsb[0];
        sat = hsb[1];
        val = hsb[2];
        useCustom = true;
    }

    /** Just painted with {@code col}: to the front of the recent colours (near-identical ones count as the same). */
    private static void used(int col) {
        if (mapArt()) return;
        loadRecent();
        col |= 0xFF000000;
        if (!recent.isEmpty() && close(recent.get(0), col)) return;
        for (int i = 0; i < recent.size(); i++)
            if (close(recent.get(i), col)) {
                recent.remove(i);
                break;
            }
        recent.add(0, col);
        while (recent.size() > 20) recent.remove(recent.size() - 1);
        recentScroll = 0;
        try {
            StringBuilder b = new StringBuilder();
            for (int r : recent) b.append(String.format("%06X", r & 0xFFFFFF)).append('\n');
            java.nio.file.Files.writeString(recentFile(), b.toString());
        } catch (Exception ignored) {
        }
    }

    private static boolean close(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) <= 2 && Math.abs((a >> 8 & 255) - (b >> 8 & 255)) <= 2 && Math.abs((a & 255) - (b & 255)) <= 2;
    }

    private static Path recentFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_paint_colours.txt");
    }

    private static void loadRecent() {
        if (recentLoaded) return;
        recentLoaded = true;
        try {
            for (String l : java.nio.file.Files.readAllLines(recentFile()))
                if (l.trim().matches("[0-9A-Fa-f]{6}") && recent.size() < 20) recent.add(0xFF000000 | Integer.parseInt(l.trim(), 16));
        } catch (Exception ignored) {
        }
    }

    /** Each picture pixel's size in phone pixels at the current zoom (whole pixels: no shimmer). */
    private static float cell(float room) {
        float fit = room >= n ? (float) Math.floor(room / n) : room / n;   // bigger than the space (map art): shrunk to fit
        return fit * ZOOMS[zoomAt];
    }

    /** Keeps the view inside the picture. */
    private static void clampPan(float cell, float room) {
        int full = Math.round(n * cell), view = (int) Math.min(room, full);
        panPx = Math.max(0, Math.min(full - view, panPx));
        panPy = Math.max(0, Math.min(full - view, panPy));
    }

    /** The wheel over the canvas: zoom in or out, keeping the pixel under the pointer where it is. */
    static void scroll(double amount) {
        if (picking || menu || wheel || roomSide <= 0) return;
        if (PhoneUI.my >= stripY0 - 2 && PhoneUI.my <= stripY1 + 2 && PhoneUI.mx >= stripX0 && PhoneUI.mx <= stripX1) {   // over the recent colours: sideways
            recentScroll = Math.max(0, Math.min(recentMax, recentScroll - (float) amount * 12));
            return;
        }
        float before = cell(roomSide);
        int next = Math.max(0, Math.min(ZOOMS.length - 1, zoomAt + (amount > 0 ? 1 : -1)));
        if (next == zoomAt) return;
        // the picture point under the pointer (or the middle), before
        float mx = Float.isNaN(PhoneUI.mx) ? roomX + roomSide / 2 : PhoneUI.mx, my = Float.isNaN(PhoneUI.my) ? roomY + roomSide / 2 : PhoneUI.my;
        float bView = Math.min(roomSide, n * before), bx0 = roomX + Math.round((roomSide - bView) / 2F), by0 = roomY + Math.round((roomSide - bView) / 2F);
        float fx = (mx - bx0 + panPx) / before, fy = (my - by0 + panPy) / before;
        zoomAt = next;
        float after = cell(roomSide);
        float aView = Math.min(roomSide, n * after), ax0 = roomX + Math.round((roomSide - aView) / 2F), ay0 = roomY + Math.round((roomSide - aView) / 2F);
        panPx = Math.round(fx * after - (mx - ax0));
        panPy = Math.round(fy * after - (my - ay0));
        clampPan(after, roomSide);
    }

    private static void canvas(Canvas c, float room) {
        float cell = cell(room);
        int full = Math.round(n * cell);
        clampPan(cell, room);
        float side = Math.min(room, full);
        float x0 = roomX + Math.round((room - side) / 2F), y0 = roomY + Math.round((room - side) / 2F);
        // the picture is one texture (empty pixels as a light checkerboard); zoomed in, only the part in view
        float u0 = panPx / (float) full, v0 = panPy / (float) full, u1 = (panPx + side) / full, v1 = (panPy + side) / full;
        c.image(canvasTexture(), x0, y0, x0 + side, y0 + side, u0, v0, u1, v1, 2);
        // close up: a faint grid between the pixels
        if (cell >= 6) {
            int line = 0xFFC6C6CC;   // light gray, a little darker than the checkerboard's darker squares
            int ic = Math.round(cell);
            for (int gx = (ic - panPx % ic) % ic; gx < side; gx += ic) c.fill(x0 + gx, y0, x0 + gx + 1, y0 + side, line, 3);
            for (int gy = (ic - panPy % ic) % ic; gy < side; gy += ic) c.fill(x0, y0 + gy, x0 + side, y0 + gy + 1, line, 3);
        }
        if (zoomAt > 0) {   // how far in
            String z = ZOOMS[zoomAt] + "x";
            c.fill(x0 + side - c.width(z) - 3, y0 + 1, x0 + side - 1, y0 + 10, 0x99000000, 5);
            c.text(z, x0 + side - c.width(z) - 2, y0 + 2, 0xFFFFFFFF);
        }
        // the pixel under the mouse: what a click would put there
        if (PhoneUI.hover(x0, y0, x0 + side, y0 + side)) {
            int hx = (int) ((PhoneUI.mx - x0 + panPx) / cell), hy = (int) ((PhoneUI.my - y0 + panPy) / cell);
            float rx0 = Math.max(x0, (float) Math.floor(x0 + hx * cell - panPx)), ry0 = Math.max(y0, (float) Math.floor(y0 + hy * cell - panPy));
            float rx1 = Math.min(x0 + side, Math.max(rx0 + 1, (float) Math.floor(x0 + (hx + 1) * cell - panPx))), ry1 = Math.min(y0 + side, Math.max(ry0 + 1, (float) Math.floor(y0 + (hy + 1) * cell - panPy)));
            int col = tool == Tool.ERASE ? 0xFFF4F4F6 : ink();
            if (rx1 > rx0 && ry1 > ry0) c.fill(rx0, ry0, rx1, ry1, col, 4);
        }
        c.gesture(x0, y0, x0 + side, y0 + side, new Canvas.Gesture() {
            int lx, ly;

            private int cx(float[] p) {
                return Math.max(0, Math.min(n - 1, (int) ((p[0] - x0 + panPx) / cell)));
            }

            private int cy(float[] p) {
                return Math.max(0, Math.min(n - 1, (int) ((p[1] - y0 + panPy) / cell)));
            }

            @Override
            public void press(float[] p) {
                remember();
                lx = cx(p);
                ly = cy(p);
                if (tool == Tool.FILL) fill(lx, ly);
                else set(lx, ly);
            }

            @Override
            public void move(float[] p) {
                if (tool == Tool.FILL) return;
                int x = cx(p), y = cy(p);
                if (x == lx && y == ly) return;
                line(lx, ly, x, y);
                lx = x;
                ly = y;
            }

            @Override
            public void release(float[] p) {
                save();
            }
        });
        // right-drag: move around when zoomed in
        c.rightGesture(x0, y0, x0 + side, y0 + side, new Canvas.Gesture() {
            float sx, sy;
            int px0, py0;

            @Override
            public void press(float[] p) {
                sx = p[0];
                sy = p[1];
                px0 = panPx;
                py0 = panPy;
            }

            @Override
            public void move(float[] p) {
                panPx = Math.round(px0 - (p[0] - sx));
                panPy = Math.round(py0 - (p[1] - sy));
                clampPan(cell, room);
            }
        });
    }

    private static void tool(Canvas c, float x0, float y0, float w, float h, net.minecraft.resources.Identifier icon, boolean on, Runnable action) {
        boolean hot = PhoneUI.hover(x0, y0, x0 + w, y0 + h);
        int bg = on ? (hot ? Theme.dark(Theme.accent) : Theme.accent) : (hot ? Theme.hover : Theme.card);
        c.round(x0, y0, x0 + w, y0 + h, 1, bg, 2);
        c.tinted(icon, Math.round(x0 + w / 2 - 4), Math.round(y0 + h / 2 - 4), 8, 8, on ? 0xFFFFFFFF : Theme.txt, 3);
        c.hit(x0, y0, x0 + w, y0 + h, p -> action.run());
    }

    // ------------------------------------------------------------------ colour wheel

    private static final net.minecraft.resources.Identifier DISC_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_wheel"),
            BAR_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_value");
    private static final int DISC = 96;
    private static Platform.Dyn discTex, barTex;
    private static float discFor = -1, barH = -1, barS = -1;
    private static final TextField hex = new TextField(false, 7);

    static {
        hex.onEnter = () -> {
            setHex(hex.get());
            PhoneUI.unfocus();
        };
    }

    /** The tool bar's colour button: your own colour (selected when you're using it); opens the wheel. */
    private static void colourButton(Canvas c, float x0, float y0, float w, float h) {
        boolean hot = PhoneUI.hover(x0, y0, x0 + w, y0 + h), on = useCustom && tool != Tool.ERASE;
        c.round(x0, y0, x0 + w, y0 + h, 1, on ? (hot ? Theme.dark(Theme.accent) : Theme.accent) : (hot ? Theme.hover : Theme.card), 2);
        float s = Math.min(w, h) - 4, sx = Math.round(x0 + (w - s) / 2), sy = Math.round(y0 + (h - s) / 2);
        c.image(discTexture(), sx, sy, sx + s, sy + s, 0, 0, 1, 1, 3);   // a little wheel
        c.hit(x0, y0, x0 + w, y0 + h, p -> {
            wheel = true;
            if (!useCustom) fromRgb(COLORS[color]);   // start from the dye you had
            hex.set(hexOf(hsv(hue, sat, val)));
        });
    }

    private static String hexOf(int argb) {
        return String.format(java.util.Locale.ROOT, "#%06X", argb & 0xFFFFFF);
    }

    private static void fromRgb(int argb) {
        float[] f = java.awt.Color.RGBtoHSB(argb >> 16 & 255, argb >> 8 & 255, argb & 255, null);
        hue = f[0];
        sat = f[1];
        val = f[2];
    }

    private static void setHex(String t) {
        t = t.trim().replace("#", "");
        if (t.length() == 3) t = "" + t.charAt(0) + t.charAt(0) + t.charAt(1) + t.charAt(1) + t.charAt(2) + t.charAt(2);
        if (!t.matches("[0-9a-fA-F]{6}")) {
            PhoneUI.toast("Use #RRGGBB");
            return;
        }
        fromRgb(Integer.parseInt(t, 16));
        pick();
    }

    /** The wheel's colour is now what you draw with. */
    private static void pick() {
        useCustom = true;
        if (tool == Tool.ERASE) tool = Tool.PEN;
        if (PhoneUI.field != hex) hex.set(hexOf(hsv(hue, sat, val)));
    }

    /** Recently used colours of your own (newest first), kept in the settings. */
    private static java.util.List<Integer> recent() {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (String h : PhoneConfig.paintRecent.split(","))
            if (h.matches("[0-9a-fA-F]{6}")) out.add(0xFF000000 | Integer.parseInt(h, 16));
        return out;
    }

    private static void remember(int argb) {
        java.util.List<Integer> r = recent();
        r.remove((Integer) argb);
        r.add(0, argb);
        while (r.size() > 8) r.remove(r.size() - 1);
        StringBuilder b = new StringBuilder();
        for (int c : r) b.append(b.length() == 0 ? "" : ",").append(String.format(java.util.Locale.ROOT, "%06X", c & 0xFFFFFF));
        PhoneConfig.paintRecent = b.toString();
        PhoneUI.settingsChanged();
    }

    /** The hue / saturation disc at the current brightness (red at the top, round the clock; grey in the middle). */
    private static net.minecraft.resources.Identifier discTexture() {
        if (discTex == null) discTex = Platform.P.dynamic(DISC_ID, "p01t3rphone colour wheel", new com.mojang.blaze3d.platform.NativeImage(DISC, DISC, false), Platform.Filter.LINEAR);
        float v = wheel ? val : 1;
        if (discFor != v) {
            discFor = v;
            var img = discTex.getPixels();
            float r = DISC / 2F;
            for (int y = 0; y < DISC; y++)
                for (int x = 0; x < DISC; x++) {
                    float dx = x + 0.5F - r, dy = y + 0.5F - r, d = (float) Math.sqrt(dx * dx + dy * dy) / r;
                    if (d > 1) {
                        img.setPixel(x, y, 0);
                        continue;
                    }
                    float h = (float) ((Math.atan2(dx, -dy) / (2 * Math.PI) + 1) % 1);
                    int rgb = hsv(h, d, v);
                    float edge = Math.min(1, (1 - d) * r);   // soft rim
                    img.setPixel(x, y, ((int) (edge * 255) << 24) | (rgb & 0xFFFFFF));
                }
            discTex.upload();
        }
        return DISC_ID;
    }

    /** The brightness bar for the chosen hue and saturation (bright at the top). */
    private static net.minecraft.resources.Identifier barTexture() {
        if (barTex == null) barTex = Platform.P.dynamic(BAR_ID, "p01t3rphone colour value", new com.mojang.blaze3d.platform.NativeImage(1, 64, false), Platform.Filter.LINEAR);
        if (barH != hue || barS != sat) {
            barH = hue;
            barS = sat;
            for (int y = 0; y < 64; y++) barTex.getPixels().setPixel(0, y, hsv(hue, sat, 1 - y / 63F));
            barTex.upload();
        }
        return BAR_ID;
    }

    /** Your own colour: a wheel for hue and saturation, a bar for brightness, the code, and recent colours. */
    private static void wheel(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        PhoneUI.backButton(c, "Paint", PaintApp::closeWheel);
        String t = "Colour";
        c.text(PhoneUI.bold(t), Math.round((W - c.width(t)) / 2F), 18, Theme.txt, 1);
        c.fill(0, 30, W, 31, Theme.line, 1);
        boolean land = W > H;
        float barW = 8, gap = 6;
        float dRaw = land ? Math.min(H - 31 - 10, W / 2F - barW - gap - 8) : Math.min(W - 8 - barW - gap, H - 31 - 70);
        final float d = (float) Math.floor(dRaw);
        float dx0 = land ? 4 : Math.round((W - d - gap - barW) / 2F), dy0 = 35;
        float bx0 = dx0 + d + gap;
        // the disc
        c.image(discTexture(), dx0, dy0, dx0 + d, dy0 + d, 0, 0, 1, 1, 2);
        float r = d / 2, mx = dx0 + r + (float) Math.sin(hue * 2 * Math.PI) * sat * r, my = dy0 + r - (float) Math.cos(hue * 2 * Math.PI) * sat * r;
        ring(c, Math.round(mx), Math.round(my), val > 0.5F ? 0xFF000000 : 0xFFFFFFFF);
        c.gesture(dx0, dy0, dx0 + d, dy0 + d, new Canvas.Gesture() {
            void at(float[] p) {
                float ex = p[0] - dx0 - r, ey = p[1] - dy0 - r;
                hue = (float) ((Math.atan2(ex, -ey) / (2 * Math.PI) + 1) % 1);
                sat = Math.min(1, (float) Math.sqrt(ex * ex + ey * ey) / r);
                pick();
            }

            @Override
            public void press(float[] p) {
                at(p);
            }

            @Override
            public void move(float[] p) {
                at(p);
            }
        });
        // the brightness bar
        c.image(barTexture(), bx0, dy0, bx0 + barW, dy0 + d, 0, 0, 1, 1, 2);
        float ly = Math.round(dy0 + (1 - val) * (d - 1));
        c.fill(bx0 - 2, ly, bx0 + barW + 2, ly + 1, Theme.txt, 3);
        c.gesture(bx0 - 3, dy0, bx0 + barW + 3, dy0 + d, new Canvas.Gesture() {
            void at(float[] p) {
                val = Math.max(0, Math.min(1, 1 - (p[1] - dy0) / (d - 1)));
                pick();
            }

            @Override
            public void press(float[] p) {
                at(p);
            }

            @Override
            public void move(float[] p) {
                at(p);
            }
        });
        // the colour, its code, Done
        float px0 = land ? bx0 + barW + 8 : 4, pw = land ? W - 4 - px0 : W - 8, y = land ? dy0 : dy0 + d + 6;
        int now = hsv(hue, sat, val);
        c.round(px0, y, px0 + 16, y + 13, 2, now, 2);
        boolean typing = PhoneUI.field == hex;
        float fx0 = px0 + 20, fx1 = px0 + pw;
        c.round(fx0, y, fx1, y + 13, 2, Theme.field, 1);
        c.outline(fx0, y, fx1, y + 13, typing ? Theme.accent : PhoneUI.hover(fx0, y, fx1, y + 13) ? Theme.mut : Theme.line, 2);
        hex.drawLine(c, fx0 + 4, y + 3, (int) (fx1 - fx0 - 8), typing, "#RRGGBB", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        final float fy = y;
        c.tap(fx0, fy, fx1, fy + 13, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(hex);
            hex.clickLine(p[0] - fx0 - 4);
        });
        y += 17;
        java.util.List<Integer> rec = recent();
        if (!rec.isEmpty()) {
            c.text("Recent", px0, y, Theme.mut);
            y += 10;
            float sw = Math.min(11, (pw - 7 * 2) / 8F);
            for (int i = 0; i < rec.size(); i++) {
                float sx = Math.round(px0 + i * (sw + 2));
                int col = rec.get(i);
                c.round(sx, y, sx + sw, y + sw, 1, col, 2);
                c.hit(sx, y, sx + sw, y + sw, p -> {
                    fromRgb(col);
                    pick();
                });
            }
            y += sw + 5;
        }
        float by0 = land ? Math.max(y, H - 17) : Math.max(y, H - 17), by1 = Math.min(H - 2, by0 + 13);
        boolean hot = PhoneUI.hover(px0, by0, px0 + pw, by1);
        c.round(px0, by0, px0 + pw, by1, 2, hot ? Theme.dark(Theme.accent) : Theme.accent, 1);
        c.text("Done", Math.round(px0 + pw / 2 - c.width("Done") / 2F), Math.round(by0 + (by1 - by0) / 2 - 4), 0xFFFFFFFF);
        c.hit(px0, by0, px0 + pw, by1, p -> closeWheel());
    }

    private static void closeWheel() {
        if (useCustom) remember(hsv(hue, sat, val));
        wheel = false;
        discFor = -1;   // the tool bar's little wheel is drawn bright
        PhoneUI.unfocus();
    }

    /** A small hollow circle marking the chosen spot on the wheel. */
    private static void ring(Canvas c, float x, float y, int col) {
        c.fill(x - 1, y - 3, x + 2, y - 2, col, 4);
        c.fill(x - 1, y + 3, x + 2, y + 4, col, 4);
        c.fill(x - 3, y - 1, x - 2, y + 2, col, 4);
        c.fill(x + 3, y - 1, x + 4, y + 2, col, 4);
        c.fill(x - 2, y - 2, x - 1, y - 1, col, 4);
        c.fill(x + 2, y - 2, x + 3, y - 1, col, 4);
        c.fill(x - 2, y + 2, x - 1, y + 3, col, 4);
        c.fill(x + 2, y + 2, x + 3, y + 3, col, 4);
    }

    /** Save's page: to Photos, as the wallpaper, and the canvas size. */
    private static void menu(Canvas c) {
        int W = PhoneUI.W, row = W > PhoneUI.H ? 16 : 18;
        PhoneUI.backButton(c, "Paint", () -> menu = false);
        c.fill(0, 30, W, 31, Theme.line, 1);
        // a small preview of the drawing (sideways: on the left, the choices beside it)
        boolean land = W > PhoneUI.H;
        float side = previewSide(land ? Math.min(PhoneUI.H - 42, W / 3F) : Math.min(W - 40, 64)), x0 = land ? 6 : Math.round((W - side) / 2F), y0 = 36;
        canvasPreview(c, x0, y0, side);
        float y = land ? y0 : y0 + side + 6, rx0 = land ? x0 + side + 8 : 4;   // the choices go below (or beside) however big it is
        String[] labels = mapArt() ? new String[]{"Save to Photos", "Set as Wallpaper", "Litematic (with floor)", "Litematic (carpets only)"}
                : new String[]{"Save to Photos", "Set as Wallpaper"};
        c.round(rx0, y, W - 4, y + row * labels.length, 2, Theme.section, 1);
        for (int i = 0; i < labels.length; i++) {
            float ry = y + i * row;
            if (PhoneUI.hover(rx0, ry, W - 4, ry + row)) c.fill(rx0 + 1, ry + (i == 0 ? 1 : 0), W - 5, ry + row - (i == labels.length - 1 ? 1 : 0), Theme.hover, 2);
            if (i > 0) c.fill(rx0 + 4, ry, W - 8, ry + 1, Theme.line, 3);
            String l = PhoneUI.fit(c, labels[i], W - 4 - rx0 - 10);
            c.text(l, rx0 + 5, ry + (row - 8) / 2F, Theme.accent);
            final int idx = i;
            c.hit(rx0, ry, W - 4, ry + row, p -> {
                menu = false;
                if (idx >= 2) litematic(idx == 2);
                else if (idx == 0) export(f -> PhoneUI.toast("Saved to Photos"));
                else export(f -> {
                    Theme.setWallpaper(f);
                    PhoneUI.toast("Wallpaper set");
                });
            });
        }
    }

    /** The preview's size for about {@code room} pixels: whole pixels per picture pixel, or shrunk to fit if it's bigger. */
    private static float previewSide(float room) {
        room = (float) Math.floor(room);
        return n <= room ? (float) Math.floor(room / n) * n : room;
    }

    private static void canvasPreview(Canvas c, float x0, float y0, float side) {
        c.image(canvasTexture(), x0, y0, side, side, 2);
    }

    // ------------------------------------------------------------------ textures

    private static final net.minecraft.resources.Identifier CANVAS_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_canvas"),
            PALETTE_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_palette"),
            GRID16_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_grid16"),
            GRID32_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_grid32"),
            GRID64_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_grid64");
    private static Platform.Dyn canvasTex;
    private static boolean paletteMade, gridsMade;

    private static int checker(int x, int y, int size) {
        int block = Math.max(1, size / 4);
        return ((x / block + y / block) % 2 == 1) ? 0xFFD4D4DA : 0xFFE8E8EC;
    }

    /** A texture with sharp (nearest) pixels, registered under {@code id}. */
    private static Platform.Dyn make(net.minecraft.resources.Identifier id, int w, int h) {
        return Platform.P.dynamic(id, "p01t3rphone " + id.getPath(), new com.mojang.blaze3d.platform.NativeImage(w, h, false), Platform.Filter.NEAREST);
    }

    private static net.minecraft.resources.Identifier canvasTexture() {
        if (canvasTex == null || texSize != n) {
            if (canvasTex != null) Platform.P.release(CANVAS_ID, canvasTex);
            canvasTex = make(CANVAS_ID, n, n);
            texSize = n;
            uploaded = -1;
        }
        if (uploaded != changes) {
            var img = canvasTex.getPixels();
            for (int y = 0; y < n; y++)
                for (int x = 0; x < n; x++) {
                    int c = px[y * n + x];
                    img.setPixel(x, y, c == 0 ? checker(x, y, n) : c);
                }
            canvasTex.upload();
            uploaded = changes;
        }
        return CANVAS_ID;
    }

    private static final net.minecraft.resources.Identifier MAP_PALETTE_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_map_palette");
    private static boolean mapPaletteMade;

    /** The 16 carpet colours as a map shows them. */
    static net.minecraft.resources.Identifier mapPaletteTexture() {
        if (!mapPaletteMade) {
            mapPaletteMade = true;
            var t = make(MAP_PALETTE_ID, 16, 1);
            for (int i = 0; i < 16; i++) t.getPixels().setPixel(i, 0, MapArt.COLORS[i]);
            t.upload();
        }
        return MAP_PALETTE_ID;
    }

    static net.minecraft.resources.Identifier paletteTexture() {
        if (!paletteMade) {
            paletteMade = true;
            var t = make(PALETTE_ID, 16, 1);
            for (int i = 0; i < 16; i++) t.getPixels().setPixel(i, 0, COLORS[i]);
            t.upload();
        }
        return PALETTE_ID;
    }

    private static net.minecraft.resources.Identifier gridTexture(int size) {
        if (!gridsMade) {
            gridsMade = true;
            for (int s : new int[]{16, 32, 64}) {
                var t = make(s == 16 ? GRID16_ID : s == 32 ? GRID32_ID : GRID64_ID, s, s);
                for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) t.getPixels().setPixel(x, y, (x + y) % 2 == 1 ? 0xFFD4D4DA : 0xFFE8E8EC);
                t.upload();
            }
        }
        return size == 16 ? GRID16_ID : size == 32 ? GRID32_ID : GRID64_ID;
    }

    /** New picture: pick its size (or map art), or bring one in from Photos. */
    private static void sizes(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        if (have) PhoneUI.backButton(c, "Paint", () -> {
            picking = false;
            confirm = null;
        });
        String t = "New Picture";
        if (have) c.text(PhoneUI.bold(t), Math.round((W - c.width(t)) / 2F), 18, Theme.txt, 1);
        else c.text(PhoneUI.bold(t), 6, 17, Theme.txt, 1);
        c.fill(0, 30, W, 31, Theme.line, 1);
        boolean land = W > H;
        // a 2 x 2 grid: 16, 32, 64, and map art (128)
        float gridW = land ? W / 2F - 6 : W - 8, label = 11, gap = 4;
        float tw = (float) Math.floor(Math.min((gridW - gap) / 2F, ((land ? H - 36 : H - 36 - 2 * 18 - 8) - 2 * label - gap) / 2F));
        float gx0 = land ? 4 + Math.round((gridW - 2 * tw - gap) / 2F) : Math.round((W - 2 * tw - gap) / 2F), gy0 = 35;
        String[] names = {"16 x 16", "32 x 32", "64 x 64", "Map Art"};
        for (int i = 0; i < 4; i++) {
            int size = i < 3 ? 16 << i : MapArt.SIZE;
            float x0 = gx0 + (i % 2) * (tw + gap), y0 = gy0 + (i / 2) * (tw + label + gap);
            boolean hot = PhoneUI.hover(x0, y0, x0 + tw, y0 + tw + label);
            if (hot) c.round(x0 - 1, y0 - 1, x0 + tw + 1, y0 + tw + 1, 2, Theme.accent, 1);
            c.fill(x0, y0, x0 + tw, y0 + tw, 0xFFE8E8EC, 2);
            if (i < 3) {   // a little grid showing how fine it is
                float g = tw >= size ? (float) Math.floor(tw / size) * size : tw - 2;
                c.image(gridTexture(size), Math.round(x0 + (tw - g) / 2), Math.round(y0 + (tw - g) / 2), g, g, 3);
            } else {   // map art: a patchwork of the carpet colours
                float q = (tw - 4) / 4F;
                for (int k = 0; k < 16; k++) {
                    float qx = Math.round(x0 + 2 + (k % 4) * q), qy = Math.round(y0 + 2 + (k / 4) * q);
                    c.image(mapPaletteTexture(), qx, qy, Math.round(x0 + 2 + (k % 4 + 1) * q), Math.round(y0 + 2 + (k / 4 + 1) * q), k / 16F, 0, (k + 1) / 16F, 1, 3);
                }
            }
            String l = PhoneUI.fit(c, names[i], tw + gap);
            c.text(l, Math.round(x0 + (tw - c.width(l)) / 2F), y0 + tw + 2, hot ? Theme.accent : Theme.txt);
            c.hit(x0 - 1, y0 - 1, x0 + tw + 1, y0 + tw + label, p -> sure(() -> start(size)));
        }
        // or carry on with an old picture
        float rx0 = land ? W / 2F + 2 : 4, rx1 = W - 4, row = 16, y = land ? 35 : gy0 + 2 * (tw + label + gap) + 2;
        String[] rows = {"Import from Photos", "Import as Map Art"};
        for (int i = 0; i < 2; i++) {
            float ry = y + i * (row + 3);
            boolean hot = PhoneUI.hover(rx0, ry, rx1, ry + row);
            c.round(rx0, ry, rx1, ry + row, 2, hot ? Theme.hover : Theme.section, 1);
            c.text(PhoneUI.fit(c, rows[i], rx1 - rx0 - 10), rx0 + 5, ry + 4, Theme.accent);
            final boolean art = i == 1;
            c.hit(rx0, ry, rx1, ry + row, p -> sure(() -> {
                importAsMapArt = art;
                PhotosApp.pickForPaint();
            }));
        }
        if (confirm != null) confirm(c, W, H);
    }

    private static Runnable confirm;   // waiting on "Start a new canvas?"

    /** With a picture going: ask first (it's replaced). */
    private static void sure(Runnable then) {
        if (have) confirm = then;
        else then.run();
    }

    private static void confirm(Canvas c0, int W, int H) {
        Canvas c = c0.overlay(0.8F);
        c.fill(0, 0, W, H, 0xB0000000, 1);
        c.hit(0, 0, W, H, p -> confirm = null);   // outside: cancel
        float bw = Math.min(W - 16, 120), x0 = Math.round((W - bw) / 2F), x1 = x0 + bw, bh = 52, y0 = Math.round((H - bh) / 2F);
        c.round(x0, y0, x1, y0 + bh, 3, Theme.card, 2);
        c.hit(x0, y0, x1, y0 + bh, p -> {
        });
        var t = PhoneUI.bold("New canvas?");
        c.text(t, Math.round((W - c.width(t)) / 2F), y0 + 6, Theme.txt, 1);
        String m = PhoneUI.fit(c, "Your drawing will be replaced", bw - 8);
        c.text(m, Math.round((W - c.width(m)) / 2F), y0 + 18, Theme.mut);
        float mid = Math.round((x0 + x1) / 2F), by = y0 + bh - 18;
        boolean ch = PhoneUI.hover(x0 + 4, by, mid - 2, by + 13), sh = PhoneUI.hover(mid + 2, by, x1 - 4, by + 13);
        c.round(x0 + 4, by, mid - 2, by + 13, 2, ch ? Theme.hover : Theme.section, 3);
        c.round(mid + 2, by, x1 - 4, by + 13, 2, sh ? Theme.dark(Theme.accent) : Theme.accent, 3);
        c.text("Cancel", Math.round((x0 + 4 + mid - 2 - c.width("Cancel")) / 2F), by + 3, Theme.txt);
        c.text("Start", Math.round((mid + 2 + x1 - 4 - c.width("Start")) / 2F), by + 3, Theme.onAccent);
        c.hit(x0 + 4, by, mid - 2, by + 13, p -> confirm = null);
        c.hit(mid + 2, by, x1 - 4, by + 13, p -> {
            Runnable r = confirm;
            confirm = null;
            if (r != null) r.run();
        });
        c.flush();
    }
}
