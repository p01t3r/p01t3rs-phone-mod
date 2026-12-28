package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.input.KeyEvent;

/**
 * Flappy Bird: flap with space, up or a click; fly through the gaps between the pipes. The bird beats its wings
 * and tilts with its speed, the background scrolls in layers, and crashing flashes, shakes and drops the bird.
 */
final class FlappyApp {
    private static final int W = 72, H = 112, GROUND = 100, PIPE_W = 12, GAP = 34, BIRD_X = 18;
    private static final float GRAVITY = 260, FLAP = -95, SPEED = 34, SPACING = 46;

    private enum State { READY, PLAYING, FALLING, OVER }

    private static State state = State.READY;
    private static float y, vy, scroll, nextPipe, wing, tilt, flash, scoreBump, overT, time;
    private static int score;
    private static boolean newBest;
    private static final List<float[]> pipes = new ArrayList<>();   // x, gap top, passed (0/1)
    private static final Random RNG = new Random();
    private static final GameKit.Clock clock = new GameKit.Clock();
    private static final GameKit.Screen screen = new GameKit.Screen("flappy", W, H);
    private static final GameKit.Fx fx = new GameKit.Fx();
    // three wing positions: up, level, down
    private static final String[][] BIRD = {{
            ".wyyy.",
            "wwyywk",
            ".yyyyy",
            ".yyyoo",
            "..yyy."}, {
            "..yyy.",
            ".yyywk",
            "wwyyyy",
            "wwyyoo",
            "..yyy."}, {
            "..yyy.",
            ".yyywk",
            ".yyyyy",
            "wwyyoo",
            "ww.yy."}};
    private static final Map<Character, Integer> BIRD_COLORS = Map.of('y', 0xFFFED83D, 'w', 0xFFF9FFFE, 'k', 0xFF1D1D21, 'o', 0xFFF9801D);

    private FlappyApp() {
    }

    static void quit() {
        state = State.READY;
        y = H / 2F - 10;
        vy = 0;
        tilt = 0;
        pipes.clear();
        score = 0;
        flash = scoreBump = overT = 0;
        newBest = false;
        fx.clear();
        clock.reset();
    }

    private static void flap() {
        if (state == State.FALLING) return;
        if (state == State.OVER) {
            if (overT > 0.5F) quit();
            return;
        }
        if (state == State.READY) {
            state = State.PLAYING;
            nextPipe = 30;
        }
        vy = FLAP;
        wing = 0;   // a full beat
        for (int i = 0; i < 4; i++)   // a puff of air under the wings
            fx.spark(BIRD_X + 1, y + 4, -12 - RNG.nextFloat() * 14, 10 + RNG.nextFloat() * 14, 0, 0.3F, 0xFFFFFFFF, 1);
    }

    static void key(KeyEvent e) {
        if (GameKit.action(e) || GameKit.up(e)) flap();
    }

    private static void update(float dt) {
        vy += GRAVITY * dt;
        y += vy * dt;
        scroll += SPEED * dt;
        nextPipe -= SPEED * dt;
        if (nextPipe <= 0) {
            nextPipe += SPACING;
            pipes.add(new float[]{W, 14 + RNG.nextInt(GROUND - GAP - 28), 0});
        }
        float bw = 6, bh = 5;
        for (int i = pipes.size() - 1; i >= 0; i--) {
            float[] p = pipes.get(i);
            p[0] -= SPEED * dt;
            if (p[2] == 0 && p[0] + PIPE_W < BIRD_X) {   // through it
                p[2] = 1;
                score++;
                scoreBump = 1;
                for (int k = 0; k < 8; k++) fx.burst(p[0] + PIPE_W, p[1] + GAP / 2F, 1, 35, 0, 0.5F, 0xFFFED83D, 0xFFFFFFFF);
            }
            if (p[0] < -PIPE_W - 2) pipes.remove(i);
            else if (BIRD_X + bw > p[0] && BIRD_X < p[0] + PIPE_W && (y < p[1] || y + bh > p[1] + GAP)) crash();
        }
        if (y + bh >= GROUND) {
            y = GROUND - bh;
            crash();
        } else if (y < -10) crash();
    }

    private static void crash() {
        if (state != State.PLAYING) return;
        state = State.FALLING;
        flash = 1;
        fx.shake(3);
        fx.burst(BIRD_X + 3, y + 2, 12, 40, 60, 0.8F, 0xFFF9FFFE, 0xFFFED83D);   // feathers
        vy = Math.min(vy, -40);   // a little bump up, then down it goes
        newBest = GameKit.record("flappy", score);
    }

    private static void paint() {
        // sky: lighter towards the horizon
        for (int yy = 0; yy < GROUND; yy++) screen.rect(0, yy, W, 1, GameKit.mix(0xFF5FA8E0, 0xFFB5DDF4, yy / (float) GROUND));
        screen.rect(W - 16, 8, 6, 6, 0xFFFFF4C0);   // sun
        screen.blend(W - 17, 7, 8, 8, 0x40FFF4C0);
        for (int i = 0; i < 5; i++) {   // clouds, slowest
            int cx = (int) Math.floorMod((long) (i * 23 - scroll * 0.15F), W + 20) - 10, cy = 10 + i * 9 % 30;
            screen.rect(cx, cy, 12, 3, 0xFFF2F8FC);
            screen.rect(cx + 3, cy - 2, 6, 2, 0xFFF2F8FC);
        }
        for (int x = 0; x < W; x++) {   // far hills, then near trees, each scrolling faster
            int hx = (int) (x + scroll * 0.3F);
            int hill = (int) (8 + 5 * Math.sin(hx * 0.09) + 3 * Math.sin(hx * 0.23));
            screen.rect(x, GROUND - hill - 6, 1, hill + 6, 0xFF8FC4A8);
            int tx = (int) (x + scroll * 0.6F);
            int tree = 3 + (int) (3 * Math.abs(Math.sin(tx * 0.35))) + ((tx / 5) % 2 == 0 ? 2 : 0);
            screen.rect(x, GROUND - tree, 1, tree, 0xFF5E9A4A);
        }
        for (float[] p : pipes) {
            int x = Math.round(p[0]), top = Math.round(p[1]);
            pipe(x, 0, top, true);
            pipe(x, top + GAP, GROUND - top - GAP, false);
        }
        // ground: grass on dirt, the stripes scroll with the pipes (stopped once you crash)
        screen.rect(0, GROUND, W, H - GROUND, 0xFF835432);
        screen.rect(0, GROUND, W, 3, 0xFF80C71F);
        screen.rect(0, GROUND + 3, W, 1, 0xFF5E7C16);
        for (int x = -(int) scroll % 8; x < W; x += 8) {
            screen.rect(x, GROUND, 3, 1, 0xFF9AD93A);
            screen.rect(x + 2, GROUND + 6, 4, 1, 0xFF6B4428);
            screen.rect(x + 6, GROUND + 9, 2, 1, 0xFF6B4428);
        }
        int frame = state == State.PLAYING || state == State.READY ? (int) (wing * 3) % 3 : 1;
        screen.spriteTurned(BIRD_X + 3, y + 2.5F, BIRD[frame], BIRD_COLORS, tilt, false);
        fx.draw(screen);
        if (flash > 0) screen.blend(0, 0, W, H, GameKit.alpha(0xFFFFFF, flash * 0.8F));
        screen.upload();
    }

    private static void pipe(int x, int y0, int h, boolean top) {
        if (h <= 0) return;
        screen.rect(x, y0, PIPE_W, h, 0xFF5E7C16);
        screen.rect(x + 1, y0, 2, h, 0xFF9AD93A);    // shine
        screen.rect(x + 4, y0, 1, h, 0xFF80C71F);
        screen.rect(x + PIPE_W - 2, y0, 2, h, 0xFF4A6212);   // shade
        int lip = top ? y0 + h - 4 : y0;
        screen.rect(x - 1, lip, PIPE_W + 2, 4, 0xFF4E6A12);
        screen.rect(x, lip + 1, 2, 2, 0xFF9AD93A);
        screen.rect(x - 1, top ? lip : lip + 3, PIPE_W + 2, 1, 0xFF3A500E);
    }

    static void draw(Canvas c) {
        int PW = PhoneUI.W, PH = PhoneUI.H;
        float dt = clock.tick();
        time += dt;
        fx.update(dt);
        flash = Math.max(0, flash - dt * 3);
        scoreBump = Math.max(0, scoreBump - dt * 4);
        switch (state) {
            case READY -> {
                y = H / 2F - 10 + (float) Math.sin(time * 5) * 2;   // hovering
                wing += dt * 2.5F;
                scroll += SPEED * dt * 0.5F;
                tilt = 0;
            }
            case PLAYING -> {
                update(dt);
                wing += dt * (vy < 0 ? 9 : 4);   // beating hard after a flap, gliding while falling
                float want = vy < 0 ? -22 : Math.min(90, (vy - 30) * 0.7F);   // nose up when rising, dives when falling
                tilt += (want - tilt) * Math.min(1, dt * (vy < 0 ? 18 : 6));
            }
            case FALLING -> {   // after a crash: drops to the ground, nose down
                vy += GRAVITY * dt;
                y = Math.min(GROUND - 5, y + vy * dt);
                tilt = Math.min(90, tilt + dt * 400);
                if (y >= GROUND - 5) {
                    state = State.OVER;
                    overT = 0;
                    fx.shake(1.5F);
                    fx.burst(BIRD_X + 3, GROUND, 6, 25, 80, 0.5F, 0xFF835432, 0xFF80C71F);   // dust
                    if (newBest) fx.pop("New best!", W / 2F, 34, 0xFFFED83D, 1.1F, 2.5F);
                }
            }
            case OVER -> overT += dt;
        }
        GameKit.header(c, "Flappy", score + "  Best " + GameKit.best("flappy"));
        paint();
        float[] at = screen.draw(c, 4 + fx.dx(), 34 + fx.dy(), PW - 8, PH - 38, 2);
        float sw = W * at[2], sh = H * at[2];
        GameKit.grab(c, at[0], at[1], at[0] + sw, at[1] + sh, FlappyApp::flap);
        fx.drawText(c, at);
        if (state == State.PLAYING || state == State.FALLING) {   // the score, bumping up as you pass a pipe
            var s = PhoneUI.bold(String.valueOf(score));
            int k = 2;   // double size, with the font's own shadow; passing a pipe flashes it yellow
            int col = scoreBump > 0 ? GameKit.mix(0xFFFFFFFF, 0xFFFED83D, scoreBump) : 0xFFFFFFFF;
            c.text(s, Math.round(at[0] + (sw - c.width(s) * k) / 2F), Math.round(at[1] + 6), col, k, true);
        } else if (state == State.READY || overT > 0.5F)
            GameKit.overlay(c, at[0], at[1], sw, sh, state == State.READY ? "Click/Space to Flap" : "Game over", state == State.READY ? "" : "Score " + score);
    }
}
