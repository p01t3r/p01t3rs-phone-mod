package dev.p01t3rearth;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/** One of your mobs. */
public final class Mon {
    public int id;
    public String species;
    public int level = 1;
    /** HP left; what it can have at most depends on the level. */
    public int hp;
    /** Its own bonus (0 to 15) to HP, Attack, Defense and Speed, rolled when caught. */
    public int[] bonus = new int[4];
    public boolean local;      // caught with cheats on, or in creative
    public long caughtAt;
    public String nick;                 // the name you gave it, or null
    public int box = -1, slot = -1;     // its place in the box; -1 in the party

    /** The moves it's using, by name: up to four, chosen at a PC (null in a save from before there was a choice). */
    public List<String> moves;
    /** Ones it knows besides what its species has learned by its level: from before it evolved, or older versions. */
    public List<String> extra = new ArrayList<>();
    public boolean shiny, modified;     // modified: traded from a save marked Modified
    public String from;                 // who it was traded from

    private static final RandomGenerator RNG = RandomGenerator.getDefault();
    public static final int MOVES = 4;

    public static Mon make(Dex.Species s, int level) {
        Mon m = new Mon();
        m.species = s.name;
        m.level = level;
        for (int i = 0; i < 4; i++) m.bonus[i] = RNG.nextInt(16);
        m.latest();
        m.hp = m.maxHp();
        m.caughtAt = System.currentTimeMillis();
        return m;
    }

    public String name() {
        return nick == null || nick.isEmpty() ? species : nick;
    }

    public Dex.Species dex() {
        return Dex.get(species);
    }

    public boolean egg() {
        return dex().egg();
    }

    /** "Lv 12", or "Egg". */
    public String lv() {
        return egg() ? "Egg" : "Lv " + level;
    }

    public int maxHp() {
        return (2 * dex().hp + bonus[0]) * level / 100 + level + 10;
    }

    /** 1 Attack, 2 Defense, 3 Speed. */
    public int stat(int i) {
        Dex.Species s = dex();
        return (2 * (i == 1 ? s.atk : i == 2 ? s.def : s.spd) + bonus[i]) * level / 100 + 5;
    }

    /** The last four it has learned at its level, with at least one that does damage. */
    private void latest() {
        List<Dex.Move> k = known(), now = new ArrayList<>(k.subList(Math.max(0, k.size() - MOVES), k.size()));
        if (now.stream().noneMatch(v -> v.power() > 0)) k.stream().filter(v -> v.power() > 0).reduce((a, b) -> b).ifPresent(v -> now.set(0, v));
        moves = new ArrayList<>(now.stream().map(Dex.Move::name).toList());
    }

    /** Everything it could use: what its species has learned by its level, then the rest. */
    public List<Dex.Move> known() {
        java.util.Set<Dex.Move> out = new java.util.LinkedHashSet<>();
        for (Dex.Learn l : dex().learns) if (l.level() <= level) out.add(l.move());
        if (extra != null) for (String s : extra) if (Dex.MOVES.containsKey(s)) out.add(Dex.MOVES.get(s));
        return new ArrayList<>(out);
    }

    /** The moves it's using: up to four, maybe none. */
    public List<Dex.Move> moves() {
        if (moves == null) {   // from an older save: the ones it had, by the rules there were
            Dex.Move[] all = dex().moves;
            List<Dex.Move> had = new ArrayList<>(List.of(all).subList(0, level >= 30 ? 4 : level >= 15 ? 3 : 2));
            if (had.stream().noneMatch(m -> m.power() > 0)) for (Dex.Move m : all) if (m.power() > 0 && had.size() < 3) had.add(m);
            moves = new ArrayList<>(had.stream().map(Dex.Move::name).toList());
            if (extra == null) extra = new ArrayList<>();
            extra.addAll(moves);
            Save.changed();
        }
        List<Dex.Move> out = new ArrayList<>();
        for (String s : moves) if (Dex.MOVES.containsKey(s) && out.size() < MOVES) out.add(Dex.MOVES.get(s));
        return out;
    }

    /** Puts a move in one of the four places (past the last one: at the end); one it's using already changes places. */
    public void use(Dex.Move v, int place) {
        List<Dex.Move> now = moves();
        List<String> next = new ArrayList<>(now.stream().map(Dex.Move::name).toList());
        int at = next.indexOf(v.name());
        if (place < next.size()) {
            if (at >= 0) next.set(at, next.get(place));
            next.set(place, v.name());
        } else if (at < 0 && next.size() < MOVES) next.add(v.name());
        moves = next;
        Save.changed();
    }

    public void drop(int place) {
        moves();
        if (place < moves.size()) moves.remove(place);
        Save.changed();
    }

    /** Learned something: used straight away while there's a free place. */
    void learned(Dex.Move v) {
        if (moves().size() < MOVES) {
            moves.add(v.name());
            Earth.tell(name() + " learned " + v.name() + "!");
        } else Earth.tell(name() + " can use " + v.name() + " now. Swap moves at a PC");
    }

    public void heal(int amount) {
        hp = Math.min(maxHp(), hp + amount);
    }
}
