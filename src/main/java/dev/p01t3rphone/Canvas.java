package dev.p01t3rphone;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;

/**
 * Draws the phone screen in "phone pixels" onto the held phone, the same way vanilla draws a map's contents:
 * flat quads with the text render type, layered by tiny z steps toward the viewer, text on top.
 * Everything is batched per texture and submitted in {@link #flush()}.
 */
final class Canvas {
    static final Identifier WHITE = Identifier.fromNamespaceAndPath("p01t3rphone", "textures/white.png");
    private static final int LIGHT = LightCoordsUtil.FULL_BRIGHT;   // the screen glows like a real one
    private static final float LAYER = -0.01F;

    /** A clickable area from the last drawn frame. {@code drag} gets every mouse move while the button is held. */
    /** What a press on an area does. {@code move} runs every frame while held; {@code release} gets null if the cursor left the phone. */
    interface Gesture {
        default void press(float[] p) {
        }

        default void move(float[] p) {
        }

        default void release(float[] p) {
        }
    }

    record Hit(float x0, float y0, float x1, float y1, Gesture gesture) {
        boolean contains(float x, float y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    private record Quad(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, float z, int top, int bottom) {
        boolean clear() {
            return (top >>> 24) < 255 || (bottom >>> 24) < 255;
        }
    }

    final int w, h;
    private final PoseStack pose;
    private final SubmitNodeCollector out;
    private final Font font = Minecraft.getInstance().font;
    private final Map<Identifier, List<Quad>> quads = new LinkedHashMap<>();
    private float clipTop, clipBottom;
    private final float bright = Math.max(0.3F, Math.min(1F, PhoneConfig.brightness / 100F));
    final List<Hit> hits;
    /** Right-click spots, as {@link #hits} but only a click. */
    final List<Hit> rightHits;

    Canvas(PoseStack pose, SubmitNodeCollector out, int w, int h) {
        this(pose, out, w, h, new ArrayList<>(), new ArrayList<>());
    }

    private Canvas(PoseStack pose, SubmitNodeCollector out, int w, int h, List<Hit> hits, List<Hit> rightHits) {
        this.hits = hits;
        this.rightHits = rightHits;
        this.pose = pose;
        this.out = out;
        this.w = w;
        this.h = h;
        noClip();
    }

    /** The furthest any clip reaches (the part of the screen this canvas may draw on at all). */
    private float outerTop = 0, outerBottom = Float.NaN;

    void clip(float top, float bottom) {
        clipTop = Math.max(outerTop, top);
        clipBottom = Math.min(Float.isNaN(outerBottom) ? h : outerBottom, bottom);
    }

    void noClip() {
        clipTop = outerTop;
        clipBottom = Float.isNaN(outerBottom) ? h : outerBottom;
    }

    /** Limits all drawing to rows top..bottom (for one screen sliding over another). */
    void outerClip(float top, float bottom) {
        outerTop = Math.max(0, top);
        outerBottom = Math.min(h, bottom);
        noClip();
    }

    /**
     * Another canvas in front of everything on this one, its text included (text sits in front of every layer
     * of its own canvas, so an overlay drawn with layers on the same canvas would have the app's words showing
     * through it). Its taps go in with this canvas's, on top. {@code depth}: higher is further in front. Call
     * flush() when done. Text is 0.13 in front of its canvas, so an overlay needs a depth of 0.7 or more to cover it.
     */
    Canvas overlay(float depth) {
        PoseStack p = new PoseStack();
        p.last().set(pose.last());
        p.translate(0, 0, -0.2F * depth);
        Canvas c = new Canvas(p, out, w, h, hits, rightHits);
        c.depth = this.depth + Math.max(1, Math.round(depth * 10));
        return c;
    }

    /** Another canvas drawn shrunk to {@code scale} with its top left at (x, y), a hair in front (an app opening). */
    Canvas scaled(float x, float y, float scale) {
        PoseStack p = new PoseStack();
        p.last().set(pose.last());
        p.translate(x, y, -0.005F);
        p.scale(scale, scale, 1);
        Canvas c = new Canvas(p, out, w, h);
        c.depth = depth;
        return c;
    }

    /** Another canvas whose (0, 0) is at x, y, turned {@code degrees} clockwise (call flush() when done). */
    Canvas rotated(float x, float y, float degrees) {
        PoseStack p = new PoseStack();
        p.last().set(pose.last());
        p.translate(x, y, -0.005F);
        p.rotateDegrees(com.mojang.math.Axis.ZP, degrees);
        Canvas c = new Canvas(p, out, w, h);
        c.depth = depth;
        return c;
    }

    /** Another canvas on the same screen, drawn {@code dy} lower, limited to its own rows top..bottom. */
    Canvas shifted(float dy, float top, float bottom) {
        PoseStack p = new PoseStack();
        p.last().set(pose.last());
        p.translate(0, dy, -0.005F);   // and a hair in front
        Canvas c = new Canvas(p, out, w, h);
        c.outerClip(top, bottom);
        c.depth = depth;
        return c;
    }

    // ------------------------------------------------------------------ shapes

    void fill(float x0, float y0, float x1, float y1, int argb, int layer) {
        gradient(x0, y0, x1, y1, argb, argb, layer);
    }

    private int depth;   // how far in front of the page this canvas is (an overlay): its see-through parts are drawn later
    private boolean exact;
    /** A hair further forward (less than a layer, 0.01): for things on one layer that can slide over each other. */
    float nudge;

    /** Snap to whole phone pixels, so pixel art and edges stay even (off while {@link #exact} drawing). */
    private float snap(float v) {
        return exact ? v : Math.round(v);
    }

    /** Draw at exact positions, without snapping (things sized in their own pixels, like app icons). */
    void exact(boolean on) {
        exact = on;
    }

    void gradient(float x0, float y0, float x1, float y1, int top, int bottom, int layer) {
        x0 = snap(x0);
        y0 = snap(y0);
        x1 = snap(x1);
        y1 = snap(y1);
        float cy0 = Math.max(y0, clipTop), cy1 = Math.min(y1, clipBottom);
        if (x1 <= x0 || cy1 <= cy0) return;
        int t = top, b = bottom;
        if (top != bottom && y1 > y0) {   // keep the gradient right when clipped
            t = lerp(top, bottom, (cy0 - y0) / (y1 - y0));
            b = lerp(top, bottom, (cy1 - y0) / (y1 - y0));
        }
        quads.computeIfAbsent(WHITE, k -> new ArrayList<>()).add(new Quad(x0, cy0, x1, cy1, 0, 0, 1, 1, LAYER * (layer + 1) - nudge, dim(t), dim(b)));
    }

    /** Rectangle with its corners cut off, r = 1 or 2 pixels: the pixel-art rounded look. */
    void round(float x0, float y0, float x1, float y1, int r, int argb, int layer) {
        if (r >= 2 && x1 - x0 >= 5 && y1 - y0 >= 5) {   // rounded_box_fill.png, corners kept, the rest stretched
            x0 = snap(x0);
            y0 = snap(y0);
            x1 = snap(x1);
            y1 = snap(y1);
            slice(Tex.ROUND_FILL, 16, 16, 0, 0, 16, 16, 2, 2, 2, 2, x0, y0, x1, y1, 1, argb, layer);
        } else {
            fill(x0 + 1, y0, x1 - 1, y1, argb, layer);
            fill(x0, y0 + 1, x0 + 1, y1 - 1, argb, layer);
            fill(x1 - 1, y0 + 1, x1, y1 - 1, argb, layer);
        }
    }

    /**
     * The app icon shape: a square with 3 pixels taken off each corner (the corner pixel and its two neighbours).
     * Rounded cards and rows use the same corner, so highlights line up with them.
     */
    void shape(float x, float y, float s, int argb, int layer) {
        shape(x, y, s, s / 16F, argb, layer);
    }

    /** Same shape with the corner steps {@code u} phone pixels big (one icon pixel). */
    void shape(float x, float y, float s, float u, int argb, int layer) {
        fill(x + 2 * u, y, x + s - 2 * u, y + u, argb, layer);
        fill(x + u, y + u, x + s - u, y + 2 * u, argb, layer);
        fill(x, y + 2 * u, x + s, y + s - 2 * u, argb, layer);
        fill(x + u, y + s - 2 * u, x + s - u, y + s - u, argb, layer);
        fill(x + 2 * u, y + s - u, x + s - 2 * u, y + s, argb, layer);
    }

    /** An image cut to the app icon shape (corner steps of one icon pixel = s/16). */
    void shapeImage(Identifier tex, float x, float y, float s, int layer) {
        float u = s / 16F;
        float[][] bands = {{0, u, 2 * u}, {u, 2 * u, u}, {2 * u, s - 2 * u, 0}, {s - 2 * u, s - u, u}, {s - u, s, 2 * u}};   // from, to, inset
        for (float[] b : bands) {
            float in = b[2];
            image(tex, x + in, y + b[0], x + s - in, y + b[1], in / s, b[0] / s, 1 - in / s, b[1] / s, layer);
        }
    }

    /** A highlight for one row of a rounded card: corners cut to match the card where the row meets its edge. */
    void rowFill(float x0, float y0, float x1, float y1, boolean roundTop, boolean roundBottom, int argb, int layer) {
        float top = y0, bottom = y1;
        if (roundTop) {
            fill(x0 + 2, y0, x1 - 2, y0 + 1, argb, layer);
            fill(x0 + 1, y0 + 1, x1 - 1, y0 + 2, argb, layer);
            top = y0 + 2;
        }
        if (roundBottom) {
            fill(x0 + 1, y1 - 2, x1 - 1, y1 - 1, argb, layer);
            fill(x0 + 2, y1 - 1, x1 - 2, y1, argb, layer);
            bottom = y1 - 2;
        }
        fill(x0, top, x1, bottom, argb, layer);
    }

    /** Fill that ignores the clip and may sit outside the screen (the home button below it). */
    void fillAnywhere(float x0, float y0, float x1, float y1, int argb, int layer) {
        float t = clipTop, b = clipBottom;
        clipTop = -1e6F;
        clipBottom = 1e6F;
        fill(x0, y0, x1, y1, argb, layer);
        clipTop = t;
        clipBottom = b;
    }

    /** 1px outline of a rounded rectangle. */
    /** rounded_box_outline.png: the ring, corners kept, edges stretched. */
    void outline(float x0, float y0, float x1, float y1, int argb, int layer) {
        if (x1 - x0 < 5 || y1 - y0 < 5) return;
        slice(Tex.ROUND_OUTLINE, 16, 16, 0, 0, 16, 16, 2, 2, 2, 2, snap(x0), snap(y0), snap(x1), snap(y1), 1, argb, layer);
    }

    /** Brightness setting: darkens everything on the screen like a real display. */
    private int dim(int argb) {
        if (bright >= 1F) return argb;
        int r = Math.round(((argb >> 16) & 255) * bright), g = Math.round(((argb >> 8) & 255) * bright), b = Math.round((argb & 255) * bright);
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }

    /** Pixel circle of the given diameter, top-left at (x, y). */
    void circle(float x, float y, int d, int argb, int layer) {
        float r = d / 2F;
        int start = 0;
        while (start < d) {
            float dy = start + 0.5F - r;
            int half = Math.round((float) Math.sqrt(Math.max(0, r * r - dy * dy)));
            int end = start + 1;
            while (end < d) {   // merge rows with the same width into one quad
                float dy2 = end + 0.5F - r;
                if (Math.round((float) Math.sqrt(Math.max(0, r * r - dy2 * dy2))) != half) break;
                end++;
            }
            fill(x + r - half, y + start, x + r + half, y + end, argb, layer);
            start = end;
        }
    }

    /** Area with its own press / hold / release handling (clipped to the current clip band). */
    void gesture(float x0, float y0, float x1, float y1, Gesture g) {
        float cy0 = Math.max(y0, clipTop), cy1 = Math.min(y1, clipBottom);
        if (x1 > x0 && cy1 > cy0) hits.add(new Hit(x0, cy0, x1, cy1, g));
    }

    /** A button: fires when the click is let go while still over it, like a real touch screen. */
    void hit(float x0, float y0, float x1, float y1, java.util.function.Consumer<float[]> click) {
        float cy0 = Math.max(y0, clipTop), cy1 = Math.min(y1, clipBottom);
        gesture(x0, y0, x1, y1, new Gesture() {
            @Override
            public void release(float[] p) {
                if (p != null && p[0] >= x0 && p[0] < x1 && p[1] >= cy0 && p[1] < cy1) click.accept(p);
            }
        });
    }

    /** Fires as soon as it's pressed (the text box). */
    void tap(float x0, float y0, float x1, float y1, java.util.function.Consumer<float[]> onPress) {
        gesture(x0, y0, x1, y1, new Gesture() {
            @Override
            public void press(float[] p) {
                onPress.accept(p);
            }
        });
    }

    /** Area that follows the mouse while held down (sliders). */
    void drag(float x0, float y0, float x1, float y1, java.util.function.Consumer<float[]> drag) {
        gesture(x0, y0, x1, y1, new Gesture() {
            @Override
            public void press(float[] p) {
                drag.accept(p);
            }

            @Override
            public void move(float[] p) {
                drag.accept(p);
            }
        });
    }

    /** The low-res unread dot: a 5x5 pixel circle. */
    /** A right-click on this box. */
    /** A right-button press that can be dragged (like {@link #gesture} for the left button). */
    void rightGesture(float x0, float y0, float x1, float y1, Gesture g) {
        rightHits.add(new Hit(x0, y0, x1, y1, g));
    }

    void rightClick(float x0, float y0, float x1, float y1, Runnable action) {
        rightHits.add(new Hit(x0, y0, x1, y1, new Gesture() {
            @Override
            public void press(float[] p) {
                action.run();
            }
        }));
    }

    void dot(float x, float y, int argb, int layer) {
        fill(x + 1, y, x + 4, y + 5, argb, layer);
        fill(x, y + 1, x + 5, y + 4, argb, layer);
    }

    void image(Identifier tex, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int layer) {
        image(tex, x0, y0, x1, y1, u0, v0, u1, v1, -1, layer);
    }

    /** Whole texture in a box. */
    void image(Identifier tex, float x0, float y0, float w, float h, int layer) {
        image(tex, x0, y0, x0 + w, y0 + h, 0, 0, 1, 1, -1, layer);
    }

    /** Whole texture in a box, multiplied by a colour (for the white accent masks). */
    void tinted(Identifier tex, float x0, float y0, float w, float h, int argb, int layer) {
        image(tex, x0, y0, x0 + w, y0 + h, 0, 0, 1, 1, argb, layer);
    }

    void image(Identifier tex, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int tint, int layer) {
        if (x1 <= x0 || y1 <= y0) return;
        float sx0 = snap(x0), sy0 = snap(y0), sx1 = snap(x1), sy1 = snap(y1);   // keep the texture lined up with the snapped box
        float du = (u1 - u0) / (x1 - x0), dv0 = (v1 - v0) / (y1 - y0);
        float uMin = Math.min(u0, u1), uMax = Math.max(u0, u1), vMin = Math.min(v0, v1), vMax = Math.max(v0, v1);
        u0 += (sx0 - x0) * du;
        u1 += (sx1 - x1) * du;
        v0 += (sy0 - y0) * dv0;
        v1 += (sy1 - y1) * dv0;
        // a hair inside the original area: never sample the texel next to it (no wrapped rows, no stray lines at edges)
        float iu = Math.abs(du) * 0.05F, iv = Math.abs(dv0) * 0.05F;
        u0 = clamp(u0, uMin + iu, uMax - iu);
        u1 = clamp(u1, uMin + iu, uMax - iu);
        v0 = clamp(v0, vMin + iv, vMax - iv);
        v1 = clamp(v1, vMin + iv, vMax - iv);
        x0 = sx0;
        y0 = sy0;
        x1 = sx1;
        y1 = sy1;
        float cy0 = Math.max(y0, clipTop), cy1 = Math.min(y1, clipBottom);
        if (x1 <= x0 || cy1 <= cy0) return;
        float dv = (v1 - v0) / (y1 - y0);
        quads.computeIfAbsent(tex, k -> new ArrayList<>()).add(new Quad(x0, cy0, x1, cy1, u0, v0 + (cy0 - y0) * dv, u1, v0 + (cy1 - y0) * dv,
                LAYER * (layer + 1) - nudge, dim(tint), dim(tint)));
    }

    private static float clamp(float v, float lo, float hi) {
        return lo > hi ? (lo + hi) / 2 : Math.max(lo, Math.min(hi, v));
    }

    /**
     * Stretches a texture region to a box, keeping its edges at their own size (four corners fixed, edges and
     * middle stretched). Region and borders in texels of a {@code tw} x {@code th} texture; {@code s} phone pixels per texel.
     * If the region has no middle row or column, the last one is stretched.
     */
    void slice(Identifier tex, int tw, int th, int sx0, int sy0, int sx1, int sy1, int l, int t, int r, int b,
               float x0, float y0, float x1, float y1, float s, int tint, int layer) {
        int[][] xs = segments(sx0, sx1, l, r), ys = segments(sy0, sy1, t, b);
        float[] px = {x0, x0 + l * s, x1 - r * s, x1}, py = {y0, y0 + t * s, y1 - b * s, y1};
        for (int row = 0; row < 3; row++) {
            if (py[row + 1] <= py[row] || ys[row][1] <= ys[row][0]) continue;
            for (int col = 0; col < 3; col++) {
                if (px[col + 1] <= px[col] || xs[col][1] <= xs[col][0]) continue;
                image(tex, px[col], py[row], px[col + 1], py[row + 1], xs[col][0] / (float) tw, ys[row][0] / (float) th,
                        xs[col][1] / (float) tw, ys[row][1] / (float) th, tint, layer);
            }
        }
    }

    /** Source texels of the low edge, middle and high edge along one axis. */
    private static int[][] segments(int a0, int a1, int lo, int hi) {
        int m0 = a0 + lo, m1 = a1 - hi;
        int[] mid = m1 > m0 ? new int[]{m0, m1} : hi > 0 ? new int[]{a1 - hi, a1 - hi + 1} : new int[]{m0 - 1, m0};
        return new int[][]{{a0, a0 + lo}, mid, {a1 - hi, a1}};
    }

    /** A player's face (with the hat layer) from their skin texture. */
    void face(Identifier skin, float x, float y, float size, int layer) {
        image(skin, x, y, x + size, y + size, 8 / 64F, 8 / 64F, 16 / 64F, 16 / 64F, layer);
        image(skin, x, y, x + size, y + size, 40 / 64F, 8 / 64F, 48 / 64F, 16 / 64F, layer + 1);
    }

    // ------------------------------------------------------------------ text

    int width(String s) {
        return font.width(s);
    }

    int width(FormattedCharSequence s) {
        return font.width(s);
    }

    void text(String s, float x, float y, int argb) {
        text(Component.literal(s).getVisualOrderText(), x, y, argb, 1);
    }

    /** Text at a whole-pixel scale; lines cut by the clip area are skipped rather than sliced. */
    void text(FormattedCharSequence s, float x, float y, int argb, float scale) {
        text(s, x, y, argb, scale, false);
    }

    /** As above, with the font's own drop shadow (drawn properly behind it, a text pixel down and right). */
    void text(FormattedCharSequence s, float x, float y, int argb, float scale, boolean shadow) {
        x = snap(x);
        y = snap(y);
        if (y < clipTop - 0.01F || y + 8 * scale > clipBottom + 0.01F) return;
        pose.pushPose();
        pose.translate(x, y, -0.03F);
        pose.scale(scale, scale, -1.0F);
        pose.translate(0.0F, 0.0F, 0.1F);
        out.order(1).submitText(pose, 0.0F, 0.0F, s, shadow, Font.DisplayMode.NORMAL, LIGHT, dim(argb), 0, 0);
        pose.popPose();
    }

    private static final Identifier ASCII = Identifier.withDefaultNamespace("textures/font/ascii.png");

    /**
     * Plain characters drawn as pictures from the game's font sheet, in with the buttons they're on instead of as text
     * (the calculator: single digits sometimes went missing as text). Same look and widths as {@link #text}.
     */
    void glyphs(String s, float x, float y, int argb, int scale, int layer) {
        for (char ch : s.toCharArray()) {
            if (ch == '\u2212') fill(x, y + 3 * scale, x + 5 * scale, y + 4 * scale, argb, layer);   // minus
            else if (ch == '\u00d7') {   // times
                for (int i = 0; i < 5; i++) {
                    fill(x + i * scale, y + (1 + i) * scale, x + (i + 1) * scale, y + (2 + i) * scale, argb, layer);
                    if (i != 2) fill(x + (4 - i) * scale, y + (1 + i) * scale, x + (5 - i) * scale, y + (2 + i) * scale, argb, layer);
                }
            } else {
                int cell = ch == '\u00f7' ? 0xF6 : ch;   // where the divide sign is on the sheet
                float u = cell % 16 / 16F, v = cell / 16 / 16F;
                image(ASCII, x, y, x + 8 * scale, y + 8 * scale, u, v, u + 1 / 16F, v + 1 / 16F, argb, layer);
            }
            x += font.width(String.valueOf(ch)) * scale;
        }
    }

    /** Fill drawn in front of the text (the text cursor). */
    void overText(float x0, float y0, float x1, float y1, int argb) {
        x0 = snap(x0);
        y0 = snap(y0);
        x1 = snap(x1);
        y1 = snap(y1);
        float cy0 = Math.max(y0, clipTop), cy1 = Math.min(y1, clipBottom);
        if (x1 <= x0 || cy1 <= cy0) return;
        quads.computeIfAbsent(WHITE, k -> new ArrayList<>()).add(new Quad(x0, cy0, x1, cy1, 0, 0, 1, 1, -0.16F, dim(argb), dim(argb)));
    }

    // ------------------------------------------------------------------ submit

    void flush() {
        // see-through quads go after everything solid and the text (furthest back first): drawn earlier they'd hide what's
        // behind them instead of tinting it. Overlays' ones after the canvas under them.
        Map<Identifier, List<Quad>> clear = new LinkedHashMap<>();
        List<Map.Entry<Identifier, Quad>> found = new ArrayList<>();
        for (Map.Entry<Identifier, List<Quad>> e : quads.entrySet())
            for (Quad q : e.getValue()) if (q.clear()) found.add(Map.entry(e.getKey(), q));
        if (!found.isEmpty()) {
            for (List<Quad> list : quads.values()) list.removeIf(Quad::clear);
            found.sort((a, b) -> Float.compare(b.getValue().z, a.getValue().z));
            for (Map.Entry<Identifier, Quad> e : found) clear.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue());
        }
        submit(quads, 0);
        submit(clear, 2 + depth);
        quads.clear();
    }

    private void submit(Map<Identifier, List<Quad>> quads, int order) {
        for (Map.Entry<Identifier, List<Quad>> e : quads.entrySet()) {
            List<Quad> list = List.copyOf(e.getValue());
            if (list.isEmpty()) continue;
            out.order(order).submitCustomGeometry(pose, RenderTypes.text(e.getKey()), (p, buf) -> {
                for (Quad q : list) {
                    buf.addVertex(p, q.x0, q.y1, q.z).setColor(q.bottom).setUv(q.u0, q.v1).setLight(LIGHT);
                    buf.addVertex(p, q.x1, q.y1, q.z).setColor(q.bottom).setUv(q.u1, q.v1).setLight(LIGHT);
                    buf.addVertex(p, q.x1, q.y0, q.z).setColor(q.top).setUv(q.u1, q.v0).setLight(LIGHT);
                    buf.addVertex(p, q.x0, q.y0, q.z).setColor(q.top).setUv(q.u0, q.v0).setLight(LIGHT);
                }
            });
        }
    }

    static int lerp(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int r = 0;
        for (int s = 0; s < 32; s += 8) {
            int ca = (a >>> s) & 255, cb = (b >>> s) & 255;
            r |= Math.round(ca + (cb - ca) * t) << s;
        }
        return r;
    }
}
