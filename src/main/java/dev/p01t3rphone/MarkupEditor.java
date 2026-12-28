package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Drawing on a photo: pen in 3 sizes and the 16 dye colours, an eraser that only rubs out your drawing, and undo.
 * Strokes are kept as lines (in 0..1 picture coordinates) so Save draws them again on the full size picture.
 * Save writes a copy next to the original ({@code name_edit.png}); the original is never changed.
 */
final class MarkupEditor {
    private static final Identifier TEX_ID = Identifier.fromNamespaceAndPath(Phone.ID, "markup");
    private static final int PREVIEW = 512;
    private static final float[] SIZES = {0.006F, 0.014F, 0.03F};   // pen width as a share of the long side

    private record Stroke(int color, float size, boolean erase, List<float[]> points) {
    }

    private static Path file;
    private static BufferedImage base;          // the picture at preview size
    private static BufferedImage ink;           // the drawing at preview size
    private static Platform.Dyn tex;
    private static final List<Stroke> strokes = new ArrayList<>();
    private static Stroke current;
    private static int color = 5, size = 1;
    private static boolean erase, dirty, loading, saving;

    private MarkupEditor() {
    }

    static boolean open() {
        return file != null;
    }

    /** Start drawing on a photo (it loads in the background). */
    static void start(Path photo) {
        close();
        file = photo;
        loading = true;
        Thread t = new Thread(() -> {
            BufferedImage b = null;
            try {
                BufferedImage full = ImageIO.read(photo.toFile());
                if (full != null) {
                    float k = Math.min(1F, PREVIEW / (float) Math.max(full.getWidth(), full.getHeight()));
                    int w = Math.max(1, Math.round(full.getWidth() * k)), h = Math.max(1, Math.round(full.getHeight() * k));
                    b = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = b.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.drawImage(full, 0, 0, w, h, null);
                    g.dispose();
                }
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't open {} for drawing: {}", photo, e.toString());
            }
            BufferedImage done = b;
            Minecraft.getInstance().execute(() -> {
                if (file != photo) return;
                loading = false;
                if (done == null) {
                    PhoneUI.toast("Couldn't open picture");
                    close();
                    return;
                }
                base = done;
                ink = new BufferedImage(done.getWidth(), done.getHeight(), BufferedImage.TYPE_INT_ARGB);
                dirty = true;
            });
        }, "p01t3rphone markup");
        t.setDaemon(true);
        t.start();
    }

    static void close() {
        file = null;
        base = ink = null;
        strokes.clear();
        current = null;
        erase = false;
        loading = saving = false;
        if (tex != null) {
            Platform.P.release(TEX_ID, tex);
            tex = null;
        }
    }

    // ------------------------------------------------------------------ drawing strokes

    private static void paint(Graphics2D g, Stroke s, int w, int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        float width = Math.max(1, s.size * Math.max(w, h));
        g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        if (s.erase) g.setComposite(AlphaComposite.Clear);
        else {
            g.setComposite(AlphaComposite.SrcOver);
            g.setColor(new Color(s.color, true));
        }
        Path2D.Float path = new Path2D.Float();
        float[] p0 = s.points.get(0);
        path.moveTo(p0[0] * w, p0[1] * h);
        if (s.points.size() == 1) path.lineTo(p0[0] * w + 0.01F, p0[1] * h);   // a dot
        for (int i = 1; i < s.points.size(); i++) path.lineTo(s.points.get(i)[0] * w, s.points.get(i)[1] * h);
        g.draw(path);
    }

    private static void redrawInk() {
        Graphics2D g = ink.createGraphics();
        g.setComposite(AlphaComposite.Clear);
        g.fillRect(0, 0, ink.getWidth(), ink.getHeight());
        for (Stroke s : strokes) paint(g, s, ink.getWidth(), ink.getHeight());
        if (current != null) paint(g, current, ink.getWidth(), ink.getHeight());
        g.dispose();
        dirty = true;
    }

    private static Identifier texture() {
        int w = base.getWidth(), h = base.getHeight();
        if (tex == null) {
            tex = Platform.P.dynamic(TEX_ID, "p01t3rphone markup", new NativeImage(w, h, false), Platform.Filter.DEFAULT);
            dirty = true;
        }
        if (dirty) {
            dirty = false;
            NativeImage img = tex.getPixels();
            int[] a = base.getRGB(0, 0, w, h, null, 0, w), b = ink.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < a.length; i++) {
                int o = b[i], al = o >>> 24;
                int px = a[i];
                if (al > 0) {   // ink over the picture
                    int r = ((o >> 16 & 255) * al + (px >> 16 & 255) * (255 - al)) / 255;
                    int gg = ((o >> 8 & 255) * al + (px >> 8 & 255) * (255 - al)) / 255;
                    int bb = ((o & 255) * al + (px & 255) * (255 - al)) / 255;
                    px = r << 16 | gg << 8 | bb;
                }
                img.setPixel(i % w, i / w, 0xFF000000 | px);
            }
            tex.upload();
        }
        return TEX_ID;
    }

    // ------------------------------------------------------------------ saving

    private static void save() {
        if (saving || file == null) return;
        if (strokes.isEmpty()) {
            PhoneUI.toast("Nothing drawn");
            return;
        }
        saving = true;
        Path src = file;
        List<Stroke> list = List.copyOf(strokes);
        Thread t = new Thread(() -> {
            Path out = null;
            try {
                BufferedImage full = ImageIO.read(src.toFile());
                BufferedImage img = new BufferedImage(full.getWidth(), full.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                g.drawImage(full, 0, 0, null);
                g.dispose();
                BufferedImage layer = new BufferedImage(full.getWidth(), full.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D lg = layer.createGraphics();
                for (Stroke s : list) paint(lg, s, layer.getWidth(), layer.getHeight());
                lg.dispose();
                g = img.createGraphics();
                g.drawImage(layer, 0, 0, null);
                g.dispose();
                String name = src.getFileName().toString();
                int dot = name.lastIndexOf('.');
                String stem = dot > 0 ? name.substring(0, dot) : name;
                out = src.resolveSibling(stem + "_edit.png");
                for (int i = 2; Files.exists(out); i++) out = src.resolveSibling(stem + "_edit" + i + ".png");
                ImageIO.write(img, "png", out.toFile());
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't save drawing on {}: {}", src, e.toString());
                out = null;
            }
            Path done = out;
            Minecraft.getInstance().execute(() -> {
                saving = false;
                if (done == null) {
                    PhoneUI.toast("Couldn't save");
                    return;
                }
                PhoneUI.toast("Saved to Photos");
                close();
                PhotosApp.showSaved(done);
            });
        }, "p01t3rphone markup save");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ screen

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        boolean land = W > H;
        c.fill(0, 0, W, H, 0xFF000000, 0);
        c.fill(0, 0, W, 31, 0xFF000000, 1);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        PhoneUI.backButton(c, "Cancel", MarkupEditor::close);
        String sv = saving ? "Saving..." : "Save";
        float sx = W - 6 - c.width(sv);
        boolean sh = PhoneUI.hover(sx - 3, 16, W, 29);
        c.text(PhoneUI.bold(sv), sx, 18, sh ? 0xFFFFFFFF : Theme.accent, 1);
        c.hit(sx - 3, 14, W, 30, p -> save());
        float toolsH = land ? 0 : 34, side = land ? 46 : 0;
        float top = 32, bottom = H - 4 - toolsH, left = 2, right = W - 2 - side;
        if (base == null) {
            String s = loading ? "Loading..." : "Couldn't open picture";
            c.text(s, (W - c.width(s)) / 2F, (top + bottom) / 2F - 4, 0xFF8C8C94);
        } else {
            float bw = right - left, bh = bottom - top;
            float k = Math.min(bw / base.getWidth(), bh / base.getHeight());
            float w = base.getWidth() * k, h = base.getHeight() * k;
            float x0 = left + (bw - w) / 2, y0 = top + (bh - h) / 2;
            c.exact(true);
            c.image(texture(), x0, y0, w, h, 2);
            c.exact(false);
            c.gesture(x0, y0, x0 + w, y0 + h, new Canvas.Gesture() {
                @Override
                public void press(float[] p) {
                    current = new Stroke(PaintApp.COLORS[color], SIZES[size], erase, new ArrayList<>());
                    current.points.add(new float[]{(p[0] - x0) / w, (p[1] - y0) / h});
                    redrawInk();
                }

                @Override
                public void move(float[] p) {
                    if (current == null) return;
                    float[] last = current.points.get(current.points.size() - 1);
                    float nx = Math.max(0, Math.min(1, (p[0] - x0) / w)), ny = Math.max(0, Math.min(1, (p[1] - y0) / h));
                    if (Math.abs(nx - last[0]) * w + Math.abs(ny - last[1]) * h < 0.5F) return;
                    current.points.add(new float[]{nx, ny});
                    redrawInk();
                }

                @Override
                public void release(float[] p) {
                    if (current == null) return;
                    strokes.add(current);
                    current = null;
                    redrawInk();
                }
            });
        }
        tools(c, land, W, H);
    }

    /** Pen sizes, eraser, undo, then the 16 colours (a strip under the picture, or a column beside it). */
    private static void tools(Canvas c, boolean land, int W, int H) {
        float x = land ? W - 46 : 4, y = land ? 34 : H - 36;
        int ui = 3;
        // sizes
        for (int i = 0; i < 3; i++) {
            float bx = x + i * 11, by = y;
            boolean on = !erase && size == i, hot = PhoneUI.hover(bx, by, bx + 10, by + 10);
            c.round(bx, by, bx + 10, by + 10, 2, on ? 0xFF4A4A50 : hot ? 0xFF333336 : 0xFF222224, ui);
            float r = 1 + i * 1.2F;   // a dot of the colour, from the palette texture (vertex colours flicker here)
            c.image(PaintApp.paletteTexture(), bx + 5 - r, by + 5 - r, bx + 5 + r, by + 5 + r, color / 16F, 0, (color + 1) / 16F, 1, ui + 1);
            int idx = i;
            c.hit(bx, by, bx + 10, by + 10, p -> {
                size = idx;
                erase = false;
            });
        }
        // eraser and undo
        float ex = land ? x : x + 36, ey = land ? y + 12 : y;
        String er = "Erase", un = "Undo";
        float ew = c.width(er) + 6, uw = c.width(un) + 6;
        boolean eh = PhoneUI.hover(ex, ey, ex + ew, ey + 10);
        c.round(ex, ey, ex + ew, ey + 10, 2, erase ? 0xFF4A4A50 : eh ? 0xFF333336 : 0xFF222224, ui);
        c.text(er, ex + 3, ey + 1, 0xFFFFFFFF);
        c.hit(ex, ey, ex + ew, ey + 10, p -> erase = !erase);
        float ux = land ? x : ex + ew + 3, uy = land ? ey + 12 : y;
        boolean can = !strokes.isEmpty(), uh = can && PhoneUI.hover(ux, uy, ux + uw, uy + 10);
        c.round(ux, uy, ux + uw, uy + 10, 2, uh ? 0xFF333336 : 0xFF222224, ui);
        c.text(un, ux + 3, uy + 1, can ? 0xFFFFFFFF : 0xFF6A6A70);
        c.hit(ux, uy, ux + uw, uy + 10, p -> {
            if (strokes.isEmpty()) return;
            strokes.remove(strokes.size() - 1);
            redrawInk();
        });
        // colours: 2 rows of 8 under the picture, or 4 rows of 4 beside it
        int per = land ? 4 : 8;
        float avail = land ? 42 : W - 8, cell = Math.min(11, avail / per);
        float cx0 = x, cy0 = land ? uy + 14 : y + 13;
        for (int i = 0; i < 16; i++) {
            float bx = cx0 + (i % per) * cell, by = cy0 + (i / per) * cell;
            boolean on = !erase && color == i;
            if (on) c.round(bx - 0.5F, by - 0.5F, bx + cell + 0.5F, by + cell + 0.5F, 1, 0xFFFFFFFF, ui);
            c.image(PaintApp.paletteTexture(), bx + 1, by + 1, bx + cell - 1, by + cell - 1, i / 16F, 0, (i + 1) / 16F, 1, ui + 1);   // colours from a texture, as in Paint
            if (on) c.fill(bx + cell / 2 - 1, by + cell / 2 - 1, bx + cell / 2 + 1, by + cell / 2 + 1, i == 0 || i == 7 ? 0xFF1D1D21 : 0xFFF9FFFE, ui + 2);
            int idx = i;
            c.hit(bx, by, bx + cell, by + cell, p -> {
                color = idx;
                erase = false;
            });
        }
    }
}
