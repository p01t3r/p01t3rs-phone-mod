package dev.p01t3rphone;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.fabricmc.loader.api.FabricLoader;

/** What Tic Tac Toe and Connect 4 share: wins / draws / losses, the level, and a disc to draw. */
final class BoardGames {
    static final String[] LEVELS = {"Easy", "Medium", "Hard"};
    static final int WIN = 0, DRAW = 1, LOSS = 2;
    static final ExecutorService THINKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "p01t3rphone games");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Gson GSON = new Gson();

    private static final class Save {
        Map<String, int[]> tally = new HashMap<>();
        Map<String, Integer> level = new HashMap<>();
    }

    private static Save save;

    private BoardGames() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_games.json");
    }

    private static Save save() {
        if (save == null) {
            save = new Save();
            try {
                if (Files.exists(file())) {
                    Save s = GSON.fromJson(Files.readString(file()), Save.class);
                    if (s != null) {
                        if (s.tally == null) s.tally = new HashMap<>();
                        if (s.level == null) s.level = new HashMap<>();
                        save = s;
                    }
                }
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't read game scores: {}", e.toString());
            }
        }
        return save;
    }

    private static void store() {
        try {
            SaveFile.write(file(), GSON.toJson(save()));
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save game scores: {}", e.toString());
        }
    }

    static int[] tally(String game) {
        int[] t = save().tally.get(game);
        if (t == null || t.length != 3) {
            t = new int[3];
            save().tally.put(game, t);
        }
        return t;
    }

    /** A game ended: WIN, DRAW or LOSS (yours). */
    static void result(String game, int r) {
        tally(game)[r]++;
        store();
    }

    static int level(String game) {
        return Math.max(0, Math.min(2, save().level.getOrDefault(game, 1)));
    }

    /** The level at the right of the title: tap for the next one. */
    static void levelButton(Canvas c, String game) {
        int W = PhoneUI.W;
        String s = LEVELS[level(game)];
        float x = W - 5 - c.width(s);
        boolean hot = PhoneUI.hover(x - 4, 12, W, 30);
        c.text(s, x, 18, hot ? Theme.dark(Theme.accent) : Theme.accent);
        c.hit(x - 4, 12, W, 30, p -> {
            PhoneUI.clickSound();
            save().level.put(game, (level(game) + 1) % 3);
            store();
        });
    }

    /** "You 3   Draws 1   Phone 2", centred at (cx, y). */
    static void tallyLine(Canvas c, String game, float cx, float y) {
        int[] t = tally(game);
        String s = "You " + t[WIN] + "   Draws " + t[DRAW] + "   Phone " + t[LOSS];
        if (c.width(s) > 2 * Math.min(cx, PhoneUI.W - cx) - 4) {   // beside the board (sideways): two lines
            String d = "Draws " + t[DRAW];
            s = "You " + t[WIN] + "   Phone " + t[LOSS];
            c.text(d, Math.round(cx - c.width(d) / 2F), y + 10, Theme.mut);
        }
        s = PhoneUI.fit(c, s, PhoneUI.W - 8);
        c.text(s, Math.round(cx - c.width(s) / 2F), y, Theme.mut);
    }

    /** A round counter (or hole) of diameter {@code d} centred on (cx, cy). */
    static void disc(Canvas c, float cx, float cy, float d, int argb, int layer) {
        c.tinted(Tex.GAME_DISC, cx - d / 2, cy - d / 2, d, d, argb, layer);
    }

    /** An empty hole the counter's shape, in one plain colour. */
    static void hole(Canvas c, float cx, float cy, float d, int argb, int layer) {
        c.tinted(Tex.GAME_HOLE, cx - d / 2, cy - d / 2, d, d, argb, layer);
    }

    /** Words centred at (cx, y). */
    static void centred(Canvas c, String s, float cx, float y, int color) {
        s = PhoneUI.fit(c, s, PhoneUI.W - 8);
        c.text(s, Math.round(cx - c.width(s) / 2F), y, color);
    }

    /** A thick line from (x0, y0) to (x1, y1), as small squares (for a winning line). */
    static void line(Canvas c, float x0, float y0, float x1, float y1, float thick, int argb, int layer) {
        float len = (float) Math.hypot(x1 - x0, y1 - y0);
        int steps = Math.max(1, Math.round(len));
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps, x = x0 + (x1 - x0) * t, y = y0 + (y1 - y0) * t;
            c.fill(x - thick / 2, y - thick / 2, x + thick / 2, y + thick / 2, argb, layer);
        }
    }
}
