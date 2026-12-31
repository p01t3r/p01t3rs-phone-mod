package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * Tetris: a 10 x 20 well, the seven pieces from a shuffled bag, rotation with wall kicks, a next-piece preview,
 * hold (C or Shift), soft drop (down) and hard drop (space). Clearing lines scores and speeds it up.
 */
final class TetrisApp {
    private static final int COLS = 10, ROWS = 20, CELL = 4;
    // each piece's four rotations as 4x4 masks (bit 15 = top left), in the standard orientation order
    private static final int[][] SHAPES = {
            {0x0F00, 0x2222, 0x00F0, 0x4444},   // I
            {0x8E00, 0x6440, 0x0E20, 0x44C0},   // J
            {0x2E00, 0x4460, 0x0E80, 0xC440},   // L
            {0x6600, 0x6600, 0x6600, 0x6600},   // O
            {0x6C00, 0x4620, 0x06C0, 0x8C40},   // S
            {0x4E00, 0x4640, 0x0E40, 0x4C40},   // T
            {0xC600, 0x2640, 0x0C60, 0x4C80}};  // Z
    private static final int[] COLORS = {0xFF3AB3DA, 0xFF3C44AA, 0xFFF9801D, 0xFFFED83D, 0xFF80C71F, 0xFF8932B8, 0xFFB02E26};

    private enum State { READY, PLAYING, OVER }

    private static State state = State.READY;
    private static final int[][] well = new int[ROWS][COLS];   // 0 empty, else piece + 1
    private static int piece, rot, px, py, next, hold = -1, score, lines, level;
    private static boolean held;
    private static final List<Integer> bag = new ArrayList<>();
    private static float fall;
    private static final GameKit.Clock clock = new GameKit.Clock();
    private static final GameKit.Screen board = new GameKit.Screen("tetris", COLS * CELL, ROWS * CELL);
    private static final GameKit.Screen side = new GameKit.Screen("tetris_side", 4 * CELL, 9 * CELL);
    private static final GameKit.Fx fx = new GameKit.Fx();
    // animations: full rows flashing and wiping out, the cells that just locked, the hard drop's streak, game over
    private static final List<Integer> clearing = new ArrayList<>();
    private static float clearT, lockT, trailT, overT, ghostT, levelT;
    private static final List<int[]> lockCells = new ArrayList<>();
    private static int[] trail;   // colour, x0, x1 (cells), from row, to row
    private static final float CLEAR_TIME = 0.38F;
    private static final String[] CLEAR_NAMES = {"", "Single", "Double", "Triple", "TETRIS!"};

    private TetrisApp() {
    }

    static void quit() {
        state = State.READY;
        for (int[] r : well) java.util.Arrays.fill(r, 0);
        score = lines = level = 0;
        hold = -1;
        clock.reset();
        clearing.clear();
        lockCells.clear();
        trail = null;
        fx.clear();
        overT = 0;
    }

    private static int draw() {
        if (bag.isEmpty()) {
            for (int i = 0; i < 7; i++) bag.add(i);
            Collections.shuffle(bag);
        }
        return bag.remove(0);
    }

    private static void start() {
        quit();
        bag.clear();
        next = draw();
        spawn();
        state = State.PLAYING;
    }

    /** A new game, once the last one's ending has played. */
    private static void startIfReady() {
        if (state == State.READY || overT > 1.1F) start();
    }

    private static void spawn() {
        piece = next;
        next = draw();
        rot = 0;
        px = 3;
        py = 0;
        held = false;
        fall = 0;
        if (!fits(piece, rot, px, py)) over();
    }

    private static void over() {
        state = State.OVER;
        overT = 0;
        fx.shake(2);
        if (GameKit.record("tetris", score) && score > 0) fx.pop("New best!", COLS * CELL / 2F, ROWS * CELL / 2F - 16, 0xFFFED83D, 1, 2.5F);
    }

    private static boolean cell(int shape, int r, int c) {
        return (shape & (0x8000 >> (r * 4 + c))) != 0;
    }

    private static boolean fits(int p, int ro, int x, int y) {
        int s = SHAPES[p][ro];
        for (int r = 0; r < 4; r++)
            for (int c = 0; c < 4; c++) {
                if (!cell(s, r, c)) continue;
                int wx = x + c, wy = y + r;
                if (wx < 0 || wx >= COLS || wy >= ROWS) return false;
                if (wy >= 0 && well[wy][wx] != 0) return false;
            }
        return true;
    }

    private static void move(int dx) {
        if (busy()) return;
        if (fits(piece, rot, px + dx, py)) px += dx;
    }

    /** Rows are being cleared: nothing moves until they're gone. */
    private static boolean busy() {
        return !clearing.isEmpty();
    }

    private static void rotate(int dir) {
        if (busy()) return;
        int r = (rot + dir + 4) % 4;
        for (int kick : new int[]{0, -1, 1, -2, 2}) {   // try in place, then nudged sideways
            if (fits(piece, r, px + kick, py)) {
                px += kick;
                rot = r;
                return;
            }
        }
        if (fits(piece, r, px, py - 1)) {   // and nudged up (against the floor)
            py--;
            rot = r;
        }
    }

    private static boolean drop() {
        if (busy()) return false;
        if (fits(piece, rot, px, py + 1)) {
            py++;
            return true;
        }
        lock();
        return false;
    }

    private static void lock() {
        int s = SHAPES[piece][rot];
        lockCells.clear();
        for (int r = 0; r < 4; r++)
            for (int c = 0; c < 4; c++)
                if (cell(s, r, c) && py + r >= 0) {
                    well[py + r][px + c] = piece + 1;
                    lockCells.add(new int[]{px + c, py + r});
                }
        lockT = 0.18F;
        for (int r = 0; r < ROWS; r++) {
            boolean full = true;
            for (int c = 0; c < COLS; c++) if (well[r][c] == 0) full = false;
            if (full) clearing.add(r);
        }
        if (clearing.isEmpty()) {
            spawn();
            return;
        }
        clearT = 0;   // flash, wipe out from the middle, then the rows above fall (finishClear)
        int n = clearing.size();
        int pts = new int[]{0, 100, 300, 500, 800}[n] * (level + 1);
        score += pts;
        float midY = (clearing.get(0) + clearing.get(n - 1) + 1) / 2F * CELL;
        fx.pop(CLEAR_NAMES[n], COLS * CELL / 2F, midY - 6, n == 4 ? 0xFFFED83D : 0xFFFFFFFF, n == 4 ? 1.4F : 1, 1.1F);
        fx.pop("+" + pts, COLS * CELL / 2F, midY + 4, 0xFF9FE870, 0.8F, 1.1F);
        fx.shake(n == 4 ? 3 : n);
    }

    private static void finishClear() {
        for (int r : clearing) {   // sparks from every cell of the cleared rows
            for (int c = 0; c < COLS; c++) {
                int col = well[r][c] == 0 ? 0xFFFFFFFF : COLORS[well[r][c] - 1];
                fx.burst(c * CELL + CELL / 2F, r * CELL + CELL / 2F, 2, 45, 90, 0.6F, col, 0xFFFFFFFF);
            }
        }
        java.util.Collections.sort(clearing);
        for (int r : clearing) {   // top to bottom, each removed row pulls everything above down one
            for (int k = r; k > 0; k--) well[k] = well[k - 1].clone();
            well[0] = new int[COLS];
        }
        int before = level;
        lines += clearing.size();
        level = lines / 10;
        clearing.clear();
        if (level > before) {
            levelT = 1.2F;
            fx.pop("Level " + (level + 1), COLS * CELL / 2F, ROWS * CELL / 3F, 0xFF3AB3DA, 1.2F, 1.4F);
        }
        spawn();
    }

    private static void hardDrop() {
        if (busy()) return;
        int from = py;
        while (fits(piece, rot, px, py + 1)) {
            py++;
            score += 2;
        }
        // the streak it leaves: across the piece's columns, from where it was to where it landed
        int s = SHAPES[piece][rot], c0 = 4, c1 = -1;
        for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) if (cell(s, r, c)) {
            c0 = Math.min(c0, c);
            c1 = Math.max(c1, c);
        }
        trail = new int[]{COLORS[piece], px + c0, px + c1, from, py};
        trailT = 0.22F;
        fx.shake(1.2F);
        for (int c = c0; c <= c1; c++) fx.burst((px + c) * CELL + CELL / 2F, (py + 4) * CELL - 1, 2, 30, 60, 0.35F, 0xFFB4B4BA);
        lock();
    }

    private static void hold() {
        if (held || busy()) return;
        held = true;
        int h = hold;
        hold = piece;
        if (h < 0) spawn();
        else {
            piece = h;
            rot = 0;
            px = 3;
            py = 0;
        }
        held = true;
    }

    /** Keys held down, and the time towards their next repeat. */
    private static final java.util.Map<Integer, float[]> heldKeys = new java.util.HashMap<>();
    /** Held keys repeat every 2 ticks; pressing again acts straight away. */
    private static final float REPEAT = 0.1F, TURN_REPEAT = 0.25F;   // turning held repeats slower (5 ticks)

    static void key(KeyEvent e) {
        if (state != State.PLAYING) {
            if (GameKit.action(e)) {
                startIfReady();
                heldKeys.put(e.key(), new float[]{0});   // the key that started it doesn't then hard drop
            }
            return;
        }
        if (heldKeys.containsKey(e.key())) return;   // the keyboard's own repeat: ours runs on its own clock
        if (act(e.key())) heldKeys.put(e.key(), new float[]{0});
    }

    /** One press of a key; false if it isn't one of the game's. */
    private static boolean act(int k) {
        if (k == InputConstants.KEY_LEFT || k == InputConstants.KEY_A) move(-1);
        else if (k == InputConstants.KEY_RIGHT || k == InputConstants.KEY_D) move(1);
        else if (k == InputConstants.KEY_UP || k == InputConstants.KEY_W || k == InputConstants.KEY_R || k == InputConstants.KEY_X) rotate(1);
        else if (k == InputConstants.KEY_Z) rotate(-1);
        else if (k == InputConstants.KEY_DOWN || k == InputConstants.KEY_S) {
            if (drop()) score++;
            fall = 0;   // one row now; holding it on carries on from here
        } else if (k == InputConstants.KEY_SPACE) hardDrop();
        else if (k == InputConstants.KEY_C || k == InputConstants.KEY_LSHIFT) hold();
        else return false;
        return true;
    }

    /** Held keys: let go ends them; moving and turning repeat (dropping speeds up by itself; hard drop and hold don't repeat). */
    private static void repeatKeys(float dt) {
        var it = heldKeys.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            int k = en.getKey();
            if (!GameKit.down(k)) {
                it.remove();
                continue;
            }
            boolean repeats = k != InputConstants.KEY_SPACE && k != InputConstants.KEY_C && k != InputConstants.KEY_LSHIFT
                    && k != InputConstants.KEY_DOWN && k != InputConstants.KEY_S;
            if (!repeats) continue;
            float[] t = en.getValue();
            t[0] += dt;
            boolean turn = k == InputConstants.KEY_UP || k == InputConstants.KEY_W || k == InputConstants.KEY_R || k == InputConstants.KEY_X || k == InputConstants.KEY_Z;
            float every = turn ? TURN_REPEAT : REPEAT;
            while (t[0] >= every && state == State.PLAYING) {
                t[0] -= every;
                act(k);
            }
        }
    }

    // ------------------------------------------------------------------ screen

    /** Your tetris_piece texture (4 x 4, greys), read once; null until then or if it's missing. */
    private static int[] piece4;
    private static boolean pieceRead;

    private static int[] pieceTexture() {
        if (pieceRead) return piece4;
        pieceRead = true;
        try {
            var res = net.minecraft.client.Minecraft.getInstance().getResourceManager()
                    .getResource(net.minecraft.resources.Identifier.fromNamespaceAndPath(Phone.ID, "textures/ui/tetris_piece.png"));
            if (res.isPresent()) try (var in = res.get().open()) {
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(in);
                if (img != null && img.getWidth() == CELL && img.getHeight() == CELL) piece4 = img.getRGB(0, 0, CELL, CELL, null, 0, CELL);
            }
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't read tetris_piece: {}", e.toString());
        }
        return piece4;
    }

    /** A cell: the piece texture's greys in the piece's colour (white stays white, grey darkens it). */
    private static void block(GameKit.Screen s, int x, int y, int color) {
        int[] t = pieceTexture();
        if (t != null) {
            for (int i = 0; i < CELL * CELL; i++) {
                int px = t[i];
                if ((px >>> 24) == 0) continue;
                float k = (px & 255) / 255F;
                int r = Math.round(((color >> 16) & 255) * k), g = Math.round(((color >> 8) & 255) * k), b = Math.round((color & 255) * k);
                s.dot(x + i % CELL, y + i / CELL, 0xFF000000 | r << 16 | g << 8 | b);
            }
            return;
        }
        s.rect(x, y, CELL, CELL, color);
        s.rect(x, y, CELL, 1, Canvas.lerp(color, 0xFFFFFFFF, 0.35F));   // light top and left, dark bottom and right
        s.rect(x, y, 1, CELL, Canvas.lerp(color, 0xFFFFFFFF, 0.2F));
        s.rect(x, y + CELL - 1, CELL, 1, Canvas.lerp(color, 0xFF000000, 0.35F));
        s.rect(x + CELL - 1, y, 1, CELL, Canvas.lerp(color, 0xFF000000, 0.25F));
    }

    private static void paint() {
        board.clear(0xFF16161A);
        for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLS; c++) if ((r + c) % 2 == 0) board.rect(c * CELL, r * CELL, CELL, CELL, 0xFF1B1B20);
        if (levelT > 0) {   // level up: a wave of light up the well
            float wave = (1.2F - levelT) / 1.2F * (ROWS + 6);
            for (int r = 0; r < ROWS; r++) {
                float d = Math.abs((ROWS - r) - wave);
                if (d < 3) board.blend(0, r * CELL, COLS * CELL, CELL, GameKit.alpha(0x3AB3DA, (1 - d / 3) * 0.35F));
            }
        }
        float wipe = Math.max(0, (clearT - 0.12F) / (CLEAR_TIME - 0.12F));   // 0..1 once the flash is over
        for (int r = 0; r < ROWS; r++) {
            boolean clearingRow = clearing.contains(r);
            for (int c = 0; c < COLS; c++) {
                if (well[r][c] == 0) continue;
                if (clearingRow && Math.abs(c + 0.5F - COLS / 2F) < wipe * (COLS / 2F + 0.5F)) continue;   // wiped from the middle out
                block(board, c * CELL, r * CELL, COLORS[well[r][c] - 1]);
                if (clearingRow) board.blend(c * CELL, r * CELL, CELL, CELL, GameKit.alpha(0xFFFFFF, clearT < 0.12F ? 0.85F * (float) Math.abs(Math.sin(clearT * 40)) + 0.15F : 0.6F));
            }
        }
        for (int[] lc : lockCells)   // just locked: a white flash fading out
            if (lockT > 0) board.blend(lc[0] * CELL, lc[1] * CELL, CELL, CELL, GameKit.alpha(0xFFFFFF, lockT / 0.18F * 0.7F));
        if (trail != null && trailT > 0) {   // hard drop streak, fading from the top
            for (int c = trail[1]; c <= trail[2]; c++)
                for (int y = trail[3] * CELL; y < trail[4] * CELL + CELL; y++) {
                    float k = (y - trail[3] * CELL) / (float) Math.max(1, (trail[4] - trail[3] + 1) * CELL);
                    if (y >= 0) board.blend(c * CELL + 1, y, CELL - 2, 1, GameKit.alpha(trail[0], k * trailT / 0.22F * 0.55F));
                }
        }
        if (state == State.PLAYING && !busy()) {
            int gy = py;   // ghost: where it would land, gently pulsing
            while (fits(piece, rot, px, gy + 1)) gy++;
            int s = SHAPES[piece][rot];
            float pulse = 0.25F + 0.12F * (float) Math.sin(ghostT * 5);
            for (int r = 0; r < 4; r++)
                for (int c = 0; c < 4; c++) {
                    if (!cell(s, r, c)) continue;
                    if (gy + r >= 0) {
                        board.blend((px + c) * CELL, (gy + r) * CELL, CELL, CELL, GameKit.alpha(COLORS[piece], pulse));
                        board.blend((px + c) * CELL + 1, (gy + r) * CELL + 1, CELL - 2, CELL - 2, 0x88101014);
                    }
                    if (py + r >= 0) block(board, (px + c) * CELL, (py + r) * CELL, COLORS[piece]);
                }
        }
        if (state == State.OVER) {   // game over: the well greys out from the bottom up
            int filled = Math.min(ROWS, Math.round(overT / 0.9F * ROWS));
            for (int r = ROWS - filled; r < ROWS; r++)
                for (int c = 0; c < COLS; c++) if (well[r][c] != 0) board.blend(c * CELL, r * CELL, CELL, CELL, 0xB0505058);
        }
        fx.draw(board);
        board.upload();
        side.clear(0x00000000);
        mini(next, 0);
        if (hold >= 0) mini(hold, 5 * CELL);
        side.upload();
    }

    private static void animate(float dt) {
        fx.update(dt);
        lockT = Math.max(0, lockT - dt);
        trailT = Math.max(0, trailT - dt);
        levelT = Math.max(0, levelT - dt);
        ghostT += dt;
        if (state == State.OVER) overT += dt;
    }

    private static void mini(int p, int y) {
        if (state == State.READY) return;
        int s = SHAPES[p][0];
        for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) if (cell(s, r, c)) block(side, c * CELL, y + r * CELL, COLORS[p]);
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        if (state == State.PLAYING) {
            float dt = clock.tick();
            animate(dt);
            repeatKeys(dt);
            if (busy()) {
                clearT += dt;
                if (clearT >= CLEAR_TIME) finishClear();
            } else {
                fall += dt;
                float step = Math.max(0.08F, 0.8F - level * 0.07F);
                if (GameKit.down(InputConstants.KEY_DOWN, InputConstants.KEY_S)) {
                    step = Math.min(step, 0.05F);
                    fall = Math.min(fall, step);   // time saved up at the normal speed doesn't all drop at once
                }
                while (state == State.PLAYING && !busy() && fall >= step) {
                    fall -= step;
                    drop();
                }
            }
        } else {
            animate(clock.tick());
            heldKeys.clear();
        }
        GameKit.header(c, "Tetris", score + "  Best " + GameKit.best("tetris"));
        paint();
        boolean land = W > H;
        float bx = 4, by = 34, bw = land ? W * 0.45F : W - 34, bh = H - 34 - (land ? 4 : 22);
        float[] at = board.draw(c, bx + fx.dx(), by + fx.dy(), bw, bh, 2);
        float sw = board.w * at[2], sh = board.h * at[2];
        GameKit.grab(c, at[0], at[1], at[0] + sw, at[1] + sh, () -> {
            if (state != State.PLAYING) startIfReady();
        });
        // next and hold beside the well
        float sx = at[0] + sw + 4;
        c.text("Next", sx, at[1], Theme.mut);
        side.draw(c, sx, at[1] + 10, Math.min(W - sx - 4, 4 * CELL * at[2] * 0.6F), 9 * CELL * at[2] * 0.6F, 2);
        c.text("Hold", sx, at[1] + 10 + 5 * CELL * at[2] * 0.6F - 9, Theme.mut);
        String ln = "Lines " + lines;
        float info = land ? Math.min(at[1] + sh, H - 20) : at[1] + sh;   // sideways: above the buttons
        c.text(ln, sx, info - 20, Theme.mut);
        c.text("Lv " + (level + 1), sx, info - 10, Theme.mut);
        fx.drawText(c, at);
        if (state == State.READY || state == State.OVER && overT > 1.1F)
            GameKit.overlay(c, at[0], at[1], sw, sh, state == State.READY ? "Tap to play" : "Game over", state == State.READY ? "Space to drop" : "Score " + score);
        // buttons
        float y0 = land ? H - 18 : H - 18, x0 = land ? sx : 4, w0 = land ? W - sx - 4 : W - 8, bw2 = (w0 - 4 * 2) / 5;
        GameKit.button(c, x0, y0, bw2, 14, -1, 0, null, () -> {
            if (state == State.PLAYING) move(-1);
        });
        GameKit.button(c, x0 + (bw2 + 2), y0, bw2, 14, 0, -1, null, () -> {
            if (state == State.PLAYING) rotate(1);
        });
        GameKit.button(c, x0 + (bw2 + 2) * 2, y0, bw2, 14, 0, 1, null, () -> {
            if (state == State.PLAYING) hardDrop();
            else startIfReady();
        });
        GameKit.button(c, x0 + (bw2 + 2) * 3, y0, bw2, 14, 1, 0, null, () -> {
            if (state == State.PLAYING) move(1);
        });
        GameKit.button(c, x0 + (bw2 + 2) * 4, y0, bw2, 14, 0, 0, "H", () -> {
            if (state == State.PLAYING) hold();
        });
    }
}
