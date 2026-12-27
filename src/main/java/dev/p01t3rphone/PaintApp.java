package dev.p01t3rphone;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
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
    private static boolean loaded, dirty, menu, picking, have;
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
            if (img == null || img.getWidth() != img.getHeight() || (img.getWidth() != 16 && img.getWidth() != 32)) return;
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

    private static void set(int x, int y) {
        if (x < 0 || y < 0 || x >= n || y >= n) return;
        int c = tool == Tool.ERASE ? 0 : COLORS[color];
        if (px[y * n + x] != c) {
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
        int from = px[y * n + x], to = COLORS[color];
        if (from == to) return;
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
        dirty = true;
            changes++;
        save();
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

    // ------------------------------------------------------------------ screen

    static void reset() {
        load();
        menu = false;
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
            sw = (float) Math.floor(Math.min((aw - 3 * 2) / 4F, (H - 34 - 4 - barH - 4 - 3 * 2) / 4F));
        } else {
            sw = (float) Math.floor((W - 8 - 7 * 2) / 8F);
            room = Math.min(W - 8, H - 34 - 4 - (sw * 2 + 2) - 4 - barH - 3);
            ax0 = 4;
            aw = W - 8;
        }
        float cell = Math.max(1, (float) Math.floor(room / n)), side = cell * n;   // whole phone pixels: no shimmer
        float cx0 = land ? 4 + Math.round((room - side) / 2F) : Math.round((W - side) / 2F), cy0 = 34 + Math.round((room - side) / 2F);
        canvas(c, cx0, cy0, side, cell);

        float pw = sw * perRow + 2 * (perRow - 1);
        px0 = Math.round(ax0 + (aw - pw) / 2F);
        py = land ? 34 : 34 + room + 4;
        for (int i = 0; i < 16; i++) {
            float x0 = px0 + (i % perRow) * (sw + 2), y0 = py + (i / perRow) * (sw + 2);
            boolean on = i == color && tool != Tool.ERASE;
            if (on) c.round(x0 - 1, y0 - 1, x0 + sw + 1, y0 + sw + 1, 1, Theme.txt, 2);
            c.image(paletteTexture(), x0, y0, x0 + sw, y0 + sw, i / 16F, 0, (i + 1) / 16F, 1, 3);   // colours from a texture, not vertex colours
            if (on) c.fill(x0 + sw / 2 - 1, y0 + sw / 2 - 1, x0 + sw / 2 + 1, y0 + sw / 2 + 1, i == 0 || i == 7 ? 0xFF1D1D21 : 0xFFF9FFFE, 4);
            final int idx = i;
            c.hit(x0 - 1, y0 - 1, x0 + sw + 1, y0 + sw + 1, p -> {
                color = idx;
                if (tool == Tool.ERASE) tool = Tool.PEN;
            });
        }

        // tools
        float by = H - barH - 3, bw = (aw - 4 * 2) / 5F;
        tool(c, ax0, by, bw, barH, Tex.PAINT_PEN, tool == Tool.PEN, () -> tool = Tool.PEN);
        tool(c, ax0 + (bw + 2), by, bw, barH, Tex.PAINT_FILL, tool == Tool.FILL, () -> tool = Tool.FILL);
        tool(c, ax0 + (bw + 2) * 2, by, bw, barH, Tex.PAINT_ERASE, tool == Tool.ERASE, () -> tool = Tool.ERASE);
        tool(c, ax0 + (bw + 2) * 3, by, bw, barH, Tex.PAINT_UNDO, false, PaintApp::undo);
        tool(c, ax0 + (bw + 2) * 4, by, bw, barH, Tex.NEW_NOTE, false, () -> picking = true);   // New: choose its size
    }

    private static void canvas(Canvas c, float x0, float y0, float side, float cell) {
        // the picture is one texture (empty pixels as a light checkerboard), drawn as a single square
        c.image(canvasTexture(), x0, y0, side, side, 2);
        // the pixel under the mouse: what a click would put there
        if (PhoneUI.hover(x0, y0, x0 + side, y0 + side)) {
            int hx = (int) ((PhoneUI.mx - x0) / cell), hy = (int) ((PhoneUI.my - y0) / cell);
            int col = tool == Tool.ERASE ? 0xFFF4F4F6 : COLORS[color];
            c.fill(x0 + hx * cell, y0 + hy * cell, x0 + (hx + 1) * cell, y0 + (hy + 1) * cell, col, 3);
        }
        c.gesture(x0, y0, x0 + side, y0 + side, new Canvas.Gesture() {
            int lx, ly;

            private int cx(float[] p) {
                return Math.max(0, Math.min(n - 1, (int) ((p[0] - x0) / cell)));
            }

            private int cy(float[] p) {
                return Math.max(0, Math.min(n - 1, (int) ((p[1] - y0) / cell)));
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
    }

    private static void tool(Canvas c, float x0, float y0, float w, float h, net.minecraft.resources.Identifier icon, boolean on, Runnable action) {
        boolean hot = PhoneUI.hover(x0, y0, x0 + w, y0 + h);
        int bg = on ? (hot ? Theme.dark(Theme.accent) : Theme.accent) : (hot ? Theme.hover : Theme.card);
        c.round(x0, y0, x0 + w, y0 + h, 1, bg, 2);
        c.tinted(icon, Math.round(x0 + w / 2 - 4), Math.round(y0 + h / 2 - 4), 8, 8, on ? 0xFFFFFFFF : Theme.txt, 3);
        c.hit(x0, y0, x0 + w, y0 + h, p -> action.run());
    }

    /** Save's page: to Photos, as the wallpaper, and the canvas size. */
    private static void menu(Canvas c) {
        int W = PhoneUI.W, row = 18;
        PhoneUI.backButton(c, "Paint", () -> menu = false);
        c.fill(0, 30, W, 31, Theme.line, 1);
        // a small preview of the drawing
        float side = 40, x0 = Math.round((W - side) / 2F), y0 = 36;
        canvasPreview(c, x0, y0, side);
        float y = y0 + side + 6;
        String[] labels = {"Save to Photos", "Set as Wallpaper"};
        c.round(4, y, W - 4, y + row * 2, 2, Theme.section, 1);
        for (int i = 0; i < labels.length; i++) {
            float ry = y + i * row;
            if (PhoneUI.hover(4, ry, W - 4, ry + row)) c.fill(5, ry + (i == 0 ? 1 : 0), W - 5, ry + row - (i == 1 ? 1 : 0), Theme.hover, 2);
            if (i > 0) c.fill(8, ry, W - 8, ry + 1, Theme.line, 3);
            String l = PhoneUI.fit(c, labels[i], W - 16);
            c.text(l, 9, ry + 5, Theme.accent);
            final int idx = i;
            c.hit(4, ry, W - 4, ry + row, p -> {
                menu = false;
                if (idx == 0) export(f -> PhoneUI.toast("Saved to Photos"));
                else export(f -> {
                    Theme.setWallpaper(f);
                    PhoneUI.toast("Wallpaper set");
                });
            });
        }
    }

    private static void canvasPreview(Canvas c, float x0, float y0, float side) {
        float cell = Math.max(1, (float) Math.floor(side / n)), s = cell * n;
        c.image(canvasTexture(), x0 + Math.round((side - s) / 2), y0 + Math.round((side - s) / 2), s, s, 2);
    }

    // ------------------------------------------------------------------ textures

    private static final net.minecraft.resources.Identifier CANVAS_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_canvas"),
            PALETTE_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_palette"),
            GRID16_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_grid16"),
            GRID32_ID = net.minecraft.resources.Identifier.fromNamespaceAndPath("p01t3rphone", "paint_grid32");
    private static net.minecraft.client.renderer.texture.DynamicTexture canvasTex;
    private static boolean paletteMade, gridsMade;

    private static int checker(int x, int y, int size) {
        int block = Math.max(1, size / 4);
        return ((x / block + y / block) % 2 == 1) ? 0xFFD4D4DA : 0xFFE8E8EC;
    }

    /** A texture with sharp (nearest) pixels, registered under {@code id}. */
    private static net.minecraft.client.renderer.texture.DynamicTexture make(net.minecraft.resources.Identifier id, int w, int h) {
        var img = new com.mojang.blaze3d.platform.NativeImage(w, h, false);
        var tex = new net.minecraft.client.renderer.texture.DynamicTexture(() -> "p01t3rphone " + id.getPath(), img) {
            {
                sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.NEAREST);
            }
        };
        Minecraft.getInstance().getTextureManager().register(id, tex);
        return tex;
    }

    private static net.minecraft.resources.Identifier canvasTexture() {
        if (canvasTex == null || texSize != n) {
            canvasTex = make(CANVAS_ID, n, n);   // registering again replaces (and frees) the old one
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

    private static net.minecraft.resources.Identifier paletteTexture() {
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
            for (int s : new int[]{16, 32}) {
                var t = make(s == 16 ? GRID16_ID : GRID32_ID, s, s);
                for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) t.getPixels().setPixel(x, y, (x + y) % 2 == 1 ? 0xFFD4D4DA : 0xFFE8E8EC);
                t.upload();
            }
        }
        return size == 16 ? GRID16_ID : GRID32_ID;
    }

    /** New picture: pick its size. */
    private static void sizes(Canvas c) {
        int W = PhoneUI.W;
        if (have) PhoneUI.backButton(c, "Paint", () -> picking = false);
        String t = "New Picture";
        if (have) c.text(PhoneUI.bold(t), Math.round((W - c.width(t)) / 2F), 18, Theme.txt, 1);
        else c.text(PhoneUI.bold(t), 6, 17, Theme.txt, 1);
        c.fill(0, 30, W, 31, Theme.line, 1);
        float tw = (W - 8 - 6) / 2F, y0 = 40;
        for (int i = 0; i < 2; i++) {
            int size = i == 0 ? 16 : 32;
            float x0 = 4 + i * (tw + 6);
            boolean hot = PhoneUI.hover(x0, y0, x0 + tw, y0 + tw + 14);
            if (hot) c.round(x0 - 2, y0 - 2, x0 + tw + 2, y0 + tw + 2, 2, Theme.accent, 1);
            // a little grid showing how fine it is
            float g = (float) Math.floor(tw / size) * size, gx = Math.round(x0 + (tw - g) / 2), gy = Math.round(y0 + (tw - g) / 2);
            c.fill(x0, y0, x0 + tw, y0 + tw, 0xFFE8E8EC, 2);
            c.image(gridTexture(size), gx, gy, g, g, 3);
            String l = size + " x " + size;
            c.text(l, Math.round(x0 + (tw - c.width(l)) / 2F), y0 + tw + 4, hot ? Theme.accent : Theme.txt);
            c.hit(x0 - 2, y0 - 2, x0 + tw + 2, y0 + tw + 14, p -> start(size));
        }
    }
}
