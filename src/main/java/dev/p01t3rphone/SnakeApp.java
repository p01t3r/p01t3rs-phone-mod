package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Snake on a 16x16 board. Steer with the arrow keys or WASD (the keyboard is the game's while it's open, like
 * typing), by dragging across the board, or with the arrow buttons. Eat apples, don't hit yourself or the walls.
 */
final class SnakeApp {
    static final int N = 16;
    private static final long STEP_MS = 140;
    /** Holds the keyboard for the game (never typed into). */
    static final TextField KEYS = new TextField(false, 1);

    private enum State { READY, PLAYING, OVER }

    private static State state = State.READY;
    private static final Deque<int[]> body = new ArrayDeque<>();   // head first
    private static int dx = 1, dy = 0;          // moving
    private static final Deque<int[]> turns = new ArrayDeque<>();   // queued turns (two quick presses both count)
    private static int appleX, appleY, score;
    private static long lastStep;
    private static final Random RNG = new Random();
    private static int changes, uploaded = -1;

    private SnakeApp() {
    }

    static void reset() {
        PhoneUI.focus(KEYS);
    }

    /** Leaving the app (to the home screen or anywhere else) ends the game; next time starts fresh. */
    static void quit() {
        state = State.READY;
        body.clear();
        turns.clear();
        score = 0;
        changes++;
    }

    private static void start() {
        body.clear();
        body.add(new int[]{6, 8});
        body.add(new int[]{5, 8});
        body.add(new int[]{4, 8});
        dx = 1;
        dy = 0;
        turns.clear();
        score = 0;
        apple();
        state = State.PLAYING;
        lastStep = Util.getMillis();
        changes++;
    }

    private static void apple() {
        if (body.size() >= N * N) return;
        while (true) {
            int x = RNG.nextInt(N), y = RNG.nextInt(N);
            boolean free = true;
            for (int[] b : body) if (b[0] == x && b[1] == y) free = false;
            if (free) {
                appleX = x;
                appleY = y;
                return;
            }
        }
    }

    /** Turn (ignored if it's straight back into yourself). */
    private static void turn(int x, int y) {
        if (state != State.PLAYING) {
            start();
            return;
        }
        int[] last = turns.isEmpty() ? new int[]{dx, dy} : turns.peekLast();
        if (x == -last[0] && y == -last[1] || x == last[0] && y == last[1]) return;
        if (turns.size() < 3) turns.add(new int[]{x, y});
    }

    static void key(KeyEvent e) {
        int k = e.key();
        if (k == InputConstants.KEY_UP || k == InputConstants.KEY_W) turn(0, -1);
        else if (k == InputConstants.KEY_DOWN || k == InputConstants.KEY_S) turn(0, 1);
        else if (k == InputConstants.KEY_LEFT || k == InputConstants.KEY_A) turn(-1, 0);
        else if (k == InputConstants.KEY_RIGHT || k == InputConstants.KEY_D) turn(1, 0);
        else if ((k == InputConstants.KEY_SPACE || k == InputConstants.KEY_RETURN) && state != State.PLAYING) start();
    }

    private static void step() {
        int[] t = turns.poll();
        if (t != null) {
            dx = t[0];
            dy = t[1];
        }
        int[] head = body.peekFirst();
        int nx = head[0] + dx, ny = head[1] + dy;
        boolean eat = nx == appleX && ny == appleY;
        if (nx < 0 || ny < 0 || nx >= N || ny >= N) {
            over();
            return;
        }
        int i = 0, len = body.size();
        for (int[] b : body) {   // the tail moves out of the way unless you're growing
            if (b[0] == nx && b[1] == ny && (eat || i < len - 1)) {
                over();
                return;
            }
            i++;
        }
        body.addFirst(new int[]{nx, ny});
        if (eat) {
            score++;
            apple();
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.9F, 0.35F));
        } else {
            body.removeLast();
        }
        changes++;
    }

    private static void over() {
        state = State.OVER;
        if (score > PhoneConfig.snakeBest) {
            PhoneConfig.snakeBest = score;
            PhoneConfig.save();
        }
        changes++;
    }

    // ------------------------------------------------------------------ screen

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        if (state == State.PLAYING) {   // catch up on steps (only while the app is open)
            long now = Util.getMillis();
            int guard = 0;
            while (state == State.PLAYING && now - lastStep >= STEP_MS && guard++ < 5) {
                lastStep += STEP_MS;
                step();
            }
            if (now - lastStep > STEP_MS * 5) lastStep = now;
        }
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold("Snake"), 6, 17, Theme.txt, 1);   // an app: the home button leaves it
        String sc = score + "  Best " + PhoneConfig.snakeBest;
        c.text(sc, W - 5 - c.width(sc), 18, Theme.mut);
        c.fill(0, 30, W, 31, Theme.line, 1);

        boolean land = W > H;
        float pad = 14;   // the arrow buttons' size
        float room = land ? H - 38 : Math.min(W - 8, H - 34 - 6 - pad - 6);
        float cell = Math.max(1, (float) Math.floor(room / N)), side = cell * N;
        float bx = land ? 4 + Math.round((room - side) / 2F) : Math.round((W - side) / 2F), by = 34 + Math.round((room - side) / 2F);
        c.image(board(), bx, by, side, side, 2);
        if (state != State.PLAYING) {
            String a = state == State.READY ? "Tap to play" : "Game over", b = state == State.READY ? "Arrows / WASD" : "Score " + score;
            c.round(bx + side / 2 - 36, by + side / 2 - 12, bx + side / 2 + 36, by + side / 2 + 12, 2, 0xCC000000, 4);
            c.text(a, Math.round(bx + (side - c.width(a)) / 2), Math.round(by + side / 2 - 10), 0xFFFFFFFF);
            c.text(b, Math.round(bx + (side - c.width(b)) / 2), Math.round(by + side / 2 + 1), 0xFFB4B4BA);
        }
        // the board: tap to start, drag to steer; either way the keyboard is the game's again
        c.gesture(bx, by, bx + side, by + side, new Canvas.Gesture() {
            float sx, sy;
            boolean used;

            @Override
            public void press(float[] p) {
                PhoneUI.keepFocus();
                PhoneUI.focus(KEYS);
                sx = p[0];
                sy = p[1];
                used = false;
                if (state != State.PLAYING) {
                    start();
                    used = true;
                }
            }

            @Override
            public void move(float[] p) {
                float mx = p[0] - sx, my = p[1] - sy;
                if (Math.max(Math.abs(mx), Math.abs(my)) < cell * 1.5F) return;
                if (Math.abs(mx) > Math.abs(my)) turn(mx > 0 ? 1 : -1, 0);
                else turn(0, my > 0 ? 1 : -1);
                sx = p[0];
                sy = p[1];
                used = true;
            }
        });

        // arrow buttons: a row under the board, or a cross beside it
        if (land) {
            float cx = (4 + room + 6 + W) / 2F, cy = (34 + H) / 2F;
            arrow(c, cx - pad / 2, cy - pad * 1.5F - 2, pad, 0, -1);
            arrow(c, cx - pad * 1.5F - 2, cy - pad / 2, pad, -1, 0);
            arrow(c, cx + pad / 2 + 2, cy - pad / 2, pad, 1, 0);
            arrow(c, cx - pad / 2, cy + pad / 2 + 2, pad, 0, 1);
        } else {
            float y = by + side + 6, w = (side - 6) / 4;
            arrow(c, bx, y, w, -1, 0, pad);
            arrow(c, bx + (w + 2), y, w, 0, -1, pad);
            arrow(c, bx + (w + 2) * 2, y, w, 0, 1, pad);
            arrow(c, bx + (w + 2) * 3, y, w, 1, 0, pad);
        }
    }

    private static void arrow(Canvas c, float x, float y, float s, int ax, int ay) {
        arrow(c, x, y, s, ax, ay, s);
    }

    /** A button with a little triangle pointing (ax, ay). */
    private static void arrow(Canvas c, float x, float y, float w, int ax, int ay, float h) {
        boolean hot = PhoneUI.hover(x, y, x + w, y + h);
        c.round(x, y, x + w, y + h, 2, hot ? Theme.hover : Theme.card, 2);
        float cx = Math.round(x + w / 2), cy = Math.round(y + h / 2);
        for (int i = 0; i < 3; i++) {   // three rows of the triangle, 1, 3 and 5 wide
            float a = (ay != 0 ? ay : ax) < 0 ? -1 + i : 1 - i;   // tip first
            if (ay != 0) c.fill(cx - i, cy + a, cx + i + 1, cy + a + 1, Theme.txt, 3);
            else c.fill(cx + a, cy - i, cx + a + 1, cy + i + 1, Theme.txt, 3);
        }
        c.hit(x, y, x + w, y + h, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(KEYS);
            turn(ax, ay);
        });
    }

    // ------------------------------------------------------------------ the board as a 16x16 texture

    private static final Identifier BOARD_ID = Identifier.fromNamespaceAndPath("p01t3rphone", "snake_board");
    private static net.minecraft.client.renderer.texture.DynamicTexture boardTex;

    private static Identifier board() {
        if (boardTex == null) {
            var img = new com.mojang.blaze3d.platform.NativeImage(N, N, false);
            boardTex = new net.minecraft.client.renderer.texture.DynamicTexture(() -> "p01t3rphone snake", img) {
                {
                    sampler = com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.NEAREST);
                }
            };
            Minecraft.getInstance().getTextureManager().register(BOARD_ID, boardTex);
            uploaded = -1;
        }
        if (uploaded != changes) {
            var img = boardTex.getPixels();
            for (int y = 0; y < N; y++)
                for (int x = 0; x < N; x++) img.setPixel(x, y, (x + y) % 2 == 0 ? 0xFF2B3A22 : 0xFF263420);   // grass
            if (state != State.READY) img.setPixel(appleX, appleY, 0xFFB02E26);   // apple
            int i = 0;
            for (int[] b : body) img.setPixel(b[0], b[1], i++ == 0 ? 0xFFA6E34A : 0xFF80C71F);   // head a little brighter
            boardTex.upload();
            uploaded = changes;
        }
        return BOARD_ID;
    }
}
