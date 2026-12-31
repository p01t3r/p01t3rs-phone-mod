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
    // playing a friend (ChessOnline): the game shown, and the phone game kept aside meanwhile
    private static ChessOnline.Game online;
    private static Save aiSave;
    private static int against;          // the new game panel: 0 the phone, 1 a friend
    private static boolean picking, confirmResign;
    private static float pickScroll, pickMax;
    static final TextField search = new TextField(false, 16);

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
        if (online != null) return;   // a friend's game is kept by ChessOnline
        try {
            if (save == null) Files.deleteIfExists(file());
            else SaveFile.write(file(), GSON.toJson(save));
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
        return save != null && game != null && game.side == save.you && end() == ChessGame.End.NONE && !setup
                && (online == null || online.live());
    }

    // ------------------------------------------------------------------ a friend's game

    /** Show a game with a friend (the phone game waits, as it was). */
    static void openOnline(ChessOnline.Game g) {
        load();
        cancelThinking();
        if (online == null) aiSave = save;
        online = g;
        save = new Save();
        save.level = -1;
        save.you = g.you;
        save.moves = new ArrayList<>(g.moves);
        rebuild();
        setup = picking = confirmNew = confirmResign = false;
    }

    private static void leaveOnline() {
        if (online == null) return;
        online = null;
        confirmResign = false;
        save = aiSave;
        aiSave = null;
        if (save != null) rebuild();
        else game = null;
    }

    static boolean showing(ChessOnline.Game g) {
        return online == g && !setup;
    }

    private static String opponent() {
        return online != null ? People.name(online.other) : LEVELS[save.level];
    }

    private static void play(int m) {
        sans.add(game.san(m));
        save.moves.add(ChessGame.uci(m));
        game.play(m);
        if (online != null) ChessOnline.move(online, m);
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
        if (online != null) {   // a friend's game: their moves come in through ChessOnline
            if (online.moves.size() != save.moves.size()) {
                boolean more = online.moves.size() > save.moves.size();
                save.moves = new ArrayList<>(online.moves);
                rebuild();
                if (more) Sfx.play("block.wood.place", 1.3F, 0.6F);
            }
            return;
        }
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
        if (picking) {
            friends(c, W, H);
            return;
        }
        if (setup || save == null || game == null) {
            setup(c, W, H);
            return;
        }
        boolean wide = W > H;
        int sq = wide ? Math.max(8, (H - 14) / 8) : Math.max(8, Math.min((W - 4) / 8, (H - 31 - 40) / 8));
        float bx = wide ? 4 : Math.round((W - sq * 8) / 2F), by = wide ? 13 : 33;
        if (!wide) {
            c.text(PhoneUI.bold("Chess"), 6, 17, Theme.txt, 1);
            String lv = PhoneUI.fit(c, opponent(), W - 50);
            c.text(lv, W - 6 - c.width(lv), 18, Theme.mut);
            c.fill(0, 30, W, 31, Theme.line, 1);
        }
        board(c, bx, by, sq);

        // the side panel (sideways) or the strip under the board
        float px = wide ? bx + sq * 8 + 6 : 5, py = wide ? 15 : by + sq * 8 + 4, pw = wide ? W - px - 4 : W - 10;
        if (wide) {
            c.text(PhoneUI.bold("Chess"), px, py, Theme.txt, 1);
            py += 10;
            c.text(PhoneUI.fit(c, opponent(), pw), px, py, Theme.mut);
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
        // the New game button (with a friend: Back, and Resign or Accept)
        float b1y = H - 16, b0x = wide ? px : 5, b1x = wide ? W - 4 : W - 5, mid = Math.round((b0x + b1x) / 2F);
        if (online != null) {
            ChessOnline.Game g = online;
            Runnable back = () -> {
                leaveOnline();
                setup = true;
                against = 1;
            };
            if (!g.mine && !g.accepted && !g.declined && !g.expired()) {
                button(c, b0x, b1y, mid - 2, b1y + 13, "Decline", false, () -> {
                    ChessOnline.decline(g.id);
                    back.run();
                });
                button(c, mid + 2, b1y, b1x, b1y + 13, "Accept", true, () -> ChessOnline.accept(g.id));
            } else if (g.live()) {
                button(c, b0x, b1y, mid - 2, b1y + 13, "Back", false, back);
                button(c, mid + 2, b1y, b1x, b1y + 13, confirmResign ? "Sure?" : "Resign", confirmResign, () -> {
                    if (!confirmResign) confirmResign = true;
                    else {
                        confirmResign = false;
                        ChessOnline.resign(g);
                    }
                });
            } else button(c, b0x, b1y, b1x, b1y + 13, "Back", end() != ChessGame.End.NONE || g.resigned != 0, back);
            return;
        }
        button(c, b0x, b1y, b1x, b1y + 13, "New", end() != ChessGame.End.NONE, () -> {
            setup = true;
            against = 0;
            pickLevel = save.level;
        });
    }

    private static String status() {
        ChessGame.End e = end();
        boolean youMoved = game.side != save.you;   // the side that just moved is you
        if (online != null) {
            ChessOnline.Game g = online;
            String them = People.name(g.other);
            if (g.declined) return them + " declined";
            if (!g.accepted) return g.expired() ? "Challenge expired" : g.mine ? "Waiting for " + them + " to accept" : them + " challenged you";
            if (g.resigned == 1) return "You resigned";
            if (g.resigned == -1) return them + " resigned. You win!";
            if (e == ChessGame.End.NONE && game.side != save.you) return them + "'s move";
        }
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
        // the board's notation, in the corner squares' opposite colour: rank numbers down the left edge, file
        // letters along the bottom (as you see the board: flipped when you're black)
        for (int i = 0; i < 8; i++) {
            int r = flip ? 7 - i : i, f = flip ? 7 - i : i;   // the rank shown on row i up from the bottom; the file on column i
            int leftFile = flip ? 7 : 0, bottomRank = flip ? 7 : 0;
            float ry = by + (7 - i) * sq, fx = bx + i * sq;
            int rankCol = (r + leftFile) % 2 == 0 ? LIGHT : DARK, fileCol = (bottomRank + f) % 2 == 0 ? LIGHT : DARK;
            c.text(net.minecraft.network.chat.Component.literal(String.valueOf(r + 1)).getVisualOrderText(), bx + 1, ry + 1, rankCol, 0.5F);
            String file = String.valueOf((char) ('a' + f));
            c.text(net.minecraft.network.chat.Component.literal(file).getVisualOrderText(), fx + sq - c.width(file) * 0.5F - 1, by + 8 * sq - 5, fileCol, 0.5F);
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
            Canvas o = c.overlay(0.8F);   // over the letters and numbers on the board
            o.exact(true);
            piece(o, game.sq[dragFrom], Math.round(dragX - sq / 2F), Math.round(dragY - sq / 2F), sq, 6);
            o.flush();
        }
        // choosing what a pawn becomes
        if (promoFrom >= 0) {
            Canvas o = c.overlay(0.8F);
            float[] xy = at(promoTo, bx, by, sq, flip);
            int[] kinds = {ChessGame.Q, ChessGame.R, ChessGame.B, ChessGame.N};
            float x = xy[0], y0 = Math.max(by, Math.min(by + sq * 4, xy[1]));
            o.fill(bx, by, bx + sq * 8, by + sq * 8, 0x66000000, 5);
            // anywhere else: never mind (added first, so the four pieces' spots sit on top of it: the last added wins)
            o.hit(bx, by, bx + sq * 8, by + sq * 8, p -> promoFrom = promoTo = -1);
            for (int i = 0; i < 4; i++) {
                float y = y0 + i * sq;
                boolean hot = PhoneUI.hover(x, y, x + sq, y + sq);
                o.fill(x, y, x + sq, y + sq, hot ? 0xFFF6F669 : 0xFFFFFFFF, 6);
                o.exact(true);
                piece(o, kinds[i] * save.you, x, y, sq, 7);
                o.exact(false);
                final int kind = kinds[i];
                o.hit(x, y, x + sq, y + sq, p -> {
                    for (int m : game.legalList())
                        if (ChessGame.from(m) == promoFrom && ChessGame.to(m) == promoTo && ChessGame.promo(m) == kind) {
                            play(m);
                            return;
                        }
                });
            }
            o.flush();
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
        y = choices(c, y, W, new String[]{"Phone", "Friend"}, against, i -> against = i);
        y += gap;
        if (against == 0) {
            c.text("Level", 6, y, Theme.mut);
            y += 9;
            y = choices(c, y, W, LEVELS, pickLevel, i -> pickLevel = i);
            y += gap;
        }
        c.text("Play as", 6, y, Theme.mut);
        y += 9;
        y = choices(c, y, W, new String[]{"White", "Black", "Either"}, pickSide, i -> pickSide = i);
        float by0 = Math.min(H - 15, Math.max(y + 6, H - 34));
        if (against == 1) {   // your games with friends (as many as fit; your move first), then Challenge
            y += gap;
            List<ChessOnline.Game> list = new ArrayList<>(ChessOnline.list());
            list.sort((g1, g2) -> Boolean.compare(g2.myTurn(), g1.myTurn()));
            for (ChessOnline.Game g : list) {
                if (y + 13 > by0 - 3) break;
                gameRow(c, g, y, W);
                y += 14;
            }
            Runnable challenge = () -> {
                picking = true;
                search.set("");
                pickScroll = 0;
            };
            if (save != null && game != null) {
                float mid = Math.round(W / 2F);
                button(c, 5, by0, mid - 2, by0 + 13, "Back", false, () -> setup = false);
                button(c, mid + 2, by0, W - 5, by0 + 13, "Challenge", true, challenge);
            } else button(c, 5, by0, W - 5, by0 + 13, "Challenge", true, challenge);
            return;
        }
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

    /** One game with a friend: their head and name, and where it's at. Tap to open it. */
    private static void gameRow(Canvas c, ChessOnline.Game g, float y, int W) {
        String st;
        int col = Theme.mut;
        if (!g.accepted) {
            st = g.mine ? "Waiting" : "Invite";
            if (!g.mine) col = Theme.accent;
        } else if (g.resigned != 0) st = g.resigned == 1 ? "Lost" : "Won";
        else {
            ChessGame b = g.board();
            ChessGame.End e = b.end();
            if (e == ChessGame.End.MATE) st = b.side == g.you ? "Lost" : "Won";
            else if (e != ChessGame.End.NONE) st = "Draw";
            else if (b.side == g.you) {
                st = "Your move";
                col = Theme.accent;
            } else st = "Their move";
        }
        boolean hot = PhoneUI.hover(4, y, W - 4, y + 13);
        c.round(4, y, W - 4, y + 13, 2, hot ? Theme.hover : Theme.card, 1);
        c.face(People.skin(g.other), 6, y + 2.5F, 8, 2);
        float sw = c.width(st);
        c.text(PhoneUI.fit(c, People.name(g.other), W - 26 - sw), 17, y + 3, Theme.txt);
        c.text(st, W - 7 - sw, y + 3, col);
        c.hit(4, y, W - 4, y + 13, p -> openOnline(g));
    }

    /** Pick a friend to challenge. */
    private static void friends(Canvas c, int W, int H) {
        PhoneUI.backButton(c, "Back", () -> picking = false);
        var t = PhoneUI.bold("Challenge");
        c.text(t, (W - c.width(t)) / 2F, 18, Theme.txt, 1);
        PhoneUI.searchBar(c, search, 29);
        float top = 45, row = 22;
        c.clip(top, H);
        float y = top + 2 - Math.round(pickScroll);
        String q = search.get().trim().toLowerCase(java.util.Locale.ROOT);
        List<java.util.UUID> list = new ArrayList<>();
        for (java.util.UUID f : EssentialBridge.relations(EssentialBridge.Rel.FRIENDS))
            if (q.isEmpty() || People.name(f).toLowerCase(java.util.Locale.ROOT).contains(q)) list.add(f);
        if (list.isEmpty()) {
            String m = q.isEmpty() ? "Add Essential friends to play" : "No results";
            c.text(m, (W - c.width(m)) / 2F, H / 2F, Theme.mut);
        }
        for (java.util.UUID f : list) {
            boolean hot = PhoneUI.my >= top && PhoneUI.hover(0, y, W, y + row);
            if (hot) c.fill(0, y, W, y + row, Theme.hover, 1);
            c.face(People.skin(f), 5, y + 3, 16, 2);
            String name = People.name(f);
            c.text(PhoneUI.fit(c, name, W - 40), 26, y + 7, Theme.txt);
            if (Seen.has(f)) {   // seen with the phone, so they can play
                c.exact(true);
                c.image(HeldRender.PHONE_TEX, 26 + Math.min(c.width(name), W - 40) + 3, y + 7, 8, 8, 2);
                c.exact(false);
            }
            c.hit(0, y, W, y + row, p -> {
                picking = false;
                ChessOnline.challenge(f, pickSide);
            });
            c.fill(26, y + row - 1, W, y + row, Theme.line, 2);
            y += row;
        }
        c.noClip();
        pickMax = Math.max(0, y + Math.round(pickScroll) - H + 2);
        pickScroll = Math.min(pickScroll, pickMax);
        PhoneUI.scrollbar(c, top, H, pickScroll, pickMax, v -> pickScroll = v);
    }

    static void scroll(double amount) {
        if (picking) pickScroll = Math.max(0, Math.min(pickMax, pickScroll - (float) amount * 11));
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
