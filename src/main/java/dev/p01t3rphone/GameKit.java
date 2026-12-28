package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * What the phone's games share: the keyboard (theirs while the game is open, like typing; Esc gives it back),
 * a pixel screen drawn as one texture, best scores, and a frame timer.
 */
final class GameKit {
    /** Holds the keyboard for the open game (never typed into). */
    static final TextField KEYS = new TextField(false, 1);

    private GameKit() {
    }

    static boolean isGame(PhoneUI.Page p) {
        return switch (p) {
            case SNAKE, TETRIS, FLAPPY, PONG, CROSSY, CRAFTMINE -> true;
            default -> false;
        };
    }

    /** A key for the open game. */
    static void key(KeyEvent e) {
        switch (PhoneUI.page) {
            case SNAKE -> SnakeApp.key(e);
            case TETRIS -> TetrisApp.key(e);
            case FLAPPY -> FlappyApp.key(e);
            case PONG -> PongApp.key(e);
            case CROSSY -> CrossyApp.key(e);
            case CRAFTMINE -> CraftMineApp.key(e);
            default -> {
            }
        }
    }

    /** Opening a game: it gets the keyboard. */
    static void opened(PhoneUI.Page p) {
        PhoneUI.focus(KEYS);
        if (p == PhoneUI.Page.CRAFTMINE) CraftMineApp.opened();   // straight into it: the mouse looks around
    }

    /** Leaving a game ends it; next time starts fresh. */
    static void left(PhoneUI.Page p) {
        switch (p) {
            case SNAKE -> SnakeApp.quit();
            case TETRIS -> TetrisApp.quit();
            case FLAPPY -> FlappyApp.quit();
            case PONG -> PongApp.quit();
            case CROSSY -> CrossyApp.quit();
            case CRAFTMINE -> CraftMineApp.quit();
            default -> {
            }
        }
    }

    /** Is a key held down right now (for smooth movement)? Only while the game has the keyboard. */
    static boolean down(int... keys) {
        if (PhoneUI.field != KEYS) return false;
        for (int k : keys) if (InputConstants.isKeyDown(k)) return true;
        return false;
    }

    static boolean up(KeyEvent e) {
        return e.key() == InputConstants.KEY_UP || e.key() == InputConstants.KEY_W;
    }

    static boolean downKey(KeyEvent e) {
        return e.key() == InputConstants.KEY_DOWN || e.key() == InputConstants.KEY_S;
    }

    static boolean left(KeyEvent e) {
        return e.key() == InputConstants.KEY_LEFT || e.key() == InputConstants.KEY_A;
    }

    static boolean right(KeyEvent e) {
        return e.key() == InputConstants.KEY_RIGHT || e.key() == InputConstants.KEY_D;
    }

    static boolean action(KeyEvent e) {
        return e.key() == InputConstants.KEY_SPACE || e.key() == InputConstants.KEY_RETURN;
    }

    static int best(String game) {
        return PhoneConfig.bests.getOrDefault(game, 0);
    }

    /** Saves {@code score} if it's a new best; true if it was. */
    static boolean record(String game, int score) {
        if (score <= best(game)) return false;
        PhoneConfig.bests.put(game, score);
        PhoneConfig.save();
        return true;
    }

    /** Seconds since the last call for this game (at most 1/20 s, so a pause doesn't jump ahead). */
    static final class Clock {
        private long last;

        float tick() {
            long now = Util.getNanos();
            float dt = last == 0 ? 0 : Math.min(0.05F, (now - last) / 1e9F);
            last = now;
            return dt;
        }

        void reset() {
            last = 0;
        }
    }

    /** A small pixel screen: draw into {@link #img}, then {@link #upload} and {@link #draw}. */
    static final class Screen {
        final int w, h;
        private final Identifier id;
        private Platform.Dyn tex;

        Screen(String name, int w, int h) {
            this.w = w;
            this.h = h;
            this.id = Identifier.fromNamespaceAndPath("p01t3rphone", "game_" + name);
        }

        NativeImage img() {
            if (tex == null) {
                tex = Platform.P.dynamic(id, "p01t3rphone " + id.getPath(), new NativeImage(w, h, false), Platform.Filter.NEAREST);
            }
            return tex.getPixels();
        }

        void clear(int argb) {
            img().fillRect(0, 0, w, h, argb);
        }

        void rect(int x, int y, int rw, int rh, int argb) {
            int x0 = Math.max(0, x), y0 = Math.max(0, y), x1 = Math.min(w, x + rw), y1 = Math.min(h, y + rh);
            if (x1 > x0 && y1 > y0) img().fillRect(x0, y0, x1 - x0, y1 - y0, argb);
        }

        void dot(int x, int y, int argb) {
            if (x >= 0 && y >= 0 && x < w && y < h) img().setPixel(x, y, argb);
        }

        /** A sprite from strings: each character a pixel, looked up in {@code colors} ('.' is empty). */
        void sprite(int x, int y, String[] rows, java.util.Map<Character, Integer> colors) {
            for (int r = 0; r < rows.length; r++)
                for (int c = 0; c < rows[r].length(); c++) {
                    Integer col = colors.get(rows[r].charAt(c));
                    if (col != null) dot(x + c, y + r, col);
                }
        }

        /** A see-through rectangle: {@code argb}'s alpha mixes it over what's there. */
        void blend(int x, int y, int rw, int rh, int argb) {
            int a = argb >>> 24;
            if (a == 0) return;
            if (a == 255) {
                rect(x, y, rw, rh, argb);
                return;
            }
            NativeImage im = img();
            int x0 = Math.max(0, x), y0 = Math.max(0, y), x1 = Math.min(w, x + rw), y1 = Math.min(h, y + rh);
            for (int yy = y0; yy < y1; yy++)
                for (int xx = x0; xx < x1; xx++) im.setPixel(xx, yy, mix(im.getPixel(xx, yy), argb | 0xFF000000, a / 255F));
        }

        /** A sprite turned by {@code degrees} about its middle, which goes at (cx, cy); flipped sideways if asked. */
        void spriteTurned(float cx, float cy, String[] rows, java.util.Map<Character, Integer> colors, float degrees, boolean flip) {
            int sh = rows.length, sw = 0;
            for (String r : rows) sw = Math.max(sw, r.length());
            double a = Math.toRadians(degrees), cos = Math.cos(a), sin = Math.sin(a);
            int reach = (int) Math.ceil(Math.hypot(sw, sh) / 2) + 1;
            int ox = Math.round(cx), oy = Math.round(cy);
            for (int dy = -reach; dy <= reach; dy++)
                for (int dx = -reach; dx <= reach; dx++) {
                    // back from the screen pixel to the sprite pixel it shows
                    double sx = cos * (dx + 0.5) + sin * (dy + 0.5) + sw / 2.0, sy = -sin * (dx + 0.5) + cos * (dy + 0.5) + sh / 2.0;
                    int ix = (int) Math.floor(sx), iy = (int) Math.floor(sy);
                    if (ix < 0 || iy < 0 || iy >= sh || ix >= rows[iy].length()) continue;
                    Integer col = colors.get(rows[iy].charAt(flip ? sw - 1 - ix : ix));
                    if (col != null) dot(ox + dx, oy + dy, col);
                }
        }

        void upload() {
            img();
            tex.upload();
        }

        /** Drawn as large as whole-pixel scaling allows inside the box; returns where it went (x, y, scale). */
        float[] draw(Canvas c, float bx, float by, float bw, float bh, int layer) {
            float s = Math.min(bw / w, bh / h);
            if (s >= 2) s = (float) Math.floor(s);   // whole pixels when there's room for it
            float x = Math.round(bx + (bw - w * s) / 2), y = Math.round(by + (bh - h * s) / 2);
            img();
            c.image(id, x, y, w * s, h * s, layer);
            return new float[]{x, y, s};
        }
    }

    static int mix(int from, int to, float t) {
        t = Math.max(0, Math.min(1, t));
        int r = Math.round(((from >> 16) & 255) + (((to >> 16) & 255) - ((from >> 16) & 255)) * t);
        int g = Math.round(((from >> 8) & 255) + (((to >> 8) & 255) - ((from >> 8) & 255)) * t);
        int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    static int alpha(int rgb, float a) {
        return Math.round(Math.max(0, Math.min(1, a)) * 255) << 24 | (rgb & 0xFFFFFF);
    }

    /** Easing: overshoots a little, then settles (for things that pop in). */
    static float popIn(float t) {
        t = Math.max(0, Math.min(1, t));
        float c = 1.7F;
        return 1 + (c + 1) * (float) Math.pow(t - 1, 3) + c * (float) Math.pow(t - 1, 2);
    }

    /**
     * Effects for a game screen: pixel particles (sparks, feathers, splashes), words that pop up and float away,
     * and a little shake. Particles live in the game's pixels; words are drawn on top in the phone's text.
     */
    static final class Fx {
        private static final class Part {
            float x, y, vx, vy, life, max, gravity, drag;
            int color, size;
            boolean raw;   // already in the screen's own pixels (not turned with a sideways court)
        }

        private record Pop(String text, float x, float y, float max, int color, float scale, float[] t) {
        }

        private final java.util.List<Part> parts = new java.util.ArrayList<>();
        private final java.util.List<Pop> pops = new java.util.ArrayList<>();
        private final java.util.Random rng = new java.util.Random();
        private float shake, shakeX, shakeY;

        /** {@code n} particles from (x, y), flying out up to {@code speed} pixels a second. */
        void burst(float x, float y, int n, float speed, float gravity, float life, int... colors) {
            for (int i = 0; i < n; i++) {
                Part p = new Part();
                double a = rng.nextDouble() * Math.PI * 2;
                float v = speed * (0.3F + rng.nextFloat() * 0.7F);
                p.x = x;
                p.y = y;
                p.vx = (float) Math.cos(a) * v;
                p.vy = (float) Math.sin(a) * v;
                p.max = p.life = life * (0.6F + rng.nextFloat() * 0.6F);
                p.gravity = gravity;
                p.drag = 1.5F;
                p.color = colors[rng.nextInt(colors.length)];
                p.size = rng.nextInt(4) == 0 ? 2 : 1;
                parts.add(p);
            }
        }

        /** One particle going a set way. */
        void spark(float x, float y, float vx, float vy, float gravity, float life, int color, int size) {
            Part p = new Part();
            p.x = x;
            p.y = y;
            p.vx = vx;
            p.vy = vy;
            p.max = p.life = life;
            p.gravity = gravity;
            p.color = color;
            p.size = size;
            parts.add(p);
        }

        /** A particle in the screen's own pixels, even when the game is drawn turned (confetti that falls down). */
        void rawSpark(float x, float y, float vx, float vy, float gravity, float life, int color) {
            spark(x, y, vx, vy, gravity, life, color, 1);
            parts.get(parts.size() - 1).raw = true;
        }

        /** Words at (x, y) in game pixels that pop in, rise and fade. */
        void pop(String text, float x, float y, int color, float scale, float seconds) {
            pops.add(new Pop(text, x, y, seconds, color, scale, new float[]{0}));
        }

        void shake(float pixels) {
            shake = Math.max(shake, pixels);
        }

        void update(float dt) {
            for (int i = parts.size() - 1; i >= 0; i--) {
                Part p = parts.get(i);
                p.life -= dt;
                if (p.life <= 0) {
                    parts.remove(i);
                    continue;
                }
                p.vy += p.gravity * dt;
                float k = Math.max(0, 1 - p.drag * dt);
                p.vx *= k;
                p.vy *= k;
                p.x += p.vx * dt;
                p.y += p.vy * dt;
            }
            for (int i = pops.size() - 1; i >= 0; i--) {
                Pop p = pops.get(i);
                p.t[0] += dt;
                if (p.t[0] >= p.max) pops.remove(i);
            }
            shake = Math.max(0, shake - dt * 18);
            shakeX = shake > 0 ? (rng.nextFloat() * 2 - 1) * shake : 0;
            shakeY = shake > 0 ? (rng.nextFloat() * 2 - 1) * shake : 0;
        }

        /** Particles into the game's pixels (call before uploading). */
        void draw(Screen s) {
            for (Part p : parts) s.blend(Math.round(p.x - p.size / 2F), Math.round(p.y - p.size / 2F), p.size, p.size, alpha(p.color, Math.min(1, p.life / p.max * 1.6F)));
        }

        /** Particles of a game laid out upright but drawn turned (Pong sideways): (x, y) goes to (y, width - x). */
        void drawTurned(Screen s, int uprightWidth) {
            for (Part p : parts) {
                int a = Math.round(p.x - p.size / 2F), b = Math.round(p.y - p.size / 2F), col = alpha(p.color, Math.min(1, p.life / p.max * 1.6F));
                if (p.raw) s.blend(a, b, p.size, p.size, col);
                else s.blend(b, uprightWidth - a - p.size, p.size, p.size, col);
            }
        }

        /** The words, over the game drawn at {@code at} (x, y, scale from {@link Screen#draw}). */
        void drawText(Canvas c, float[] at) {
            for (Pop p : pops) {
                float t = p.t[0] / p.max;
                float grow = popIn(Math.min(1, p.t[0] / 0.18F));
                float sc = Math.max(0.5F, p.scale * grow);
                float rise = t * 10;
                float x = at[0] + p.x * at[2] - c.width(p.text) * sc / 2, y = at[1] + (p.y - rise) * at[2] - 4 * sc;
                int a = Math.round(255 * Math.min(1, (1 - t) * 2.5F));
                if (a < 8) continue;
                c.text(PhoneUI.bold(p.text), Math.round(x + 1), Math.round(y + 1), (a << 24) | 0x101010, sc);   // shadow
                c.text(PhoneUI.bold(p.text), Math.round(x), Math.round(y), (a << 24) | (p.color & 0xFFFFFF), sc);
            }
        }

        float dx() {
            return shakeX;
        }

        float dy() {
            return shakeY;
        }

        void clear() {
            parts.clear();
            pops.clear();
            shake = 0;
        }
    }

    /** Title on the left, score on the right, and the line under them. */
    static void header(Canvas c, String title, String score) {
        int W = PhoneUI.W;
        c.fill(0, 0, W, PhoneUI.H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold(title), 6, 17, Theme.txt, 1);
        c.text(score, W - 5 - c.width(score), 18, Theme.mut);
        c.fill(0, 30, W, 31, Theme.line, 1);
    }

    /** A dark box over the game with two lines ("Tap to play", "Best 12"). */
    static void overlay(Canvas c, float x, float y, float w, float h, String a, String b) {
        float cy = Math.round(y + h / 2);
        banner(c, cy, a, b, 1, 1);
        bannerFrame = frame;   // remembered, so it can shrink away once the game starts
        bannerY = cy;
        bannerA = a;
        bannerB = b;
        bannerPage = PhoneUI.page;
        shrinkAt = 0;
    }

    private static int frame, bannerFrame = -10;
    private static float bannerY;
    private static String bannerA = "", bannerB = "";
    private static PhoneUI.Page bannerPage;
    private static long shrinkAt;

    /** A see-through band right across the screen with the words in it; {@code width} 0..1 of the screen, from the middle. */
    private static void banner(Canvas c, float cy, String a, String b, float width, float textAlpha) {
        int W = PhoneUI.W;
        boolean one = b.isEmpty();
        float half = one ? 8 : 13, bw = W * width, x0 = (W - bw) / 2, x1 = x0 + bw;
        if (bw < 1) return;
        c.fill(x0, cy - half, x1, cy + half, 0xB0101014, 4);
        c.fill(x0, cy - half, x1, cy - half + 1, 0x40FFFFFF, 5);   // a faint line along the top and bottom
        c.fill(x0, cy + half - 1, x1, cy + half, 0x40FFFFFF, 5);
        int ta = Math.round(255 * textAlpha);
        if (ta < 8) return;
        float ty = one ? cy - 4 : cy - 10;
        c.text(a, Math.round(W / 2F - c.width(a) / 2F), Math.round(ty), ta << 24 | 0xFFFFFF);
        if (!one) c.text(b, Math.round(W / 2F - c.width(b) / 2F), Math.round(cy + 1), ta << 24 | 0xB4B4BA);
    }

    /** After a game draws: if its banner was there last frame and isn't now, it shrinks to the middle and goes. */
    static void afterDraw(Canvas c) {
        long now = Util.getMillis();
        if (bannerPage != PhoneUI.page) shrinkAt = 0;
        else if (bannerFrame == frame - 1) shrinkAt = now;   // the game just started
        if (shrinkAt > 0) {
            float t = (now - shrinkAt) / 180F;
            if (t >= 1) shrinkAt = 0;
            else banner(c, bannerY, bannerA, bannerB, (1 - t) * (1 - t), Math.max(0, 1 - t * 3));
        }
        frame++;
    }

    /** A button with a small triangle pointing (ax, ay), or a label. */
    static void button(Canvas c, float x, float y, float w, float h, int ax, int ay, String label, Runnable action) {
        boolean hot = PhoneUI.hover(x, y, x + w, y + h);
        c.round(x, y, x + w, y + h, 2, hot ? Theme.hover : Theme.card, 2);
        float cx = Math.round(x + w / 2), cy = Math.round(y + h / 2);
        if (label != null) c.text(label, Math.round(cx - c.width(label) / 2F), cy - 4, Theme.txt);
        else for (int i = 0; i < 3; i++) {
            float a = (ay != 0 ? ay : ax) < 0 ? -1 + i : 1 - i;
            if (ay != 0) c.fill(cx - i, cy + a, cx + i + 1, cy + a + 1, Theme.txt, 3);
            else c.fill(cx + a, cy - i, cx + a + 1, cy + i + 1, Theme.txt, 3);
        }
        c.hit(x, y, x + w, y + h, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(KEYS);
            action.run();
        });
    }

    /** Clicking the game area gives it the keyboard back (after Esc). */
    static void grab(Canvas c, float x0, float y0, float x1, float y1, Runnable tap) {
        c.hit(x0, y0, x1, y1, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(KEYS);
            if (tap != null) tap.run();
        });
    }
}
