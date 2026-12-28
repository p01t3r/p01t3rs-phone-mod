package dev.p01t3rphone;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Chess against the phone, Easy, Medium or Hard. Click a piece then where it goes (or drag it). The game is saved
 * after every move in config/p01t3rphone_chess.json, so it carries on after closing the app or the game; the phone
 * also finishes its move with the app closed.
 */
final class ChessApp {
    private static final String[] LEVELS = {"Easy", "Medium", "Hard"};
    private static final int LIGHT = 0xFFEBECD0, DARK = 0xFF779556;
    private static final Identifier PIECES = Identifier.fromNamespaceAndPath("p01t3rphone", "textures/ui/chess_pieces.png");
    private static final Gson GSON = new Gson();
    private static final ExecutorService THINKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "p01t3rphone chess");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    /** What's saved. */
    private static final class Save {
        int level = ChessAI.MEDIUM;
        int you = 1;
        List<String> moves = new ArrayList<>();
    }

    private static boolean loaded;
    private static Save save;                  // null: no game yet
    private static ChessGame game;
    private static List<String> sans = new ArrayList<>();
    private static int selected = -1, lastFrom = -1, lastTo = -1;
    private static int promoFrom = -1, promoTo = -1;
    // the new game panel
    private static boolean setup, confirmNew;
    private static int pickLevel = ChessAI.MEDIUM, pickSide = 0;   // 0 white, 1 black, 2 either
    // the phone thinking
    private static AtomicBoolean stop = new AtomicBoolean();
    private static int generation;
    private static volatile int answer, answerGen = -1;
    private static boolean thinking;
    private static long thinkingSince;
    // dragging a piece
    private static int dragFrom = -1;
    private static float dragX, dragY;
    private static boolean dragMoved;

    private ChessApp() {
    }

    // ------------------------------------------------------------------ saving

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_chess.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (Files.exists(file())) {
                Save s = GSON.fromJson(Files.readString(file()), Save.class);
                if (s != null && s.moves != null) {
                    s.level = Math.max(0, Math.min(2, s.level));
                    s.you = s.you < 0 ? -1 : 1;
                    save = s;
                    rebuild();
                }
            }
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't read the chess game: {}", e.toString());
        }
    }

    private static void store() {
        try {
            if (save == null) Files.deleteIfExists(file());
            else Files.writeString(file(), GSON.toJson(save));
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save the chess game: {}", e.toString());
        }
    }

    /** The game from the saved moves (a move that doesn't fit ends the list there). */
    private static void rebuild() {
        game = ChessGame.fromFen(ChessGame.START);
        sans = new ArrayList<>();
        lastFrom = lastTo = -1;
        List<String> ok = new ArrayList<>();
        for (String u : save.moves) {
            int m = game.parse(u);
            if (m == 0) break;
            sans.add(game.san(m));
            game.play(m);
            ok.add(u);
            lastFrom = ChessGame.from(m);
            lastTo = ChessGame.to(m);
        }
        save.moves = ok;
        selected = promoFrom = promoTo = dragFrom = -1;
    }

    // ------------------------------------------------------------------ the game

    static void reset() {
        load();
        if (save == null) setup = true;
        selected = promoFrom = promoTo = dragFrom = -1;
    }

    private static ChessGame.End end() {
        return game == null ? ChessGame.End.NONE : game.end();
    }

    private static boolean yourTurn() {
        return save != null && game != null && game.side == save.you && end() == ChessGame.End.NONE && !setup;
    }

    private static void play(int m) {
        sans.add(game.san(m));
        save.moves.add(ChessGame.uci(m));
        game.play(m);
        lastFrom = ChessGame.from(m);
        lastTo = ChessGame.to(m);
        selected = promoFrom = promoTo = -1;
        store();
        Sfx.play("block.wood.place", 1.3F, 0.6F);
    }

    private static void cancelThinking() {
        stop.set(true);
        stop = new AtomicBoolean();
        generation++;
        thinking = false;
    }

    private static void newGame() {
        cancelThinking();
        save = new Save();
        save.level = pickLevel;
        save.you = pickSide == 2 ? (new java.util.Random().nextBoolean() ? 1 : -1) : pickSide == 0 ? 1 : -1;
        rebuild();
        store();
        setup = false;
    }

    /** Each tick (Chess installed): the phone's move, thought out in the background. */
    static void tick() {
        if (!loaded) load();
        if (save == null || game == null || setup) return;
        if (thinking && answerGen == generation) {
            thinking = false;
            int m = answer;
            if (m != 0 && game.side != save.you && game.legalList().contains(m)) play(m);
        }
        if (!thinking && game.side != save.you && end() == ChessGame.End.NONE) {
            thinking = true;
            thinkingSince = Util.getMillis();
            final int gen = ++generation, level = save.level;   // a fresh number each time: an old answer never counts
            final ChessGame copy = game.copy();
            final AtomicBoolean s = stop;
            THINKER.execute(() -> {
                int m = 0;
                try {
                    m = ChessAI.think(copy, level, s);
                    // a short pause, so the phone doesn't answer instantly
                    long wait = 350 - (Util.getMillis() - thinkingSince);
                    if (wait > 0) Thread.sleep(wait);
                } catch (Throwable t) {
                    Phone.LOG.warn("Chess: {}", t.toString());
                }
                if (s.get()) return;
                answer = m;
                answerGen = gen;
            });
        }
    }

    // ------------------------------------------------------------------ drawing

    static void draw(Canvas c) {
        load();
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        if (setup || save == null || game == null) {
            setup(c, W, H);
            return;
        }
        boolean wide = W > H;
        int sq = wide ? Math.max(8, (H - 14) / 8) : Math.max(8, Math.min((W - 4) / 8, (H - 31 - 40) / 8));
        float bx = wide ? 4 : Math.round((W - sq * 8) / 2F), by = wide ? 13 : 33;
        if (!wide) {
            c.text(PhoneUI.bold("Chess"), 6, 17, Theme.txt, 1);
            String lv = LEVELS[save.level];
            c.text(lv, W - 6 - c.width(lv), 18, Theme.mut);
            c.fill(0, 30, W, 31, Theme.line, 1);
        }
        board(c, bx, by, sq);

        // the side panel (sideways) or the strip under the board
        float px = wide ? bx + sq * 8 + 6 : 5, py = wide ? 15 : by + sq * 8 + 4, pw = wide ? W - px - 4 : W - 10;
        if (wide) {
            c.text(PhoneUI.bold("Chess"), px, py, Theme.txt, 1);
            py += 10;
            c.text(PhoneUI.fit(c, LEVELS[save.level], pw), px, py, Theme.mut);
            py += 13;
        }
        String status = status();
        for (String line : PhoneUI.wrap(status, (int) pw)) {
            c.text(line, px, py, end() != ChessGame.End.NONE || game.inCheck() ? Theme.accent : Theme.txt);
            py += 9;
        }
        if (!sans.isEmpty()) {
            int n = sans.size();
            String last = ((n + 1) / 2) + (n % 2 == 1 ? ". " : "... ") + sans.get(n - 1);
            c.text(PhoneUI.fit(c, last, pw), px, py, Theme.mut);
        }
        // the New game button
        float b1y = H - 16, b0x = wide ? px : 5, b1x = wide ? W - 4 : W - 5;
        button(c, b0x, b1y, b1x, b1y + 13, "New", end() != ChessGame.End.NONE, () -> {
            setup = true;
            pickLevel = save.level;
        });
    }

    private static String status() {
        ChessGame.End e = end();
        boolean youMoved = game.side != save.you;   // the side that just moved is you
        return switch (e) {
            case MATE -> youMoved ? "Checkmate. You win!" : "Checkmate. You lose";
            case STALEMATE -> "Stalemate. Draw";
            case FIFTY -> "Draw (50 moves)";
            case REPETITION -> "Draw (repetition)";
            case MATERIAL -> "Draw (no mate left)";
            default -> {
                if (game.side != save.you) yield "Thinking" + ".".repeat((int) (Util.getMillis() / 400 % 4));
                yield game.inCheck() ? "Check! Your move" : "Your move";
            }
        };
    }

    private static void board(Canvas c, float bx, float by, int sq) {
        boolean flip = save.you < 0;   // your pieces at the bottom
        int[] legal = new int[256];
        int n = yourTurn() ? game.legal(legal) : 0;
        int checkKing = game.inCheck() ? game.king(game.side) : -1;
        // squares
        for (int r = 0; r < 8; r++)
            for (int f = 0; f < 8; f++) {
                int s = r * 8 + f;
                float x = bx + (flip ? 7 - f : f) * sq, y = by + (flip ? r : 7 - r) * sq;
                int col = (r + f) % 2 == 0 ? DARK : LIGHT;
                if (s == lastFrom || s == lastTo) col = Canvas.lerp(col, 0xFFF6F669, 0.55F);
                if (s == selected) col = Canvas.lerp(col, 0xFFF6F669, 0.85F);
                if (s == checkKing) col = Canvas.lerp(col, 0xFFE0333F, 0.7F);
                c.fill(x, y, x + sq, y + sq, col, 1);
            }
        // pieces
        c.exact(true);
        for (int s = 0; s < 64; s++) {
            int p = game.sq[s];
            if (p == 0 || (s == dragFrom && dragMoved)) continue;
            float[] xy = at(s, bx, by, sq, flip);
            piece(c, p, xy[0], xy[1], sq, 3);
        }
        c.exact(false);
        // where the selected piece can go
        int from = dragFrom >= 0 ? dragFrom : selected;
        if (from >= 0)
            for (int i = 0; i < n; i++) {
                if (ChessGame.from(legal[i]) != from) continue;
                int to = ChessGame.to(legal[i]);
                float[] xy = at(to, bx, by, sq, flip);
                boolean cap = game.sq[to] != 0 || (ChessGame.flags(legal[i]) & ChessGame.EP) != 0;
                int ink = 0x55000000;
                if (cap) {   // corners
                    float x = xy[0], y = xy[1], k = Math.max(2, sq / 4F);
                    c.fill(x, y, x + k, y + 1, ink, 4);
                    c.fill(x, y, x + 1, y + k, ink, 4);
                    c.fill(x + sq - k, y, x + sq, y + 1, ink, 4);
                    c.fill(x + sq - 1, y, x + sq, y + k, ink, 4);
                    c.fill(x, y + sq - 1, x + k, y + sq, ink, 4);
                    c.fill(x, y + sq - k, x + 1, y + sq, ink, 4);
                    c.fill(x + sq - k, y + sq - 1, x + sq, y + sq, ink, 4);
                    c.fill(x + sq - 1, y + sq - k, x + sq, y + sq, ink, 4);
                } else {
                    float d = Math.max(2, Math.round(sq / 4F)), cx = xy[0] + (sq - d) / 2F, cy = xy[1] + (sq - d) / 2F;
                    c.fill(Math.round(cx), Math.round(cy), Math.round(cx) + d, Math.round(cy) + d, ink, 4);
                }
            }
        // a piece being dragged follows the pointer
        if (dragFrom >= 0 && dragMoved && game.sq[dragFrom] != 0) {
            c.exact(true);
            piece(c, game.sq[dragFrom], Math.round(dragX - sq / 2F), Math.round(dragY - sq / 2F), sq, 6);
            c.exact(false);
        }
        // choosing what a pawn becomes
        if (promoFrom >= 0) {
            float[] xy = at(promoTo, bx, by, sq, flip);
            int[] kinds = {ChessGame.Q, ChessGame.R, ChessGame.B, ChessGame.N};
            float x = xy[0], y0 = Math.max(by, Math.min(by + sq * 4, xy[1]));
            c.fill(bx, by, bx + sq * 8, by + sq * 8, 0x66000000, 5);
            for (int i = 0; i < 4; i++) {
                float y = y0 + i * sq;
                boolean hot = PhoneUI.hover(x, y, x + sq, y + sq);
                c.fill(x, y, x + sq, y + sq, hot ? 0xFFF6F669 : 0xFFFFFFFF, 6);
                c.exact(true);
                piece(c, kinds[i] * save.you, x, y, sq, 7);
                c.exact(false);
                final int kind = kinds[i];
                c.hit(x, y, x + sq, y + sq, p -> {
                    for (int m : game.legalList())
                        if (ChessGame.from(m) == promoFrom && ChessGame.to(m) == promoTo && ChessGame.promo(m) == kind) {
                            play(m);
                            return;
                        }
                });
            }
            c.hit(bx, by, bx + sq * 8, by + sq * 8, p -> promoFrom = promoTo = -1);   // anywhere else: never mind
            return;
        }
        // input: click a piece, then where it goes; or drag it there
        final int[] moves = java.util.Arrays.copyOf(legal, n);
        c.gesture(bx, by, bx + sq * 8, by + sq * 8, new Canvas.Gesture() {
            @Override
            public void press(float[] p) {
                if (!yourTurn()) return;
                int s = square(p, bx, by, sq, flip);
                if (s < 0) return;
                if (selected >= 0 && tryMove(moves, selected, s)) return;
                if (game.sq[s] * save.you > 0) {
                    selected = s;
                    dragFrom = s;
                    dragMoved = false;
                    dragX = p[0];
                    dragY = p[1];
                } else selected = -1;
            }

            @Override
            public void move(float[] p) {
                if (dragFrom < 0) return;
                if (Math.abs(p[0] - dragX) + Math.abs(p[1] - dragY) > 2) dragMoved = true;
                if (dragMoved) {
                    dragX = p[0];
                    dragY = p[1];
                }
            }

            @Override
            public void release(float[] p) {
                if (dragFrom < 0) return;
                int from = dragFrom;
                boolean moved = dragMoved;
                dragFrom = -1;
                dragMoved = false;
                if (!moved || p == null) return;   // a click: stays selected
                int s = square(p, bx, by, sq, flip);
                if (s >= 0 && s != from) tryMove(moves, from, s);
            }
        });
    }

    /** Your move from..to if it's legal (asking what to promote to); false if not. */
    private static boolean tryMove(int[] moves, int from, int to) {
        boolean promo = false;
        for (int m : moves) {
            if (ChessGame.from(m) != from || ChessGame.to(m) != to) continue;
            if (ChessGame.promo(m) != 0) promo = true;
            else {
                play(m);
                return true;
            }
        }
        if (promo) {
            promoFrom = from;
            promoTo = to;
            selected = -1;
            return true;
        }
        return false;
    }

    private static float[] at(int s, float bx, float by, int sq, boolean flip) {
        int f = ChessGame.file(s), r = ChessGame.rank(s);
        return new float[]{bx + (flip ? 7 - f : f) * sq, by + (flip ? r : 7 - r) * sq};
    }

    private static int square(float[] p, float bx, float by, int sq, boolean flip) {
        int cx = (int) Math.floor((p[0] - bx) / sq), cy = (int) Math.floor((p[1] - by) / sq);
        if (cx < 0 || cx > 7 || cy < 0 || cy > 7) return -1;
        int f = flip ? 7 - cx : cx, r = flip ? cy : 7 - cy;
        return r * 8 + f;
    }

    /** A piece from the sheet: 6 across (pawn to king), white on top, black below, 12 x 12 each. */
    private static void piece(Canvas c, int p, float x, float y, int size, int layer) {
        int t = Math.abs(p) - 1, row = p > 0 ? 0 : 1;
        c.image(PIECES, x, y, x + size, y + size, t / 6F, row / 2F, (t + 1) / 6F, (row + 1) / 2F, layer);
    }

    private static void button(Canvas c, float x0, float y0, float x1, float y1, String label, boolean strong, Runnable action) {
        button(c, x0, y0, x1, y1, label, strong, action, 1);
    }

    private static void button(Canvas c, float x0, float y0, float x1, float y1, String label, boolean strong, Runnable action, int layer) {
        x0 = Math.round(x0);
        x1 = Math.round(x1);
        boolean hot = action != null && PhoneUI.hover(x0, y0, x1, y1);
        int bg = strong ? Theme.accent : Theme.card;
        c.round(x0, y0, x1, y1, 2, hot ? (strong ? Theme.dark(bg) : Theme.hover) : bg, layer);
        int ink = action == null ? Theme.fnt : strong ? 0xFFFFFFFF : Theme.txt;
        String l = PhoneUI.fit(c, label, x1 - x0 - 4);
        c.text(l, Math.round((x0 + x1) / 2F - c.width(l) / 2F), Math.round(y0 + (y1 - y0) / 2F - 4), ink);
        if (action != null) c.hit(x0, y0, x1, y1, p -> action.run());
    }

    // ------------------------------------------------------------------ new game

    private static void setup(Canvas c, int W, int H) {
        boolean wide = W > H;
        c.text(PhoneUI.bold("New game"), 6, 17, Theme.txt, 1);
        c.fill(0, 30, W, 31, Theme.line, 1);
        float y = wide ? 34 : 36, gap = wide ? 3 : 6;
        c.text("Level", 6, y, Theme.mut);
        y += 9;
        y = choices(c, y, W, LEVELS, pickLevel, i -> pickLevel = i);
        y += gap;
        c.text("Play as", 6, y, Theme.mut);
        y += 9;
        y = choices(c, y, W, new String[]{"White", "Black", "Either"}, pickSide, i -> pickSide = i);
        float by0 = Math.min(H - 15, Math.max(y + 6, H - 34));
        // a game going on (not over, with moves made): ask before throwing it away
        boolean inPlay = save != null && game != null && !save.moves.isEmpty() && end() == ChessGame.End.NONE;
        Runnable start = inPlay ? () -> confirmNew = true : ChessApp::newGame;
        if (save != null && game != null) {
            float mid = Math.round(W / 2F);
            button(c, 5, by0, mid - 2, by0 + 13, "Back", false, () -> {
                setup = false;
                confirmNew = false;
            });
            button(c, mid + 2, by0, W - 5, by0 + 13, "Start", true, start);
        } else button(c, 5, by0, W - 5, by0 + 13, "Start", true, start);
        if (confirmNew) confirm(c, W, H);
    }

    /** "Start a new game?": the one going on is lost. */
    private static void confirm(Canvas c, int W, int H) {
        c.fill(0, 0, W, H, 0x99000000, 4);
        c.hit(0, 0, W, H, p -> confirmNew = false);   // anywhere else: never mind
        java.util.List<String> lines = PhoneUI.wrap("Start a new game? The one you're playing will be lost.", W - 24);
        float h = 10 + lines.size() * 9 + 20, y0 = Math.round((H - h) / 2F);
        c.round(6, y0, W - 6, y0 + h, 3, Theme.bg, 5);
        float y = y0 + 6;
        for (String l : lines) {
            c.text(l, Math.round((W - c.width(l)) / 2F), y, Theme.txt);
            y += 9;
        }
        y += 3;
        float mid = Math.round(W / 2F);
        button(c, 10, y, mid - 2, y + 13, "Cancel", false, () -> confirmNew = false, 6);
        button(c, mid + 2, y, W - 10, y + 13, "Start", true, () -> {
            confirmNew = false;
            newGame();
        }, 6);
    }

    private static float choices(Canvas c, float y, int W, String[] names, int on, java.util.function.IntConsumer pick) {
        float gap = 2, w = (W - 10 - gap * (names.length - 1)) / names.length;
        for (int i = 0; i < names.length; i++) {
            float x0 = Math.round(5 + i * (w + gap)), x1 = Math.round(5 + i * (w + gap) + w);
            boolean sel = i == on, hot = PhoneUI.hover(x0, y, x1, y + 13);
            c.round(x0, y, x1, y + 13, 2, sel ? Theme.accent : hot ? Theme.hover : Theme.card, 1);
            String l = PhoneUI.fit(c, names[i], x1 - x0 - 2);
            c.text(l, Math.round((x0 + x1) / 2F - c.width(l) / 2F), y + 3, sel ? 0xFFFFFFFF : Theme.txt);
            final int idx = i;
            c.hit(x0, y, x1, y + 13, p -> pick.accept(idx));
        }
        return y + 13;
    }
}
