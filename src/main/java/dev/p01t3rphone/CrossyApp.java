package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.input.KeyEvent;

/**
 * Crossy Road: hop forward (up / W / a tap) across grass, roads full of minecarts and rivers of logs.
 * Trees block the way, carts flatten you, water drowns you unless you're on a log. Score = how far you got.
 */
final class CrossyApp {
    private static final int COLS = 9, VIEW = 12, T = 8;   // tiles across, rows shown, pixels per tile

    private enum Kind { GRASS, ROAD, RIVER }

    private record Lane(Kind kind, float speed, boolean[] trees, List<float[]> things) {
    }   // things: x (tiles), length (tiles)

    private enum State { READY, PLAYING, OVER }

    private static State state = State.READY;
    private static final List<Lane> lanes = new ArrayList<>();   // index = row (0 = start)
    private static float px;          // column (a float while riding a log)
    private static int py, best, hopDir;
    private static float hop, cam;    // hop animation 0..1, camera row
    private static String deathBy;
    private static final Random RNG = new Random();
    private static final GameKit.Clock clock = new GameKit.Clock();
    private static final GameKit.Screen screen = new GameKit.Screen("crossy", COLS * T, VIEW * T);
    private static final String[] CHICKEN = {
            "..rr..",
            ".wwww.",
            ".wkwko",
            "wwwwww",
            ".wwww.",
            "..o.o."};
    private static final String[] CHICKEN_SQUASH = {   // just landed
            "..rr..",
            "wwkwko",
            "wwwwww",
            ".wwww.",
            "..o.o."};
    private static final String[] CHICKEN_FLAT = {   // flattened by a minecart
            ".rwwwwr.",
            "wwwkwwwo",
            "o.wwww.o"};
    private static final Map<Character, Integer> CHICKEN_COLORS = Map.of('w', 0xFFF9FFFE, 'r', 0xFFB02E26, 'k', 0xFF1D1D21, 'o', 0xFFF9801D);
    private static final GameKit.Fx fx = new GameKit.Fx();
    private static int face = 1;           // facing right (1) or left (-1)
    private static float landT, deadT, time, splashX, splashY, splashT;

    private CrossyApp() {
    }

    static void quit() {
        state = State.READY;
        lanes.clear();
        px = COLS / 2;
        py = best = 0;
        cam = 0;
        hop = 1;
        clock.reset();
        fx.clear();
        deadT = landT = splashT = 0;
        face = 1;
        ensure(VIEW + 4);
    }

    private static Lane lane(int row) {
        ensure(row + 1);
        return lanes.get(row);
    }

    private static void ensure(int rows) {
        while (lanes.size() < rows) {
            int row = lanes.size();
            Kind k;
            if (row < 3) k = Kind.GRASS;
            else {
                int r = RNG.nextInt(10);
                k = r < 4 ? Kind.GRASS : r < 8 ? Kind.ROAD : Kind.RIVER;
                if (k == Kind.RIVER && lanes.get(row - 1).kind == Kind.RIVER && RNG.nextBoolean()) k = Kind.GRASS;
            }
            boolean[] trees = new boolean[COLS];
            List<float[]> things = new ArrayList<>();
            float speed = 0;
            float difficulty = Math.min(1, row / 120F);
            switch (k) {
                case GRASS -> {
                    if (row >= 3) for (int c = 0; c < COLS; c++) trees[c] = RNG.nextInt(100) < 18 && c != COLS / 2;
                }
                case ROAD -> {
                    speed = (1.2F + RNG.nextFloat() * 1.6F + difficulty * 2) * (RNG.nextBoolean() ? 1 : -1);
                    int n = 1 + RNG.nextInt(2);
                    for (int i = 0; i < n; i++) things.add(new float[]{RNG.nextFloat() * (COLS + 4) - 2, 1.5F});
                }
                case RIVER -> {
                    speed = (0.8F + RNG.nextFloat() * 1.2F + difficulty) * (RNG.nextBoolean() ? 1 : -1);
                    float x = RNG.nextFloat() * 3;
                    while (x < COLS + 4) {
                        float len = 2 + RNG.nextInt(3);
                        things.add(new float[]{x - 2, len});
                        x += len + 1.5F + RNG.nextFloat() * 2;
                    }
                }
            }
            lanes.add(new Lane(k, speed, trees, things));
        }
    }

    private static void move(int dx, int dy) {
        if (state == State.OVER) {
            if (deadT > 0.8F) quit();
            return;
        }
        if (state == State.READY) state = State.PLAYING;
        if (hop < 1) return;   // still in the air
        int nx = Math.round(px) + dx, ny = py + dy;
        if (nx < 0 || nx >= COLS || ny < 0) return;
        Lane l = lane(ny);
        if (l.kind == Kind.GRASS && l.trees[nx]) return;   // a tree's in the way
        px = lane(py).kind == Kind.RIVER && dy == 0 ? px + dx : nx;
        py = ny;
        hop = 0;
        hopDir = dy;
        if (dx != 0) face = dx;
        if (py > best) {
            best = py;
            if (best % 10 == 0) fx.pop(String.valueOf(best), px * T + T / 2F, VIEW * T - (py - cam + 1) * T - 4, 0xFFFED83D, 1.2F, 1.2F);
        }
    }

    static void key(KeyEvent e) {
        if (GameKit.up(e) || GameKit.action(e)) move(0, 1);
        else if (GameKit.downKey(e)) move(0, -1);
        else if (GameKit.left(e)) move(-1, 0);
        else if (GameKit.right(e)) move(1, 0);
    }

    private static void die(String why) {
        if (state != State.PLAYING) return;
        state = State.OVER;
        deathBy = why;
        deadT = 0;
        hop = 1;
        float cx = px * T + T / 2F, cy = VIEW * T - (py - cam + 1) * T + T / 2F;
        if (why.startsWith("Hit")) {   // feathers everywhere
            fx.burst(cx, cy, 16, 45, 40, 0.9F, 0xFFF9FFFE, 0xFFF9FFFE, 0xFFB02E26);
            fx.shake(3);
        } else {   // a splash
            splashX = cx;
            splashY = cy;
            splashT = 0.0001F;
            for (int i = 0; i < 14; i++)
                fx.spark(cx, cy, (float) (Math.random() * 40 - 20), -20 - (float) Math.random() * 35, 120, 0.7F, i % 3 == 0 ? 0xFFFFFFFF : 0xFF8FB8F5, 1);
            fx.shake(1.5F);
        }
        if (GameKit.record("crossy", best) && best > 0) fx.pop("New best!", COLS * T / 2F, VIEW * T / 2F - 20, 0xFFFED83D, 1.1F, 2.5F);
    }

    private static void update(float dt) {
        if (hop < 1 && hop + dt * 7 >= 1) {   // touching down: a squash and a little dust
            landT = 0.09F;
            Lane l = lane(py);
            int dust = l.kind == Kind.ROAD ? 0xFF8C8C94 : l.kind == Kind.RIVER ? 0xFFB08A5E : 0xFF9AD93A;
            float cx = px * T + T / 2F, cy = VIEW * T - (py - cam + 1) * T + T - 1;
            for (int i = 0; i < 4; i++) fx.spark(cx, cy, (i < 2 ? -1 : 1) * (8 + (float) Math.random() * 10), -4 - (float) Math.random() * 6, 30, 0.3F, dust, 1);
        }
        hop = Math.min(1, hop + dt * 7);
        for (int r = Math.max(0, py - 3); r < py + VIEW; r++) {   // move the carts and logs near you
            Lane l = lane(r);
            for (float[] t : l.things) {
                t[0] += l.speed * dt;
                if (l.speed > 0 && t[0] > COLS + 2) t[0] -= COLS + 4 + t[1];
                if (l.speed < 0 && t[0] + t[1] < -2) t[0] += COLS + 4 + t[1];
            }
        }
        Lane here = lane(py);
        if (hop >= 1) {
            if (here.kind == Kind.ROAD) {
                for (float[] t : here.things) if (px + 0.5F > t[0] - 0.1F && px + 0.5F < t[0] + t[1] + 0.1F) die("Hit by a minecart");
            } else if (here.kind == Kind.RIVER) {
                float[] on = null;
                for (float[] t : here.things) if (px + 0.5F > t[0] && px + 0.5F < t[0] + t[1]) on = t;
                if (on == null) die("Fell in the water");
                else {
                    px += here.speed * dt;   // riding the log
                    if (px < -0.4F || px > COLS - 0.6F) die("Drifted away");
                }
            }
        } else if (here.kind == Kind.ROAD) {
            for (float[] t : here.things) if (px + 0.5F > t[0] - 0.1F && px + 0.5F < t[0] + t[1] + 0.1F) die("Hit by a minecart");
        }
        float target = Math.max(0, py - 2);
        cam += (target - cam) * Math.min(1, dt * 6);
    }

    private static void paint() {
        screen.clear(0xFF2B3A22);
        int H = VIEW * T;
        int first = (int) Math.floor(cam);
        for (int r = first; r < first + VIEW + 1; r++) {
            Lane l = lane(r);
            int y = Math.round(H - (r - cam + 1) * T);
            switch (l.kind) {
                case GRASS -> {
                    screen.rect(0, y, COLS * T, T, r % 2 == 0 ? 0xFF6FA83A : 0xFF65A034);
                    for (int c = 0; c < COLS; c++) {
                        int h = (r * 73 + c * 151) & 255;   // the same flowers and tufts every time you pass
                        if (!l.trees[c] && h < 40) screen.dot(c * T + (h % 6) + 1, y + (h / 6 % 6) + 1, h < 14 ? 0xFFFED83D : h < 26 ? 0xFFF38BAA : 0xFF9AD93A);
                        if (!l.trees[c]) continue;
                        int sway = (int) Math.round(Math.sin(time * 2 + c + r) * 0.6);   // leaves swaying
                        screen.rect(c * T + 3, y + T - 3, 2, 3, 0xFF6B4428);
                        screen.rect(c * T + 1 + sway, y, T - 2, T - 3, 0xFF3D6E1F);
                        screen.rect(c * T + 2 + sway, y + 1, 3, 2, 0xFF5E9A2E);
                        screen.rect(c * T + 1 + sway, y + T - 4, T - 2, 1, 0xFF2E5418);
                    }
                }
                case ROAD -> {
                    screen.rect(0, y, COLS * T, T, 0xFF46464E);
                    for (int x = 0; x < COLS * T; x += 6) screen.rect(x, y + T - 1, 3, 1, 0xFF5A5A64);
                    for (int i = 0; i < l.things.size(); i++) {   // minecarts, some with a passenger
                        float[] t = l.things.get(i);
                        int x = Math.round(t[0] * T), w = Math.round(t[1] * T);
                        boolean spin = ((int) (t[0] * T / 2)) % 2 == 0;   // the wheels turn as it rolls
                        if ((r + i) % 3 == 0) {   // a pig riding along
                            screen.rect(x + w / 2 - 2, y - 1, 4, 3, 0xFFF0A5A2);
                            screen.dot(l.speed > 0 ? x + w / 2 + 1 : x + w / 2 - 2, y, 0xFF1D1D21);
                        }
                        screen.rect(x, y + 1, w, T - 3, 0xFF7C7C86);
                        screen.rect(x, y + 1, w, 1, 0xFF9D9D97);
                        screen.rect(x + 1, y + 2, w - 2, 2, 0xFF5A5A64);
                        for (int wx : new int[]{x + 1, x + w - 3}) {
                            screen.rect(wx, y + T - 2, 2, 2, 0xFF2A2A30);
                            screen.dot(wx + (spin ? 0 : 1), y + T - 2, 0xFF6A6A70);
                        }
                    }
                }
                case RIVER -> {
                    screen.rect(0, y, COLS * T, T, 0xFF3F76E4);
                    for (int x = (int) (System.nanoTime() / 1e8 % 8); x < COLS * T; x += 8) screen.rect(x, y + 3, 3, 1, 0xFF5B8EEB);
                    for (float[] t : l.things) {   // logs, bobbing, with foam at their ends
                        int x = Math.round(t[0] * T), w = Math.round(t[1] * T);
                        int bob = Math.sin(time * 3 + t[0]) > 0.3 ? 1 : 0;
                        screen.rect(x - 1, y + T - 2, 1, 1, 0xFFDDEBFB);
                        screen.rect(x + w, y + T - 2, 1, 1, 0xFFDDEBFB);
                        screen.rect(x, y + 1 + bob, w, T - 2, 0xFF835432);
                        screen.rect(x, y + 2 + bob, w, 1, 0xFF9A6A43);
                        screen.rect(x, y + 1 + bob, 1, T - 2, 0xFFB08A5E);
                        screen.rect(x + w - 1, y + 1 + bob, 1, T - 2, 0xFFB08A5E);
                    }
                }
            }
        }
        float lift = hop < 1 ? (float) Math.sin(hop * Math.PI) * 2 : 0;
        float row = py - (hop < 1 ? hopDir * (1 - hop) : 0);
        int cx = Math.round(px * T + 1), cy = Math.round(H - (row - cam + 1) * T + 1 - lift);
        boolean drowned = state == State.OVER && !deathBy.startsWith("Hit");
        if (lift > 0.3F) screen.blend(cx + 1, Math.round(H - (row - cam + 1) * T) + T - 2, 4, 1, 0x50000000);   // shadow under the hop
        if (state == State.OVER && deathBy.startsWith("Hit")) flip(cx - 1, cy + 3, CHICKEN_FLAT);
        else if (!drowned) flip(cx, landT > 0 ? cy + 1 : cy, landT > 0 ? CHICKEN_SQUASH : CHICKEN);
        if (splashT > 0 && splashT < 0.7F) {   // rings spreading on the water
            int rr = Math.round(splashT * 14);
            int a = Math.round((1 - splashT / 0.7F) * 200);
            screen.blend(Math.round(splashX - rr), Math.round(splashY), rr * 2, 1, (a << 24) | 0xFFFFFF);
            screen.blend(Math.round(splashX - rr / 2F), Math.round(splashY) - 2, rr, 1, (a << 24) | 0xDDEBFB);
        }
        fx.draw(screen);
        screen.upload();
    }

    /** The chicken, facing the way it last hopped. */
    private static void flip(int x, int y, String[] rows) {
        int w = rows[0].length();
        screen.spriteTurned(x + w / 2F, y + rows.length / 2F, rows, CHICKEN_COLORS, 0, face < 0);
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        if (lanes.isEmpty()) quit();
        float dt = clock.tick();
        time += dt;
        fx.update(dt);
        landT = Math.max(0, landT - dt);
        if (splashT > 0) splashT += dt;
        if (state == State.OVER) deadT += dt;
        if (state == State.PLAYING) update(dt);
        GameKit.header(c, "Crossy", best + "  Best " + GameKit.best("crossy"));
        paint();
        boolean land = W > H;
        float[] at = screen.draw(c, 4 + fx.dx(), 34 + fx.dy(), land ? W * 0.6F : W - 8, H - 34 - (land ? 4 : 22), 2);
        float sw = screen.w * at[2], sh = screen.h * at[2];
        GameKit.grab(c, at[0], at[1], at[0] + sw, at[1] + sh, () -> move(0, 1));
        fx.drawText(c, at);
        if (state == State.READY || state == State.OVER && deadT > 0.8F)
            GameKit.overlay(c, at[0], at[1], sw, sh, state == State.READY ? "Tap to hop" : "Game over", state == State.READY ? "Arrows / WASD" : deathBy);
        // arrow buttons: a row under it, or a cross beside it
        if (land) {
            float cx = (at[0] + sw + W) / 2F, cy = (34 + H) / 2F, s = 14;
            GameKit.button(c, cx - s / 2, cy - s * 1.5F - 2, s, s, 0, -1, null, () -> move(0, 1));
            GameKit.button(c, cx - s * 1.5F - 2, cy - s / 2, s, s, -1, 0, null, () -> move(-1, 0));
            GameKit.button(c, cx + s / 2 + 2, cy - s / 2, s, s, 1, 0, null, () -> move(1, 0));
            GameKit.button(c, cx - s / 2, cy + s / 2 + 2, s, s, 0, 1, null, () -> move(0, -1));
        } else {
            float y = H - 18, w = (W - 8 - 6) / 4F;
            GameKit.button(c, 4, y, w, 14, -1, 0, null, () -> move(-1, 0));
            GameKit.button(c, 4 + (w + 2), y, w, 14, 0, -1, null, () -> move(0, 1));
            GameKit.button(c, 4 + (w + 2) * 2, y, w, 14, 0, 1, null, () -> move(0, -1));
            GameKit.button(c, 4 + (w + 2) * 3, y, w, 14, 1, 0, null, () -> move(1, 0));
        }
    }
}
