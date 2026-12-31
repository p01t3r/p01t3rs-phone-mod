package dev.p01t3rphone;

import java.util.Random;

/**
 * The phone's chess player: alpha-beta search with captures searched out to the end, piece-square evaluation, and
 * three strengths. Easy looks one move ahead and plays loosely; Medium looks two ahead and isn't too careful; Hard thinks for up to a
 * second and a half, as deep as it gets.
 */
final class ChessAI {
    static final int EASY = 0, MEDIUM = 1, HARD = 2;
    private static final int INF = 1_000_000, MATE = 30_000;
    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};

    // piece-square tables, from white's side, a8 first (as a board is drawn)
    private static final int[][] PST = {
            {},
            {0, 0, 0, 0, 0, 0, 0, 0, 50, 50, 50, 50, 50, 50, 50, 50, 10, 10, 20, 30, 30, 20, 10, 10, 5, 5, 10, 25, 25, 10, 5, 5,
                    0, 0, 0, 20, 20, 0, 0, 0, 5, -5, -10, 0, 0, -10, -5, 5, 5, 10, 10, -20, -20, 10, 10, 5, 0, 0, 0, 0, 0, 0, 0, 0},
            {-50, -40, -30, -30, -30, -30, -40, -50, -40, -20, 0, 0, 0, 0, -20, -40, -30, 0, 10, 15, 15, 10, 0, -30, -30, 5, 15, 20, 20, 15, 5, -30,
                    -30, 0, 15, 20, 20, 15, 0, -30, -30, 5, 10, 15, 15, 10, 5, -30, -40, -20, 0, 5, 5, 0, -20, -40, -50, -40, -30, -30, -30, -30, -40, -50},
            {-20, -10, -10, -10, -10, -10, -10, -20, -10, 0, 0, 0, 0, 0, 0, -10, -10, 0, 5, 10, 10, 5, 0, -10, -10, 5, 5, 10, 10, 5, 5, -10,
                    -10, 0, 10, 10, 10, 10, 0, -10, -10, 10, 10, 10, 10, 10, 10, -10, -10, 5, 0, 0, 0, 0, 5, -10, -20, -10, -10, -10, -10, -10, -10, -20},
            {0, 0, 0, 0, 0, 0, 0, 0, 5, 10, 10, 10, 10, 10, 10, 5, -5, 0, 0, 0, 0, 0, 0, -5, -5, 0, 0, 0, 0, 0, 0, -5,
                    -5, 0, 0, 0, 0, 0, 0, -5, -5, 0, 0, 0, 0, 0, 0, -5, -5, 0, 0, 0, 0, 0, 0, -5, 0, 0, 0, 5, 5, 0, 0, 0},
            {-20, -10, -10, -5, -5, -10, -10, -20, -10, 0, 0, 0, 0, 0, 0, -10, -10, 0, 5, 5, 5, 5, 0, -10, -5, 0, 5, 5, 5, 5, 0, -5,
                    0, 0, 5, 5, 5, 5, 0, -5, -10, 5, 5, 5, 5, 5, 0, -10, -10, 0, 5, 0, 0, 0, 0, -10, -20, -10, -10, -5, -5, -10, -10, -20},
            {-30, -40, -40, -50, -50, -40, -40, -30, -30, -40, -40, -50, -50, -40, -40, -30, -30, -40, -40, -50, -50, -40, -40, -30, -30, -40, -40, -50, -50, -40, -40, -30,
                    -20, -30, -30, -40, -40, -30, -30, -20, -10, -20, -20, -20, -20, -20, -20, -10, 20, 20, 0, 0, 0, 0, 20, 20, 20, 30, 10, 0, 0, 10, 30, 20}};
    private static final int[] KING_END = {-50, -40, -30, -20, -20, -30, -40, -50, -30, -20, -10, 0, 0, -10, -20, -30, -30, -10, 20, 30, 30, 20, -10, -30,
            -30, -10, 30, 40, 40, 30, -10, -30, -30, -10, 30, 40, 40, 30, -10, -30, -30, -10, 20, 30, 30, 20, -10, -30, -30, -30, 0, 0, 0, 0, -30, -30,
            -50, -30, -30, -30, -30, -30, -30, -50};

    private final ChessGame g;
    private final int level;
    private final java.util.concurrent.atomic.AtomicBoolean stop;
    private final Random rng = new Random();
    private long deadline;
    private boolean aborted;
    private long nodes;
    private final int[][] killers = new int[128][2];
    private final int[][] moveBuf = new int[128][256], scoreBuf = new int[128][256];
    // a small table of best moves seen (ordering)
    private static final int TT = 1 << 18;
    private final long[] ttKey = new long[TT];
    private final int[] ttMove = new int[TT];

    private ChessAI(ChessGame g, int level, java.util.concurrent.atomic.AtomicBoolean stop) {
        this.g = g;
        this.level = level;
        this.stop = stop;
    }

    /** The move to play here (0 if there's none), thinking on a copy of the game. */
    static int think(ChessGame game, int level, java.util.concurrent.atomic.AtomicBoolean stop) {
        return new ChessAI(game.copy(), level, stop).run();
    }

    // ------------------------------------------------------------------ evaluation

    /** Score for the side to move, in centipawns. */
    int eval() {
        int[] sq = g.sq;
        int score = 0, heavy = 0;
        for (int s = 0; s < 64; s++) {
            int t = Math.abs(sq[s]);
            if (t >= N_ && t <= Q_) heavy += VALUE[t];
        }
        boolean endgame = heavy <= 1300;
        int bishopsW = 0, bishopsB = 0;
        for (int s = 0; s < 64; s++) {
            int p = sq[s];
            if (p == 0) continue;
            int t = Math.abs(p), idx = p > 0 ? (7 - ChessGame.rank(s)) * 8 + ChessGame.file(s) : ChessGame.rank(s) * 8 + ChessGame.file(s);
            int v = VALUE[t] + (t == ChessGame.K && endgame ? KING_END[idx] : PST[t][idx]);
            score += p > 0 ? v : -v;
            if (p == ChessGame.B) bishopsW++;
            if (p == -ChessGame.B) bishopsB++;
        }
        if (bishopsW >= 2) score += 30;
        if (bishopsB >= 2) score -= 30;
        return score * g.side;
    }

    private static final int N_ = ChessGame.N, Q_ = ChessGame.Q;

    // ------------------------------------------------------------------ search

    private int run() {
        int[] root = new int[256];
        int n = g.legal(root);
        if (n == 0) return 0;
        if (n == 1) return root[0];
        long now = System.currentTimeMillis();
        int maxDepth = switch (level) {
            case EASY -> 1;
            case MEDIUM -> 2;
            default -> 64;
        };
        deadline = now + (level == HARD ? 1500 : level == MEDIUM ? 1200 : 400);
        int noise = level == EASY ? 160 : level == MEDIUM ? 70 : g.ply < 8 ? 8 : 0;   // looseness (and a little variety early on)
        int[] scores = new int[n];
        int best = root[0];
        for (int depth = 1; depth <= maxDepth; depth++) {
            int alpha = -INF, bestHere = 0, bestScore = -INF;
            order(root, n, 0, ttMove[(int) (g.hash & (TT - 1))]);
            if (depth > 1) {   // last iteration's best first
                for (int i = 0; i < n; i++)
                    if (root[i] == best) {
                        root[i] = root[0];
                        root[0] = best;
                        break;
                    }
            }
            for (int i = 0; i < n; i++) {
                int m = root[i];
                g.make(m);
                int s = -search(depth - 1, -INF, -alpha + noise + 1, 1);
                g.unmake(m);
                if (aborted) break;
                int noisy = s + (noise > 0 ? rng.nextInt(2 * noise + 1) - noise : 0);
                scores[i] = noisy;
                if (noisy > bestScore) {
                    bestScore = noisy;
                    bestHere = m;
                }
                if (s > alpha && noise == 0) alpha = s;
            }
            if (aborted) break;
            best = bestHere;
            if (bestScore > MATE - 200) break;   // found a mate: no need to look further
            if (System.currentTimeMillis() > deadline) break;
        }
        // Easy now and then just plays something reasonable-looking instead
        if (level == EASY && rng.nextInt(6) == 0) {
            int pick = root[rng.nextInt(n)];
            g.make(pick);
            boolean hangsMate = false;
            int[] replies = new int[256];
            int rn = g.legal(replies);
            for (int i = 0; i < rn && !hangsMate; i++) {   // never walk into mate in one
                g.make(replies[i]);
                if (g.legal(new int[256]) == 0 && g.inCheck()) hangsMate = true;
                g.unmake(replies[i]);
            }
            g.unmake(pick);
            if (!hangsMate) best = pick;
        }
        return best;
    }

    private boolean timeUp() {
        if ((++nodes & 2047) == 0 && (System.currentTimeMillis() > deadline + (level == HARD ? 0 : 3000) || stop.get())) aborted = true;
        return aborted;
    }

    private int search(int depth, int alpha, int beta, int ply) {
        if (timeUp()) return 0;
        if (g.halfmove >= 100 || g.repeats() >= 2) return 0;   // a repeat is as good as a draw
        if (ply >= 100) return eval();
        boolean check = g.inCheck();
        if (check) depth++;   // look a bit further out of checks
        if (depth <= 0) return quiesce(alpha, beta, ply);
        int[] moves = moveBuf[Math.min(ply, 127)];
        int n = g.pseudo(moves, false);
        int slot = (int) (g.hash & (TT - 1));
        order(moves, n, ply, ttKey[slot] == g.hash ? ttMove[slot] : 0);
        int legal = 0, best = 0, bestScore = -INF;
        for (int i = 0; i < n; i++) {
            int m = moves[i];
            if (!g.make(m)) {
                g.unmake(m);
                continue;
            }
            legal++;
            int s = -search(depth - 1, -beta, -alpha, ply + 1);
            g.unmake(m);
            if (aborted) return 0;
            if (s > bestScore) {
                bestScore = s;
                best = m;
            }
            if (s > alpha) alpha = s;
            if (alpha >= beta) {
                if (g.sq[ChessGame.to(m)] == 0 && ply < 128) {   // a quiet move that cut off: try it early elsewhere
                    killers[ply][1] = killers[ply][0];
                    killers[ply][0] = m;
                }
                break;
            }
        }
        if (legal == 0) return check ? -MATE + ply : 0;
        ttKey[slot] = g.hash;
        ttMove[slot] = best;
        return bestScore;
    }

    private int quiesce(int alpha, int beta, int ply) {
        if (timeUp()) return 0;
        int stand = eval();
        if (stand >= beta) return stand;
        if (stand > alpha) alpha = stand;
        if (ply >= 120) return stand;
        int[] moves = moveBuf[Math.min(ply, 127)];
        int n = g.pseudo(moves, true);
        order(moves, n, ply, 0);
        for (int i = 0; i < n; i++) {
            int m = moves[i];
            if (!g.make(m)) {
                g.unmake(m);
                continue;
            }
            int s = -quiesce(-beta, -alpha, ply + 1);
            g.unmake(m);
            if (aborted) return 0;
            if (s >= beta) return s;
            if (s > alpha) alpha = s;
        }
        return alpha;
    }

    /** Best guesses first: the remembered move, winning captures, queening, killers. */
    private void order(int[] moves, int n, int ply, int hint) {
        int[] sc = scoreBuf[Math.min(ply, 127)];
        for (int i = 0; i < n; i++) {
            int m = moves[i], s = 0;
            if (m == hint) s = 1_000_000;
            else {
                int victim = Math.abs(g.sq[ChessGame.to(m)]), attacker = Math.abs(g.sq[ChessGame.from(m)]);
                if ((ChessGame.flags(m) & ChessGame.EP) != 0) victim = ChessGame.P;
                if (victim != 0) s = 100_000 + VALUE[victim] * 10 - VALUE[attacker] / 10;
                if (ChessGame.promo(m) != 0) s += 90_000 + ChessGame.promo(m);
                if (s == 0 && ply < 128 && (m == killers[ply][0] || m == killers[ply][1])) s = 50_000;
            }
            sc[i] = s;
        }
        for (int i = 1; i < n; i++) {   // insertion sort, highest first
            int m = moves[i], s = sc[i], j = i - 1;
            while (j >= 0 && sc[j] < s) {
                moves[j + 1] = moves[j];
                sc[j + 1] = sc[j];
                j--;
            }
            moves[j + 1] = m;
            sc[j + 1] = s;
        }
    }
}
