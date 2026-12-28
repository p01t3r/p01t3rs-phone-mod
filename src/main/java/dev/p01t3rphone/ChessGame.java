package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;

/**
 * Chess rules: the board, legal moves (castling, en passant, promotion), check, mate, and draws (stalemate, fifty
 * moves, threefold repetition, not enough to mate). Squares are 0..63, a1 = 0, h1 = 7, a8 = 56. Pieces are
 * 1..6 (pawn, knight, bishop, rook, queen, king) for white and negative for black.
 */
final class ChessGame {
    static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;
    static final int EP = 1, CASTLE = 2, DOUBLE = 4;   // move flags
    static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    final int[] sq = new int[64];
    int side = 1;          // 1 white, -1 black to move
    int castling;          // 1 white short, 2 white long, 4 black short, 8 black long
    int ep = -1;           // en passant target square
    int halfmove, fullmove = 1;
    long hash;
    final long[] history = new long[2048];   // hashes of earlier positions (repetitions)
    int ply;

    // the undo stack
    private final int[] uCaptured = new int[2048], uCastling = new int[2048], uEp = new int[2048], uHalf = new int[2048];
    private final long[] uHash = new long[2048];
    private int depth;

    // ------------------------------------------------------------------ moves

    static int move(int from, int to, int promo, int flags) {
        return from | to << 6 | promo << 12 | flags << 16;
    }

    static int from(int m) {
        return m & 63;
    }

    static int to(int m) {
        return m >> 6 & 63;
    }

    static int promo(int m) {
        return m >> 12 & 7;
    }

    static int flags(int m) {
        return m >> 16 & 7;
    }

    static int file(int s) {
        return s & 7;
    }

    static int rank(int s) {
        return s >> 3;
    }

    static String name(int s) {
        return "" + (char) ('a' + file(s)) + (char) ('1' + rank(s));
    }

    /** "e2e4", "e7e8q". */
    static String uci(int m) {
        String s = name(from(m)) + name(to(m));
        return promo(m) == 0 ? s : s + " nbrq".charAt(promo(m) - 1);
    }

    // ------------------------------------------------------------------ hashing

    private static final long[][] Z = new long[13][64];
    private static final long[] ZC = new long[16], ZE = new long[8];
    private static final long ZS;

    static {
        java.util.Random r = new java.util.Random(0x5EED);
        for (long[] a : Z) for (int i = 0; i < 64; i++) a[i] = r.nextLong();
        for (int i = 0; i < 16; i++) ZC[i] = r.nextLong();
        for (int i = 0; i < 8; i++) ZE[i] = r.nextLong();
        ZS = r.nextLong();
    }

    private static long z(int piece, int s) {
        return Z[piece + 6][s];
    }

    private long computeHash() {
        long h = 0;
        for (int s = 0; s < 64; s++) if (sq[s] != 0) h ^= z(sq[s], s);
        h ^= ZC[castling];
        if (ep >= 0) h ^= ZE[file(ep)];
        if (side < 0) h ^= ZS;
        return h;
    }

    // ------------------------------------------------------------------ FEN

    static ChessGame fromFen(String fen) {
        ChessGame g = new ChessGame();
        String[] f = fen.trim().split("\\s+");
        int r = 7, c = 0;
        for (char ch : f[0].toCharArray()) {
            if (ch == '/') {
                r--;
                c = 0;
            } else if (Character.isDigit(ch)) c += ch - '0';
            else {
                int t = "pnbrqk".indexOf(Character.toLowerCase(ch)) + 1;
                g.sq[r * 8 + c] = Character.isUpperCase(ch) ? t : -t;
                c++;
            }
        }
        g.side = f.length > 1 && f[1].equals("b") ? -1 : 1;
        g.castling = 0;
        if (f.length > 2) for (char ch : f[2].toCharArray()) g.castling |= ch == 'K' ? 1 : ch == 'Q' ? 2 : ch == 'k' ? 4 : ch == 'q' ? 8 : 0;
        g.ep = f.length > 3 && !f[3].equals("-") ? (f[3].charAt(0) - 'a') + (f[3].charAt(1) - '1') * 8 : -1;
        g.halfmove = f.length > 4 ? Integer.parseInt(f[4]) : 0;
        g.fullmove = f.length > 5 ? Integer.parseInt(f[5]) : 1;
        g.hash = g.computeHash();
        return g;
    }

    ChessGame copy() {
        ChessGame g = new ChessGame();
        System.arraycopy(sq, 0, g.sq, 0, 64);
        g.side = side;
        g.castling = castling;
        g.ep = ep;
        g.halfmove = halfmove;
        g.fullmove = fullmove;
        g.hash = hash;
        System.arraycopy(history, 0, g.history, 0, ply);
        g.ply = ply;
        return g;
    }

    // ------------------------------------------------------------------ attacks

    private static final int[] KN = {6, 10, 15, 17, -6, -10, -15, -17}, KF = {-2, 2, -1, 1, 2, -2, 1, -1};   // knight jumps and their file change
    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** Is square s attacked by side {@code by}? */
    boolean attacked(int s, int by) {
        int f = file(s), r = rank(s);
        // pawns
        int pr = r - by;
        if (pr >= 0 && pr < 8) {
            if (f > 0 && sq[pr * 8 + f - 1] == by * P) return true;
            if (f < 7 && sq[pr * 8 + f + 1] == by * P) return true;
        }
        // knights
        for (int i = 0; i < 8; i++) {
            int t = s + KN[i], tf = f + KF[i];
            if (t >= 0 && t < 64 && tf >= 0 && tf < 8 && Math.abs(rank(t) - r) <= 2 && sq[t] == by * N) return true;
        }
        // kings
        for (int[] d : DIRS) {
            int tf = f + d[0], tr = r + d[1];
            if (tf >= 0 && tf < 8 && tr >= 0 && tr < 8 && sq[tr * 8 + tf] == by * K) return true;
        }
        // sliders
        for (int i = 0; i < 8; i++) {
            int[] d = DIRS[i];
            int tf = f + d[0], tr = r + d[1];
            while (tf >= 0 && tf < 8 && tr >= 0 && tr < 8) {
                int p = sq[tr * 8 + tf];
                if (p != 0) {
                    if (p * by > 0) {
                        int t = p * by;
                        if (t == Q || (i < 4 ? t == R : t == B)) return true;
                    }
                    break;
                }
                tf += d[0];
                tr += d[1];
            }
        }
        return false;
    }

    int king(int s) {
        for (int i = 0; i < 64; i++) if (sq[i] == s * K) return i;
        return -1;
    }

    boolean inCheck() {
        int k = king(side);
        return k >= 0 && attacked(k, -side);
    }

    // ------------------------------------------------------------------ generation

    /** Moves that may leave your own king in check; {@code captures} only: captures and queening. */
    int pseudo(int[] out, boolean captures) {
        int n = 0, s = side;
        for (int from = 0; from < 64; from++) {
            int p = sq[from];
            if (p * s <= 0) continue;
            int t = p * s, f = file(from), r = rank(from);
            if (t == P) {
                int r1 = r + s, last = s > 0 ? 7 : 0, startRank = s > 0 ? 1 : 6;
                if (r1 < 0 || r1 > 7) continue;
                int one = r1 * 8 + f;
                if (sq[one] == 0) {
                    if (r1 == last) n = promos(out, n, from, one, 0);
                    else if (!captures) {
                        out[n++] = move(from, one, 0, 0);
                        int two = one + 8 * s;
                        if (r == startRank && sq[two] == 0) out[n++] = move(from, two, 0, DOUBLE);
                    }
                }
                for (int df = -1; df <= 1; df += 2) {
                    int tf = f + df;
                    if (tf < 0 || tf > 7) continue;
                    int to = r1 * 8 + tf;
                    if (sq[to] * s < 0) {
                        if (r1 == last) n = promos(out, n, from, to, 0);
                        else out[n++] = move(from, to, 0, 0);
                    } else if (to == ep) out[n++] = move(from, to, 0, EP);
                }
            } else if (t == N) {
                for (int i = 0; i < 8; i++) {
                    int to = from + KN[i], tf = f + KF[i];
                    if (to < 0 || to > 63 || tf < 0 || tf > 7 || Math.abs(rank(to) - r) > 2) continue;
                    if (sq[to] * s > 0) continue;
                    if (captures && sq[to] == 0) continue;
                    out[n++] = move(from, to, 0, 0);
                }
            } else if (t == K) {
                for (int[] d : DIRS) {
                    int tf = f + d[0], tr = r + d[1];
                    if (tf < 0 || tf > 7 || tr < 0 || tr > 7) continue;
                    int to = tr * 8 + tf;
                    if (sq[to] * s > 0 || captures && sq[to] == 0) continue;
                    out[n++] = move(from, to, 0, 0);
                }
                if (!captures) n = castles(out, n, from);
            } else {
                int d0 = t == B ? 4 : 0, d1 = t == R ? 4 : 8;
                for (int i = d0; i < d1; i++) {
                    int[] d = DIRS[i];
                    int tf = f + d[0], tr = r + d[1];
                    while (tf >= 0 && tf < 8 && tr >= 0 && tr < 8) {
                        int to = tr * 8 + tf, q = sq[to];
                        if (q * s > 0) break;
                        if (!captures || q != 0) out[n++] = move(from, to, 0, 0);
                        if (q != 0) break;
                        tf += d[0];
                        tr += d[1];
                    }
                }
            }
        }
        return n;
    }

    private static int promos(int[] out, int n, int from, int to, int flags) {
        for (int p = Q; p >= N; p--) out[n++] = move(from, to, p, flags);
        return n;
    }

    private int castles(int[] out, int n, int from) {
        int s = side, home = s > 0 ? 4 : 60;
        if (from != home || attacked(home, -s)) return n;
        int shortBit = s > 0 ? 1 : 4, longBit = s > 0 ? 2 : 8;
        if ((castling & shortBit) != 0 && sq[home + 1] == 0 && sq[home + 2] == 0 && sq[home + 3] == s * R
                && !attacked(home + 1, -s) && !attacked(home + 2, -s)) out[n++] = move(home, home + 2, 0, CASTLE);
        if ((castling & longBit) != 0 && sq[home - 1] == 0 && sq[home - 2] == 0 && sq[home - 3] == 0 && sq[home - 4] == s * R
                && !attacked(home - 1, -s) && !attacked(home - 2, -s)) out[n++] = move(home, home - 2, 0, CASTLE);
        return n;
    }

    /** Legal moves. */
    int legal(int[] out) {
        int[] tmp = new int[256];
        int n = pseudo(tmp, false), k = 0;
        for (int i = 0; i < n; i++) {
            if (make(tmp[i])) {
                out[k++] = tmp[i];
            }
            unmake(tmp[i]);
        }
        return k;
    }

    List<Integer> legalList() {
        int[] m = new int[256];
        int n = legal(m);
        List<Integer> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(m[i]);
        return out;
    }

    // ------------------------------------------------------------------ make / unmake

    // castling rights lost when a square is moved from or to
    private static final int[] KEEP = new int[64];

    static {
        java.util.Arrays.fill(KEEP, 15);
        KEEP[4] = 15 & ~3;
        KEEP[0] = 15 & ~2;
        KEEP[7] = 15 & ~1;
        KEEP[60] = 15 & ~12;
        KEEP[56] = 15 & ~8;
        KEEP[63] = 15 & ~4;
    }

    /** Plays a move; false if it leaves your own king in check (call unmake either way). */
    boolean make(int m) {
        int from = from(m), to = to(m), fl = flags(m), s = side, p = sq[from];
        uCaptured[depth] = sq[to];
        uCastling[depth] = castling;
        uEp[depth] = ep;
        uHalf[depth] = halfmove;
        uHash[depth] = hash;
        depth++;
        history[ply++] = hash;

        long h = hash ^ ZC[castling];
        if (ep >= 0) h ^= ZE[file(ep)];
        int captured = sq[to];
        if (captured != 0) h ^= z(captured, to);
        h ^= z(p, from);
        sq[from] = 0;
        int placed = promo(m) != 0 ? s * promo(m) : p;
        sq[to] = placed;
        h ^= z(placed, to);
        if ((fl & EP) != 0) {
            int cap = to - 8 * s;
            h ^= z(sq[cap], cap);
            uCaptured[depth - 1] = sq[cap];
            sq[cap] = 0;
        }
        if ((fl & CASTLE) != 0) {
            int rf = to > from ? to + 1 : to - 2, rt = to > from ? to - 1 : to + 1;
            h ^= z(sq[rf], rf) ^ z(sq[rf], rt);
            sq[rt] = sq[rf];
            sq[rf] = 0;
        }
        castling &= KEEP[from] & KEEP[to];
        ep = (fl & DOUBLE) != 0 ? (from + to) / 2 : -1;
        halfmove = Math.abs(p) == P || captured != 0 || (fl & EP) != 0 ? 0 : halfmove + 1;
        if (s < 0) fullmove++;
        side = -s;
        h ^= ZC[castling] ^ ZS;
        if (ep >= 0) h ^= ZE[file(ep)];
        hash = h;
        int k = king(s);
        return k < 0 || !attacked(k, -s);
    }

    void unmake(int m) {
        depth--;
        ply--;
        int from = from(m), to = to(m), fl = flags(m);
        side = -side;
        int s = side;
        int moved = promo(m) != 0 ? s * P : sq[to];
        sq[from] = moved;
        if ((fl & EP) != 0) {
            sq[to] = 0;
            sq[to - 8 * s] = uCaptured[depth];
        } else sq[to] = uCaptured[depth];
        if ((fl & CASTLE) != 0) {
            int rf = to > from ? to + 1 : to - 2, rt = to > from ? to - 1 : to + 1;
            sq[rf] = sq[rt];
            sq[rt] = 0;
        }
        castling = uCastling[depth];
        ep = uEp[depth];
        halfmove = uHalf[depth];
        hash = uHash[depth];
        if (s < 0) fullmove--;
    }

    /** Plays a legal move for good (the game's record). */
    void play(int m) {
        make(m);
        depth = 0;   // no undoing through the stack: the app replays from the start instead
    }

    // ------------------------------------------------------------------ the end

    enum End { NONE, MATE, STALEMATE, FIFTY, REPETITION, MATERIAL }

    /** How many times this position has been seen (counting now). */
    int repeats() {
        int n = 1;
        for (int i = ply - 2; i >= 0 && i >= ply - halfmove; i -= 2) if (history[i] == hash) n++;
        return n;
    }

    boolean insufficient() {
        int minors = 0, bishopsLight = 0, bishopsDark = 0;
        for (int s = 0; s < 64; s++) {
            int t = Math.abs(sq[s]);
            if (t == P || t == R || t == Q) return false;
            if (t == N) minors++;
            if (t == B) {
                minors++;
                if ((file(s) + rank(s)) % 2 == 0) bishopsDark++;
                else bishopsLight++;
            }
        }
        if (minors <= 1) return true;
        return minors == bishopsDark || minors == bishopsLight;   // only bishops, all on one colour
    }

    End end() {
        if (legal(new int[256]) == 0) return inCheck() ? End.MATE : End.STALEMATE;
        if (halfmove >= 100) return End.FIFTY;
        if (repeats() >= 3) return End.REPETITION;
        if (insufficient()) return End.MATERIAL;
        return End.NONE;
    }

    // ------------------------------------------------------------------ notation

    /** Standard notation for a legal move in this position ("Nf3", "exd5", "O-O", "e8=Q+"). */
    String san(int m) {
        int from = from(m), to = to(m), t = Math.abs(sq[from]);
        String s;
        if ((flags(m) & CASTLE) != 0) s = to > from ? "O-O" : "O-O-O";
        else {
            boolean cap = sq[to] != 0 || (flags(m) & EP) != 0;
            StringBuilder b = new StringBuilder();
            if (t == P) {
                if (cap) b.append((char) ('a' + file(from)));
            } else {
                b.append(" PNBRQK".charAt(t));
                // another of the same piece could go there too: say which
                boolean sameFile = false, sameRank = false, other = false;
                for (int o : legalList()) {
                    if (o == m || to(o) != to || from(o) == from || Math.abs(sq[from(o)]) != t) continue;
                    other = true;
                    if (file(from(o)) == file(from)) sameFile = true;
                    if (rank(from(o)) == rank(from)) sameRank = true;
                }
                if (other) {
                    if (!sameFile) b.append((char) ('a' + file(from)));
                    else if (!sameRank) b.append((char) ('1' + rank(from)));
                    else b.append(name(from));
                }
            }
            if (cap) b.append('x');
            b.append(name(to));
            if (promo(m) != 0) b.append('=').append(" PNBRQK".charAt(promo(m)));
            s = b.toString();
        }
        make(m);
        boolean check = inCheck();
        boolean mate = check && legal(new int[256]) == 0;
        unmake(m);
        return s + (mate ? "#" : check ? "+" : "");
    }

    /** A legal move from "e2e4" / "e7e8q", or 0. */
    int parse(String uci) {
        for (int m : legalList()) if (uci(m).equals(uci)) return m;
        return 0;
    }
}
