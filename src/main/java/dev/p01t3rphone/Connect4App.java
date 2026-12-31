package dev.p01t3rphone;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.util.Util;

/**
 * Connect 4 against the phone: you're red, it's yellow. Click a column to drop a counter. Easy, Medium or Hard
 * (how far ahead it looks). Who starts takes turns.
 */
final class Connect4App {
    private static final String GAME = "connect4";
    private static final int COLS = 7, ROWS = 6, YOU = 1, PHONE = 2;
    private static final int RED = 0xFFE0333F, YELLOW = 0xFFF5C518, BOARD = 0xFF2B5BD8;
    private static final int[] ORDER = {3, 2, 4, 1, 5, 0, 6};   // middle columns first: better moves get looked at first

    private static final int[] board = new int[COLS * ROWS];   // row 0 is the top
    private static int turn = YOU;
    private static boolean youStartNext = true, over, started;
    private static int[] winCells;
    private static long overAt;
    // the counter falling
    private static int dropCol = -1, dropRow = -1, dropWho;
    private static long dropAt;
    // the phone thinking
    private static CompletableFuture<Integer> thinking;   // dropped on a new game (its answer's then ignored)
    private static long thinkFrom;

    private Connect4App() {
    }

    static void reset() {
    }

    private static void newGame() {
        java.util.Arrays.fill(board, 0);
        winCells = null;
        over = false;
        dropCol = -1;
        thinking = null;
        turn = youStartNext ? YOU : PHONE;
        youStartNext = !youStartNext;
    }

    private static long dropMs(int row) {
        return 90 + row * 35L;
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        long now = Util.getMillis();
        if (!started) {
            started = true;
            newGame();
        }
        GameKit.header(c, "Connect 4", "");
        BoardGames.levelButton(c, GAME);
        boolean falling = dropCol >= 0 && now - dropAt < dropMs(dropRow);
        if (dropCol >= 0 && !falling) landed();
        phoneTurn(now, falling);

        boolean land = W > H;
        float roomW = land ? W * 0.6F - 8 : W - 10, roomH = land ? H - 31 - 10 : H - 31 - 50;
        float cell = (float) Math.floor(Math.min(roomW / COLS, roomH / ROWS));
        float bw = cell * COLS, bh = cell * ROWS;
        float bx = land ? Math.round((W * 0.6F - bw) / 2) : Math.round((W - bw) / 2), by = land ? Math.round(31 + (H - 31 - bh) / 2) : 31 + 8;
        c.round(bx - 2, by - 2, bx + bw + 2, by + bh + 2, 3, BOARD, 1);
        float d = cell - 3;
        int hoverCol = -1;
        if (!over && turn == YOU && !falling) {
            for (int col = 0; col < COLS; col++) {
                float x0 = bx + col * cell;
                if (PhoneUI.hover(x0, 31, x0 + cell, by + bh)) hoverCol = col;
                int cc = col;
                if (board[cc] == 0) c.hit(x0, 31, x0 + cell, by + bh + 2, p -> drop(cc, YOU));
            }
        }
        if (hoverCol >= 0 && board[hoverCol] == 0) c.fill(bx + hoverCol * cell, by, bx + (hoverCol + 1) * cell, by + bh, 0x30FFFFFF, 2);
        for (int r = 0; r < ROWS; r++) {
            for (int col = 0; col < COLS; col++) {
                float cx = bx + (col + 0.5F) * cell, cy = by + (r + 0.5F) * cell;
                int v = board[r * COLS + col];
                boolean thisFalling = falling && col == dropCol && r == dropRow;
                if (v == 0 || thisFalling) BoardGames.hole(c, cx, cy, d, Theme.bg, 3);
                else {
                    BoardGames.disc(c, cx, cy, d, v == YOU ? RED : YELLOW, 3);
                    if (winCells != null && contains(winCells, r * COLS + col)) {   // the four in a row: a white ring
                        boolean blink = (now - overAt) / 300 % 2 == 0 || now - overAt > 1800;
                        if (blink) BoardGames.hole(c, cx, cy, d + 3, 0xFFFFFFFF, 2);   // behind the counter, a bit bigger
                    }
                }
            }
        }
        if (falling) {   // speeding up as it falls, behind the board's front... drawn over it here, it's small
            float t = (now - dropAt) / (float) dropMs(dropRow), fall = t * t;
            float cx = bx + (dropCol + 0.5F) * cell, startY = by - cell * 0.5F, endY = by + (dropRow + 0.5F) * cell;
            BoardGames.disc(c, cx, startY + (endY - startY) * fall, d, dropWho == YOU ? RED : YELLOW, 6);
        }
        // under the board (or beside it, sideways)
        float ix = land ? W * 0.6F + (W * 0.4F) / 2 : W / 2F, iy = land ? 31 + (H - 31) / 2F - 14 : by + bh + 10;
        String status;
        int color = Theme.txt;
        if (over) {
            int r = result();
            status = r == BoardGames.WIN ? "You win!" : r == BoardGames.LOSS ? "Phone wins" : "Draw";
            color = r == BoardGames.WIN ? 0xFF4CC269 : r == BoardGames.LOSS ? 0xFFE0333F : Theme.txt;
        } else status = turn == YOU ? "Your turn" : "Phone's turn";
        BoardGames.centred(c, status, ix, iy, color);
        if (over) BoardGames.centred(c, "Tap to play again", ix, iy + 11, Theme.mut);
        BoardGames.tallyLine(c, GAME, ix, iy + (over ? 24 : 13));
        if (over && now - overAt > 400) c.hit(0, 31, W, H, p -> newGame());
    }

    private static boolean contains(int[] a, int v) {
        for (int x : a) if (x == v) return true;
        return false;
    }

    private static int rowFor(int[] b, int col) {
        for (int r = ROWS - 1; r >= 0; r--) if (b[r * COLS + col] == 0) return r;
        return -1;
    }

    private static void drop(int col, int who) {
        if (over || turn != who || dropCol >= 0) return;
        int r = rowFor(board, col);
        if (r < 0) return;
        board[r * COLS + col] = who;
        dropCol = col;
        dropRow = r;
        dropWho = who;
        dropAt = Util.getMillis();
        turn = 0;   // nobody, until it lands
    }

    /** The falling counter has landed: a click, then a win, a draw or the other's turn. */
    private static void landed() {
        int who = dropWho;
        dropCol = -1;
        Sfx.play("block.note_block.basedrum", who == YOU ? 1.3F : 1.0F, 0.7F);
        winCells = fourInARow(board);
        boolean full = true;
        for (int col = 0; col < COLS; col++) if (board[col] == 0) full = false;
        if (winCells != null || full) {
            over = true;
            overAt = Util.getMillis();
            int r = result();
            BoardGames.result(GAME, r);
            Sfx.play(r == BoardGames.WIN ? "entity.player.levelup" : "block.note_block.bass", r == BoardGames.LOSS ? 0.7F : 1.2F, 0.6F);
            return;
        }
        turn = who == YOU ? PHONE : YOU;
    }

    private static int result() {
        if (winCells == null) return BoardGames.DRAW;
        return board[winCells[0]] == YOU ? BoardGames.WIN : BoardGames.LOSS;
    }

    /** The phone thinks on its own thread, then waits a moment so its move doesn't land instantly. */
    private static void phoneTurn(long now, boolean falling) {
        if (over || turn != PHONE || falling) return;
        if (thinking == null) {
            int[] copy = board.clone();
            int level = BoardGames.level(GAME);
            thinkFrom = now;
            thinking = CompletableFuture.supplyAsync(() -> choose(copy, level), BoardGames.THINKER);
            return;
        }
        if (!thinking.isDone() || now - thinkFrom < 450) return;
        int col = thinking.getNow(-1);
        thinking = null;
        if (col >= 0 && board[col] == 0) drop(col, PHONE);
        else for (int cc : ORDER) if (board[cc] == 0) {
            drop(cc, PHONE);
            break;
        }
    }

    // ------------------------------------------------------------------ the phone's play

    private static int choose(int[] b, int level) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        if (rnd.nextDouble() < (level == 0 ? 0.3 : level == 1 ? 0.12 : 0)) {   // Easy, and Medium less often: just anywhere
            int col;
            do col = rnd.nextInt(COLS); while (b[col] != 0);
            return col;
        }
        int depth = level == 0 ? 2 : level == 1 ? 3 : 7;
        int bestCol = -1, best = Integer.MIN_VALUE;
        for (int col : ORDER) {
            int r = rowFor(b, col);
            if (r < 0) continue;
            b[r * COLS + col] = PHONE;
            int sc = -negamax(b, depth - 1, -Integer.MAX_VALUE, Integer.MAX_VALUE, YOU);
            b[r * COLS + col] = 0;
            if (sc > best || (sc == best && rnd.nextInt(3) == 0)) {
                best = sc;
                bestCol = col;
            }
        }
        return bestCol;
    }

    /** Score for {@code who}, looking {@code depth} moves ahead. */
    private static int negamax(int[] b, int depth, int alpha, int beta, int who) {
        int[] w = fourInARow(b);
        if (w != null) return -(100000 + depth);   // the one who just moved won
        boolean full = true;
        for (int col = 0; col < COLS; col++) if (b[col] == 0) full = false;
        if (full) return 0;
        if (depth == 0) return score(b, who);
        int best = -Integer.MAX_VALUE;
        for (int col : ORDER) {
            int r = rowFor(b, col);
            if (r < 0) continue;
            b[r * COLS + col] = who;
            int sc = -negamax(b, depth - 1, -beta, -alpha, who == YOU ? PHONE : YOU);
            b[r * COLS + col] = 0;
            if (sc > best) best = sc;
            if (best > alpha) alpha = best;
            if (alpha >= beta) break;
        }
        return best;
    }

    /** How good the board looks for {@code who}: rows of 2 and 3 with room to finish, and the middle column. */
    private static int score(int[] b, int who) {
        int other = who == YOU ? PHONE : YOU, s = 0;
        for (int r = 0; r < ROWS; r++) if (b[r * COLS + 3] == who) s += 3;
        else if (b[r * COLS + 3] == other) s -= 3;
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < ROWS; r++)
            for (int col = 0; col < COLS; col++)
                for (int[] d : dirs) {
                    int er = r + d[0] * 3, ec = col + d[1] * 3;
                    if (er < 0 || er >= ROWS || ec < 0 || ec >= COLS) continue;
                    int mine = 0, theirs = 0;
                    for (int k = 0; k < 4; k++) {
                        int v = b[(r + d[0] * k) * COLS + col + d[1] * k];
                        if (v == who) mine++;
                        else if (v == other) theirs++;
                    }
                    if (theirs == 0) s += mine == 3 ? 5 : mine == 2 ? 2 : 0;
                    if (mine == 0) s -= theirs == 3 ? 4 : 0;
                }
        return s;
    }

    /** The four cells of a line of four, or null. */
    private static int[] fourInARow(int[] b) {
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < ROWS; r++)
            for (int col = 0; col < COLS; col++) {
                int v = b[r * COLS + col];
                if (v == 0) continue;
                for (int[] d : dirs) {
                    int er = r + d[0] * 3, ec = col + d[1] * 3;
                    if (er < 0 || er >= ROWS || ec < 0 || ec >= COLS) continue;
                    boolean all = true;
                    for (int k = 1; k < 4 && all; k++) if (b[(r + d[0] * k) * COLS + col + d[1] * k] != v) all = false;
                    if (all) return new int[]{r * COLS + col, (r + d[0]) * COLS + col + d[1], (r + d[0] * 2) * COLS + col + d[1] * 2, er * COLS + ec};
                }
            }
        return null;
    }
}
