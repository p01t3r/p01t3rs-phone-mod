package dev.p01t3rearth;

import java.util.ArrayList;
import java.util.List;

/** One trade with a friend. What's in it comes from the messages in your Essential chat with them (see EarthTrades). */
public final class Trade {
    /** Asked: one mob is on the table. Offered: both are, and whoever asked has the last word. */
    public enum State { ASKED, OFFERED, DONE, OFF }

    public String id, other;      // and who it's with
    public boolean mine;          // you asked
    public State state = State.ASKED;
    public long time, at;         // when it was asked, and when it went through (by Essential's clock)
    public int give;              // your mob
    public long gave;             // when that one was caught: ids start again in a new save
    public String ours, theirs;   // the two mobs, written out

    public boolean open() {
        return state == State.ASKED || state == State.OFFERED;
    }

    /** A mob in words: id, caught when, species, level, bonuses, marks, moves, and the other moves it knows. */
    public static String write(Mon m, boolean modified) {
        List<String> now = m.moves().stream().map(Dex.Move::name).toList(), more = new ArrayList<>();
        int room = 240;
        for (Dex.Move v : m.known()) {
            if (now.contains(v.name()) || m.dex().learns.stream().anyMatch(l -> l.level() <= m.level && l.move() == v)) continue;
            if ((room -= v.name().length() + 1) >= 0) more.add(v.name());
        }
        return String.join(":", String.valueOf(m.id), String.valueOf(m.caughtAt), m.species, String.valueOf(m.level), m.bonus[0] + "-" + m.bonus[1] + "-" + m.bonus[2] + "-" + m.bonus[3],
                "x" + (m.shiny ? "S" : "") + (m.local ? "L" : "") + (m.modified || modified ? "M" : ""), String.join(",", now), String.join(",", more));
    }

    public static final int PARTS = 8;

    private transient java.util.Map<String, Mon> seen;

    /** The mob that was written out, or null when it makes no sense. */
    public Mon mob(String s) {
        if (s == null) return null;
        try {
            String[] f = s.split(":", -1);
            Dex.Species sp = f.length == PARTS ? Dex.get(f[2]) : null;
            if (sp == null) return null;
            Mon m = Mon.make(sp, Math.max(1, Math.min(Player.MAX_LEVEL, Integer.parseInt(f[3]))));
            String[] b = f[4].split("-");
            for (int i = 0; i < 4; i++) m.bonus[i] = Math.max(0, Math.min(15, Integer.parseInt(b[i])));
            m.shiny = f[5].contains("S");
            m.local = f[5].contains("L");
            m.modified = f[5].contains("M");
            m.moves = legal(sp, f[6], Mon.MOVES);
            m.extra = legal(sp, f[7], 60);
            for (String v : m.moves) if (!m.extra.contains(v)) m.extra.add(v);
            m.hp = m.maxHp();
            return m;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The same, kept for drawing it. */
    public Mon show(String s) {
        if (s == null) return null;
        if (seen == null) seen = new java.util.HashMap<>();
        return seen.computeIfAbsent(s, this::mob);
    }

    /** Moves someone in its family line can learn. */
    private static List<String> legal(Dex.Species s, String names, int most) {
        List<String> out = new ArrayList<>();
        for (String n : names.split(",")) {
            boolean ok = false;
            for (Dex.Species x = s; x != null && !ok; x = Dex.get(x.from)) ok = x.learns.stream().anyMatch(l -> l.move().name().equals(n));
            if (ok && !out.contains(n) && out.size() < most) out.add(n);
        }
        return out;
    }
}
