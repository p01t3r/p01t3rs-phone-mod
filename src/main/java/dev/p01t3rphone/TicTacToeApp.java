package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.util.Util;

/** Tic Tac Toe against the phone: you're X. Easy, Medium or Hard (Hard never loses). Who starts takes turns. */
final class TicTacToeApp {
    private static final String GAME = "tictactoe";
    private static final int[][] LINES = {{0, 1, 2}, {3, 4, 5}, {6, 7, 8}, {0, 3, 6}, {1, 4, 7}, {2, 5, 8}, {0, 4, 8}, {2, 4, 6}};
    private static final int YOU = 1, PHONE = 2;
    private static final int X_COLOR = 0xFF4FA3F7, O_COLOR = 0xFFF27B5B;

    private static final int[] board = new int[9];
    private static int turn = YOU;
    private static boolean youStartNext = true;   // you start the first game
    private static int[] winLine;
    private static boolean over;
    private static long phoneAt, overAt;
    private static final long[] placedAt = new long[9];

    private TicTacToeApp() {
    }

    static void reset() {
    }

    private static void newGame() {
        java.util.Arrays.fill(board, 0);
        winLine = null;
        over = false;
        turn = youStartNext ? YOU : PHONE;
        youStartNext = !youStartNext;
        phoneAt = Util.getMillis() + 500;
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        long now = Util.getMillis();
        if (!started) {
            started = true;
            newGame();
        }
        GameKit.header(c, "Tic Tac Toe", "");
        BoardGames.levelButton(c, GAME);
        if (!over && turn == PHONE && now >= phoneAt) phoneMove(now);

        boolean land = W > H;
        float room = land ? Math.min(W * 0.55F, H - 31 - 10) : Math.min(W - 24, H - 31 - 56);
        float s = (float) Math.floor(room / 3) * 3, cell = s / 3;
        float bx = land ? Math.round((W * 0.55F - s) / 2) : Math.round((W - s) / 2), by = land ? Math.round(31 + (H - 31 - s) / 2) : 31 + 10;
        // the # lines
        for (int i = 1; i < 3; i++) {
            c.fill(bx + i * cell - 1, by, bx + i * cell + 1, by + s, Theme.line, 1);
            c.fill(bx, by + i * cell - 1, bx + s, by + i * cell + 1, Theme.line, 1);
        }
        float mark = Math.min(cell - 8, 32);
        for (int i = 0; i < 9; i++) {
            float cx = bx + (i % 3 + 0.5F) * cell, cy = by + (i / 3 + 0.5F) * cell;
            if (board[i] != 0) {
                float k = Math.min(1, (now - placedAt[i]) / 120F), m = mark * (0.6F + 0.4F * k);   // pops in
                c.tinted(board[i] == YOU ? Tex.TTT_X : Tex.TTT_O, cx - m / 2, cy - m / 2, m, m, board[i] == YOU ? X_COLOR : O_COLOR, 2);
            } else if (!over && turn == YOU) {
                float x0 = bx + (i % 3) * cell, y0 = by + (i / 3) * cell;
                if (PhoneUI.hover(x0, y0, x0 + cell, y0 + cell)) c.tinted(Tex.TTT_X, cx - mark / 2, cy - mark / 2, mark, mark, 0x55000000 | (X_COLOR & 0xFFFFFF), 2);
                int at = i;
                c.hit(x0, y0, x0 + cell, y0 + cell, p -> place(at, YOU));
            }
        }
        if (winLine != null) {
            float ax = bx + (winLine[0] % 3 + 0.5F) * cell, ay = by + (winLine[0] / 3 + 0.5F) * cell;
            float zx = bx + (winLine[2] % 3 + 0.5F) * cell, zy = by + (winLine[2] / 3 + 0.5F) * cell;
            float k = Math.min(1, (now - overAt) / 250F);
            BoardGames.line(c, ax, ay, ax + (zx - ax) * k, ay + (zy - ay) * k, 3, 0xFFFFFFFF, 3);
        }
        // under the board (or beside it, sideways)
        float ix = land ? W * 0.55F + (W * 0.45F) / 2 : W / 2F, iy = land ? 31 + (H - 31) / 2F - 14 : by + s + 10;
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
        if (over && now - overAt > 300) c.hit(0, 31, W, H, p -> newGame());
    }

    private static boolean started;

    private static void place(int at, int who) {
        if (over || board[at] != 0 || turn != who) return;
        board[at] = who;
        placedAt[at] = Util.getMillis();
        Sfx.play("block.note_block.hat", who == YOU ? 1.4F : 1.0F, 0.6F);
        winLine = winner(board);
        boolean full = true;
        for (int v : board) if (v == 0) full = false;
        if (winLine != null || full) {
            over = true;
            overAt = Util.getMillis();
            int r = result();
            BoardGames.result(GAME, r);
            Sfx.play(r == BoardGames.WIN ? "entity.player.levelup" : "block.note_block.bass", r == BoardGames.LOSS ? 0.7F : 1.2F, 0.6F);
            return;
        }
        turn = who == YOU ? PHONE : YOU;
        if (turn == PHONE) phoneAt = Util.getMillis() + 350 + ThreadLocalRandom.current().nextInt(250);
    }

    private static int result() {
        if (winLine == null) return BoardGames.DRAW;
        return board[winLine[0]] == YOU ? BoardGames.WIN : BoardGames.LOSS;
    }

    private static int[] winner(int[] b) {
        for (int[] l : LINES) if (b[l[0]] != 0 && b[l[0]] == b[l[1]] && b[l[1]] == b[l[2]]) return l;
        return null;
    }

    private static void phoneMove(long now) {
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < 9; i++) if (board[i] == 0) free.add(i);
        if (free.isEmpty()) return;
        int level = BoardGames.level(GAME);
        double randomChance = level == 0 ? 0.6 : level == 1 ? 0.35 : 0;
        int pick;
        if (ThreadLocalRandom.current().nextDouble() < randomChance) pick = free.get(ThreadLocalRandom.current().nextInt(free.size()));
        else pick = best();
        place(pick, PHONE);
    }

    /** The phone's best square (minimax: perfect play), ties picked at random. */
    private static int best() {
        int bestScore = Integer.MIN_VALUE;
        List<Integer> bests = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            if (board[i] != 0) continue;
            board[i] = PHONE;
            int sc = minimax(YOU, 1);
            board[i] = 0;
            if (sc > bestScore) {
                bestScore = sc;
                bests.clear();
            }
            if (sc == bestScore) bests.add(i);
        }
        return bests.get(ThreadLocalRandom.current().nextInt(bests.size()));
    }

    private static int minimax(int toMove, int depth) {
        int[] w = winner(board);
        if (w != null) return board[w[0]] == PHONE ? 10 - depth : depth - 10;
        boolean any = false;
        int best = toMove == PHONE ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        for (int i = 0; i < 9; i++) {
            if (board[i] != 0) continue;
            any = true;
            board[i] = toMove;
            int sc = minimax(toMove == PHONE ? YOU : PHONE, depth + 1);
            board[i] = 0;
            best = toMove == PHONE ? Math.max(best, sc) : Math.min(best, sc);
        }
        return any ? best : 0;
    }
}
