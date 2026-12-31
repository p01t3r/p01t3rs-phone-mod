package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;

/**
 * Pong against the phone. Move your paddle (the bottom one; the left one sideways) with the arrow keys / WASD,
 * or by moving the mouse over the court. First to 7. The ball leaves a trail, paddles flash and squash on a hit,
 * sparks fly, and a point bursts the ball and shakes the court.
 */
final class PongApp {
    private static final int CW = 64, CH = 96, PAD = 14, WIN = 7, TRAIL = 8;

    private enum State { READY, PLAYING, OVER }

    private static State state = State.READY;
    private static float me = CW / 2F, cpu = CW / 2F, bx, by, vx, vy, serveIn, time;
    private static float myHit, cpuHit, scoreFlash;   // flashes after a hit / a point
    private static boolean lastPointMine;
    private static int myScore, cpuScore;
    private static final float[][] trail = new float[TRAIL][2];
    private static int trailLen;
    private static final GameKit.Clock clock = new GameKit.Clock();
    private static final GameKit.Fx fx = new GameKit.Fx();
    private static final GameKit.Screen portrait = new GameKit.Screen("pong", CW, CH), sideways = new GameKit.Screen("pong_land", CH, CW);
    private static final int CPU_COLOR = 0xFFE0333F;
    // how good the phone is: 0 Easy, 1 Medium, 2 Hard
    private static final String[] LEVELS = {"Easy", "Medium", "Hard"};
    private static final float[] CPU_SPEED = {34, 39, 62}, TOP_SPEED = {100, 112, 140};
    private static float aimOff;   // where on its paddle the phone means to meet the ball (its mistake, or Hard's angled shot)

    private static int level() {
        return Math.max(0, Math.min(2, PhoneConfig.bests.getOrDefault("pong_level", 1)));
    }

    private static void setLevel(int l) {
        PhoneConfig.bests.put("pong_level", l);
        PhoneConfig.save();
    }

    /** Wins are counted per level (Medium keeps the old count). */
    private static String winsKey() {
        return switch (level()) {
            case 0 -> "pong_easy";
            case 2 -> "pong_hard";
            default -> "pong";
        };
    }

    /** Where the ball will cross the phone's paddle line, walls and all (Hard reads the bounces). */
    private static float predict() {
        if (vy >= 0) return bx;
        float t = (by - 3) / -vy, x = bx + vx * t, lo = 1, hi = CW - 2, span = hi - lo;
        float m = ((x - lo) % (2 * span) + 2 * span) % (2 * span);
        return lo + (m <= span ? m : 2 * span - m);
    }

    private PongApp() {
    }

    static void quit() {
        state = State.READY;
        myScore = cpuScore = 0;
        me = cpu = CW / 2F;
        bx = CW / 2F;
        by = CH / 2F;
        vx = vy = 0;
        trailLen = 0;
        myHit = cpuHit = scoreFlash = 0;
        fx.clear();
        clock.reset();
    }

    private static void start() {
        quit();
        state = State.PLAYING;
        serve(1);
    }

    private static void serve(int towards) {
        bx = CW / 2F;
        by = CH / 2F;
        vx = (float) (Math.random() * 40 - 20);
        vy = 45 * towards;
        aimOff = level() == 0 ? (float) (Math.random() * 12 - 6) : level() == 1 ? (float) (Math.random() * 9 - 4.5) : 0;
        serveIn = 0.9F;
        trailLen = 0;
    }

    static void key(KeyEvent e) {
        if (state != State.PLAYING && GameKit.action(e)) start();
    }

    private static void update(float dt) {
        float move = 70 * dt;
        if (GameKit.down(InputConstants.KEY_LEFT, InputConstants.KEY_A, InputConstants.KEY_UP, InputConstants.KEY_W)) me -= move;
        if (GameKit.down(InputConstants.KEY_RIGHT, InputConstants.KEY_D, InputConstants.KEY_DOWN, InputConstants.KEY_S)) me += move;
        me = Math.max(PAD / 2F, Math.min(CW - PAD / 2F, me));
        // the phone follows the ball, but not perfectly (Easy only reacts once it's in its half; Hard reads the bounces)
        int lv = level();
        float target = CW / 2F;
        if (vy < 0) {
            if (lv == 2) target = predict() + aimOff;
            else if (lv == 1 || by < CH / 2F) target = bx + aimOff;
        }
        float cs = CPU_SPEED[lv];
        cpu += Math.max(-cs * dt, Math.min(cs * dt, target - cpu));
        cpu = Math.max(PAD / 2F, Math.min(CW - PAD / 2F, cpu));
        if (serveIn > 0) {
            serveIn -= dt;
            return;
        }
        // the trail: where the ball has just been
        for (int i = Math.min(TRAIL - 1, trailLen); i > 0; i--) trail[i] = trail[i - 1].clone();
        trail[0] = new float[]{bx, by};
        trailLen = Math.min(TRAIL, trailLen + 1);
        bx += vx * dt;
        by += vy * dt;
        if (bx < 1 || bx > CW - 2) {
            vx = -vx;
            bx = Math.max(1, Math.min(CW - 2, bx));
            fx.burst(bx < CW / 2F ? 0 : CW - 1, by, 3, 25, 0, 0.25F, 0xFF8C8C94);
        }
        if (vy > 0 && by >= CH - 5 && by <= CH - 3 && Math.abs(bx - me) <= PAD / 2F + 1) hit(me, -1);
        if (vy < 0 && by <= 4 && by >= 2 && Math.abs(bx - cpu) <= PAD / 2F + 1) hit(cpu, 1);
        if (by > CH + 2) point(false);
        if (by < -3) point(true);
    }

    private static void hit(float paddle, int dir) {
        float speed = Math.min(TOP_SPEED[level()], Math.abs(vy) * 1.07F);
        if (dir < 0) {   // your return: how the phone will misjudge it (Hard: meet it off-centre on purpose, for an angle)
            int lv = level();
            aimOff = lv == 0 ? (float) (Math.random() * 12 - 6) : lv == 1 ? (float) (Math.random() * 9 - 4.5) : lv == 2 ? (Math.random() < 0.5 ? -1 : 1) * (PAD / 2F - 2) + (float) (Math.random() * 2 - 1) : 0;
        }
        vy = speed * dir;
        vx = (bx - paddle) / (PAD / 2F) * 55;   // where it hits the paddle sets the angle
        int col = dir < 0 ? Theme.accent : CPU_COLOR;
        if (dir < 0) myHit = 1;
        else cpuHit = 1;
        for (int i = 0; i < 7; i++)   // sparks off the paddle, away from it
            fx.spark(bx, by, (float) (Math.random() * 60 - 30), dir * (20 + (float) Math.random() * 40), 0, 0.35F, i % 2 == 0 ? col : 0xFFFFFFFF, 1);
        fx.shake(speed > 100 ? 1.2F : 0.6F);
    }

    private static void point(boolean mine) {
        if (mine) myScore++;
        else cpuScore++;
        lastPointMine = mine;
        scoreFlash = 1;
        float ex = Math.max(1, Math.min(CW - 2, bx)), ey = mine ? 0 : CH - 1;
        fx.burst(ex, ey, 18, 55, 0, 0.7F, mine ? Theme.accent : CPU_COLOR, 0xFFFFFFFF);
        fx.shake(2.5F);
        boolean land = PhoneUI.W > PhoneUI.H;   // the score pops up in the middle of the court, whichever way it's drawn
        fx.pop(myScore + " : " + cpuScore, land ? CH / 2F : CW / 2F, land ? CW / 2F - 2 : CH / 2F - 8, mine ? Theme.accent : CPU_COLOR, 2, 1.0F);
        if (myScore >= WIN || cpuScore >= WIN) {
            state = State.OVER;
            if (myScore >= WIN) {
                GameKit.record(winsKey(), GameKit.best(winsKey()) + 1);   // best = wins (per level)
                int wide = land ? CH : CW;
                for (int i = 0; i < 40; i++)   // confetti, falling down the screen
                    fx.rawSpark((float) Math.random() * wide, -2, (float) (Math.random() * 30 - 15), 10 + (float) Math.random() * 30, 25, 2.2F,
                            new int[]{0xFFFED83D, 0xFF80C71F, 0xFF3AB3DA, 0xFFF38BAA, Theme.accent}[i % 5]);
            }
            return;
        }
        serve(mine ? -1 : 1);
    }

    private static void paint(GameKit.Screen s, boolean land) {
        s.clear(0xFF101014);
        if (scoreFlash > 0)   // the side that scored lights up
            for (int y = 0; y < CH; y++) {
                float k = lastPointMine ? 1 - y / (float) CH : y / (float) CH;
                blend(s, land, 0, y, CW, 1, GameKit.alpha(lastPointMine ? Theme.accent : CPU_COLOR, scoreFlash * k * 0.35F));
            }
        // the net: dashes drifting slowly
        int off = (int) (time * 6) % 4;
        for (int i = -4 + off; i < CW; i += 4) rect(s, land, i, CH / 2, 2, 1, 0xFF3A3A44);
        paddle(s, land, cpu, 1, cpuHit, CPU_COLOR, 1);
        paddle(s, land, me, CH - 3, myHit, Theme.accent, -1);
        if (state == State.PLAYING) {
            for (int i = trailLen - 1; i >= 0; i--) {   // the trail, fading and thinning
                float k = 1 - (i + 1) / (float) (TRAIL + 1);
                blend(s, land, Math.round(trail[i][0]) - 1, Math.round(trail[i][1]) - 1, 2, 2, GameKit.alpha(0xFFFFFF, k * 0.45F));
            }
            boolean show = serveIn <= 0 || ((int) (serveIn * 8)) % 2 == 0;   // blinks before the serve
            if (show) {
                float speed = (float) Math.hypot(vx, vy);
                int glow = GameKit.alpha(speed > 100 ? 0xFFB040 : 0xFFFFFF, 0.3F);
                blend(s, land, Math.round(bx) - 2, Math.round(by) - 2, 4, 4, glow);
                rect(s, land, Math.round(bx) - 1, Math.round(by) - 1, 2, 2, 0xFFFFFFFF);
            }
        }
        if (land) fx.drawTurned(s, CW);
        else fx.draw(s);
        s.upload();
    }

    /** A paddle that squashes wider and flashes white when it hits, then springs back. */
    private static void paddle(GameKit.Screen s, boolean land, float x, int y, float hit, int color, int face) {
        int extra = Math.round(hit * 3);
        int w = PAD + extra * 2;
        int h = hit > 0.5F ? 1 : 2;
        int yy = hit > 0.5F && face < 0 ? y + 1 : y;
        int col = GameKit.mix(color, 0xFFFFFFFF, hit * 0.8F);
        rect(s, land, Math.round(x - w / 2F), yy, w, h, col);
        if (hit > 0) blend(s, land, Math.round(x - w / 2F) - 1, yy - 1, w + 2, h + 2, GameKit.alpha(color, hit * 0.35F));
    }

    private static void rect(GameKit.Screen s, boolean land, int x, int y, int w, int h, int col) {
        if (land) s.rect(y, CW - x - w, h, w, col);   // upright (x, y) -> sideways (y, flipped x): you're on the right
        else s.rect(x, y, w, h, col);
    }

    private static void blend(GameKit.Screen s, boolean land, int x, int y, int w, int h, int col) {
        if (land) s.blend(y, CW - x - w, h, w, col);
        else s.blend(x, y, w, h, col);
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        float dt = clock.tick();
        time += dt;
        fx.update(dt);
        myHit = Math.max(0, myHit - dt * 6);
        cpuHit = Math.max(0, cpuHit - dt * 6);
        scoreFlash = Math.max(0, scoreFlash - dt * 1.5F);
        if (state == State.PLAYING) update(dt);
        GameKit.header(c, "Pong", LEVELS[level()] + " · " + myScore + " : " + cpuScore + "  Wins " + GameKit.best(winsKey()));
        boolean land = W > H;
        GameKit.Screen s = land ? sideways : portrait;
        paint(s, land);
        float[] at = s.draw(c, 4 + fx.dx(), 34 + fx.dy(), W - 8, H - 38, 2);
        float sw = s.w * at[2], sh = s.h * at[2];
        // the mouse over the court moves your paddle
        if (state == State.PLAYING && PhoneUI.hover(at[0], at[1], at[0] + sw, at[1] + sh)) {
            me = land ? CW - (PhoneUI.my - at[1]) / at[2] : (PhoneUI.mx - at[0]) / at[2];
            me = Math.max(PAD / 2F, Math.min(CW - PAD / 2F, me));
        }
        GameKit.grab(c, at[0], at[1], at[0] + sw, at[1] + sh, () -> {
            if (state != State.PLAYING) start();
        });
        fx.drawText(c, at);
        if (state != State.PLAYING) {
            GameKit.overlay(c, at[0], at[1], sw, sh, state == State.READY ? "Tap to play" : myScore >= WIN ? "You win!" : "You lose", state == State.READY ? "First to " + WIN : myScore + " : " + cpuScore);
            // the level, under the court's middle
            float gap = 2, bw = Math.min(40, (sw - 8 - 2 * gap) / 3), total = 3 * bw + 2 * gap, x = Math.round(at[0] + (sw - total) / 2), y = Math.round(at[1] + sh - 18);
            for (int i = 0; i < 3; i++) {
                float x0 = x + i * (bw + gap);
                boolean on = level() == i, hot = PhoneUI.hover(x0, y, x0 + bw, y + 13);
                c.round(x0, y, x0 + bw, y + 13, 2, on ? Theme.accent : hot ? 0xFF3A3A42 : 0xE0202026, 5);
                String l = PhoneUI.fit(c, LEVELS[i], bw - 2);
                c.text(l, Math.round(x0 + (bw - c.width(l)) / 2), y + 3, on ? Theme.onAccent : 0xFFE0E0E6);
                final int lv = i;
                c.hit(x0, y, x0 + bw, y + 13, p -> setLevel(lv));
            }
        }
    }
}
