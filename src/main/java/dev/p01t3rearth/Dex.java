package dev.p01t3rearth;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;

/** The game's mobs, moves and types, read from the data files in the jar (made from the Bestiary sheet). */
public final class Dex {
    public record Type(String name, int color, Set<String> weak, Set<String> resist, Identifier icon) {
    }

    /** {@code fx}: what the move does besides damage, as codes (see Battle). */
    public record Move(String name, Type type, int power, int accuracy, String effect, String[] fx) {
        public boolean has(String code) {
            for (String f : fx) if (f.equals(code)) return true;
            return false;
        }
    }

    /** A move a species learns, and at what level. */
    public record Learn(int level, Move move) {
    }

    /** What a move of a type is against a mob, in words. */
    public static String effect(float times) {
        return times < 0.4F ? "Mostly ineffective" : times < 1 ? "Ineffective" : times == 1 ? "Neutral" : times < 3 ? "Effective" : "Super effective";
    }

    public enum Rarity {
        COMMON("Common", 60, 100, 1), UNCOMMON("Uncommon", 45, 200, 1.5F), RARE("Rare", 30, 500, 2.5F), VERY_RARE("Very Rare", 15, 1500, 5),
        LEGENDARY("Legendary", 3, 5000, 10);   // never in the wild, nor from spawners

        public final String label;
        public final int catchChance, catchXp;   // % at full HP; XP for catching one
        public final float winXp;                // how much more a win is worth

        Rarity(String label, int catchChance, int catchXp, float winXp) {
            this.label = label;
            this.catchChance = catchChance;
            this.catchXp = catchXp;
            this.winXp = winXp;
        }
    }

    public static final class Species {
        public int number, stage;
        public String name, family, from;
        public Type type, second;
        public Rarity rarity;
        public Set<String> where;
        public char when;          // n night, d day, r rain, s storm, or a space for any time
        public int hp, atk, def, spd;
        public Move[] moves;       // the four it had before mobs learned more than four (for older saves)
        public final List<Learn> learns = new ArrayList<>();

        /** The Dragon Egg: no level and no moves, it stays in the box until it hatches. */
        public boolean egg() {
            return learns.isEmpty();
        }

        public final List<Species> evolutions = new ArrayList<>();

        public List<Type> types() {
            return second == null ? List.of(type) : List.of(type, second);
        }

        /** How much a move of this type does to it: both its types multiplied together. */
        public float takes(Type t) {
            float m = 1;
            for (Type mine : types()) m *= mine.weak.contains(t.name) ? 2 : mine.resist.contains(t.name) ? 0.5F : 1;
            return m;
        }
    }

    public static final Map<String, Type> TYPES = new LinkedHashMap<>();
    public static final Map<String, Move> MOVES = new HashMap<>();
    public static final List<Species> ALL = new ArrayList<>();
    private static final Map<String, Species> BY_NAME = new HashMap<>();

    static {
        for (String[] f : read("types")) TYPES.put(f[0], new Type(f[0], 0xFF000000 | Integer.parseInt(f[1], 16), set(f[2]), set(f[3]),
                Identifier.fromNamespaceAndPath(Earth.ID, "textures/types/" + f[0].toLowerCase(java.util.Locale.ROOT) + ".png")));
        for (String[] f : read("moves")) MOVES.put(f[0], new Move(f[0], TYPES.get(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]), f[4],
                f[5].isEmpty() ? new String[0] : f[5].split(",")));
        for (String[] f : read("mobs")) {
            Species s = new Species();
            s.number = ALL.size() + 1;
            s.name = f[0];
            s.from = f[1];
            s.type = TYPES.get(f[2]);
            s.second = f[3].isEmpty() ? null : TYPES.get(f[3]);
            s.rarity = Rarity.values()["CURVL".indexOf(f[4])];
            s.where = f[5].isEmpty() ? Set.of() : Set.of(f[5].split(" "));   // none: only by evolving, or in some other way
            s.when = f[6].isEmpty() ? ' ' : f[6].charAt(0);
            String[] st = f[7].split(","), mv = f[8].isEmpty() ? new String[0] : f[8].split(",");
            s.hp = Integer.parseInt(st[0]);
            s.atk = Integer.parseInt(st[1]);
            s.def = Integer.parseInt(st[2]);
            s.spd = Integer.parseInt(st[3]);
            s.moves = new Move[mv.length];
            for (int i = 0; i < mv.length; i++) s.moves[i] = MOVES.get(mv[i]);
            if (!f[9].isEmpty()) for (String l : f[9].split(",")) s.learns.add(new Learn(Integer.parseInt(l.substring(0, l.indexOf(':'))), MOVES.get(l.substring(l.indexOf(':') + 1))));
            Species before = BY_NAME.get(s.from);
            s.stage = before == null ? 1 : before.stage + 1;
            s.family = s.egg() ? "Ender Dragon" : before == null ? s.name : before.family;
            if (before != null) before.evolutions.add(s);
            ALL.add(s);
            BY_NAME.put(s.name, s);
        }
    }

    private Dex() {
    }

    public static Species get(String name) {
        return BY_NAME.get(name);
    }

    private static Set<String> set(String s) {
        return s.isEmpty() ? Set.of() : Set.of(s.split(","));
    }

    private static List<String[]> read(String file) {
        List<String[]> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(Dex.class.getResourceAsStream("/assets/" + Earth.ID + "/data/" + file + ".txt"), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) if (!l.isBlank()) out.add(l.split("\\|", -1));
        } catch (IOException e) {
            throw new IllegalStateException("Minecraft Earth: couldn't read " + file, e);
        }
        return out;
    }
}
