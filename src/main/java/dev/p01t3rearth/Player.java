package dev.p01t3rearth;

import dev.p01t3rearth.Dex.Rarity;
import dev.p01t3rearth.Dex.Species;
import java.util.List;
import java.util.random.RandomGenerator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/** You: your level, essence, party and buddy, and everything walking does. */
public final class Player {
    public static final int MAX_LEVEL = 100, PARTY = 6;
    private static final RandomGenerator RNG = RandomGenerator.getDefault();

    private Player() {
    }

    // ------------------------------------------------------------------ levels

    /** XP from this level to the next. */
    public static long needed(int level) {
        return 200L * level;
    }

    /** True when it got you to a new level. */
    static boolean xp(long amount) {
        Save.Data d = Save.get();
        if (d.level >= MAX_LEVEL) return false;
        d.xp += amount;
        int before = d.level;
        while (d.level < MAX_LEVEL && d.xp >= needed(d.level)) d.xp -= needed(d.level++);
        if (d.level >= MAX_LEVEL) d.xp = 0;
        Save.changed();
        return d.level > before;
    }

    /** What the next level costs one of your mobs, in its family's essence. */
    public static int levelCost(Mon m) {
        return m.level < 25 ? 1 : m.level < 50 ? 2 : m.level < 75 ? 3 : 4;
    }

    public static final int HATCH_LEVEL = 20;   // what an egg hatches at, or your own level

    /** You were there when the Ender Dragon died: essence, and its egg when you don't have one waiting. */
    static void slayed() {
        Save.Data d = Save.get();
        if (!d.started) return;
        Species egg = Dex.get("Dragon Egg");
        essence(egg, 5);
        boolean has = d.mobs.stream().anyMatch(Mon::egg);
        if (!has) add(Mon.make(egg, 1)).local = Earth.local();
        Earth.tell(has ? "Dragon defeated! +5 Ender Dragon Essence" : "You got a Dragon Egg! +5 Ender Dragon Essence");
    }

    public static int evolveCost(Mon m) {
        if (m.dex().evolutions.stream().anyMatch(s -> s.rarity == Rarity.LEGENDARY)) return 400;
        return m.dex().stage == 1 ? 25 : 100;
    }

    public static int essence(Species s) {
        return Save.get().essence.getOrDefault(s.family, 0);
    }

    static void essence(Species s, int n) {
        Save.get().essence.merge(s.family, n, Integer::sum);
        Save.changed();
    }

    /** A mob can't be above your own level (or 5, so a new player's first mobs can grow). */
    public static int cap() {
        return Math.min(MAX_LEVEL, Math.max(5, Save.get().level));
    }

    public static boolean levelUp(Mon m) {
        int cost = levelCost(m);
        if (m.egg() || m.level >= cap() || essence(m.dex()) < cost || trading(m)) return false;
        List<Dex.Move> knew = m.known();
        m.moves();
        essence(m.dex(), -cost);
        int before = m.maxHp();
        m.level++;
        if (m.hp > 0) m.hp += m.maxHp() - before;
        for (Dex.Move v : m.known()) if (!knew.contains(v)) m.learned(v);
        Save.changed();
        return true;
    }

    public static boolean evolve(Mon m, Species into) {
        int cost = evolveCost(m);
        if (!m.dex().evolutions.contains(into) || essence(m.dex()) < cost || trading(m)) return false;
        m.moves();
        List<Dex.Move> knew = m.known();
        essence(m.dex(), -cost);
        String was = m.name();
        boolean egg = m.egg();
        float hp = m.hp / (float) m.maxHp();
        m.species = into.name;
        if (egg) m.level = Math.min(HATCH_LEVEL, cap());
        m.extra = new java.util.ArrayList<>(knew.stream().map(Dex.Move::name).toList());   // keeps everything it knew
        List<Dex.Move> fresh = m.known();
        fresh.removeAll(knew);
        for (int i = fresh.size() - 1; i >= 0 && m.moves.size() < Mon.MOVES; i--) m.moves.add(fresh.get(i).name());
        m.hp = Math.round(hp * m.maxHp());
        caught(into);
        if (!egg) Earth.tell(was + " evolved into " + into.name + "!");   // an egg has its animation
        Save.changed();
        return true;
    }

    // ------------------------------------------------------------------ your mobs

    public static Mon mon(int id) {
        for (Mon m : Save.get().mobs) if (m.id == id) return m;
        return null;
    }

    public static List<Mon> party() {
        return Save.get().party.stream().map(Player::mon).filter(java.util.Objects::nonNull).toList();
    }

    public static Mon buddy() {
        return mon(Save.get().buddy);
    }

    static void seen(Species s) {
        Save.get().seen.merge(s.name, 1, Integer::sum);
        Save.changed();
    }

    private static void caught(Species s) {
        Save.get().caught.merge(s.name, 1, Integer::sum);
        Save.get().seen.putIfAbsent(s.name, 1);
    }

    /** A new mob: into your collection, and the party when there's room. */
    static Mon add(Mon m) {
        Save.Data d = Save.get();
        m.id = d.nextId++;
        d.mobs.add(m);
        if (d.party.size() < PARTY && !m.egg()) d.party.add(m.id);
        tidy();
        caught(m.dex());
        Save.changed();
        return m;
    }

    /** The first time the app is opened: Phaze, and something to start catching with. */
    public static void begin() {
        Save.Data d = Save.get();
        if (d.started) return;
        d.started = true;
        d.startedAt = System.currentTimeMillis();
        Mon m = add(Mon.make(Dex.get("Phaze"), 5));
        d.buddy = m.id;
        Items.COPPER_BALL.add(20);
        Items.SWEET_BERRIES.add(5);
    }

    public static boolean toggleParty(Mon m) {
        Save.Data d = Save.get();
        Integer id = m.id;
        if (d.party.contains(id)) {
            if (d.party.size() <= 1) return false;   // someone has to stay
            d.party.remove(id);
        } else if (d.party.size() < PARTY && !m.egg()) d.party.add(id);
        else return false;
        tidy();
        Save.changed();
        return true;
    }

    public static final int BOX = 30;   // places in one box

    /** How many boxes there are: always an empty one after the last used. */
    public static int boxes() {
        int last = 0;
        for (Mon m : Save.get().mobs) last = Math.max(last, m.box + 1);
        return Math.max(8, last + 1);
    }

    /** Everyone in the party or in a place of their own in the box (a new one, or from before there were places: the first free). */
    public static void tidy() {
        Save.Data d = Save.get();
        d.party.removeIf(id -> mon(id) == null);
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        List<Mon> lost = new java.util.ArrayList<>();
        for (Mon m : d.mobs) {
            if (d.party.contains(m.id)) m.box = m.slot = -1;
            else if (m.box < 0 || m.slot < 0 || m.slot >= BOX || !taken.add(m.box * BOX + m.slot)) lost.add(m);
        }
        int next = 0;
        for (Mon m : lost) {
            while (!taken.add(next)) next++;
            m.box = next / BOX;
            m.slot = next % BOX;
        }
        if (!lost.isEmpty()) Save.changed();
    }

    public static Mon at(int box, int slot) {
        for (Mon m : Save.get().mobs) if (m.box == box && m.slot == slot) return m;
        return null;
    }

    /** Puts one somewhere else: a place in the box, or in the party ({@code box} -1). Whoever is there takes its old place. */
    public static boolean move(Mon m, int box, int slot) {
        Save.Data d = Save.get();
        int from = d.party.indexOf(m.id);
        if (box < 0) {
            if (m.egg()) return false;   // eggs stay in the box
            if (slot < d.party.size()) {
                Mon o = mon(d.party.get(slot));
                d.party.set(slot, m.id);
                if (from >= 0) d.party.set(from, o.id);
                else {
                    o.box = m.box;
                    o.slot = m.slot;
                }
            } else {   // an empty place: the end of the line
                if (from >= 0) d.party.remove(from);
                d.party.add(m.id);
            }
            m.box = m.slot = -1;
        } else {
            Mon o = at(box, slot);
            if (o == m) return true;
            if (from >= 0 && o != null && o.egg()) return false;
            if (from >= 0) {
                if (o == null && d.party.size() <= 1) return false;   // someone has to stay
                if (o == null) d.party.remove(from);
                else d.party.set(from, o.id);
            }
            if (o != null) {
                o.box = m.box;
                o.slot = m.slot;
            }
            m.box = box;
            m.slot = slot;
        }
        Save.changed();
        return true;
    }

    /** Why {@link #move} said no. */
    public static String stuck(Mon m) {
        return m.egg() || Save.get().party.size() > 1 ? "Eggs stay in the box" : "Your party can't be empty";
    }

    /** A beacon was used: everyone's back to full HP, as often as you like. */
    static void healAll() {
        if (!Save.get().started) return;
        for (Mon m : Save.get().mobs) m.hp = m.maxHp();
        Save.changed();
        Earth.tell("All your mobs are fully healed");
    }

    public static void lead(Mon m) {
        Save.Data d = Save.get();
        Integer id = m.id;
        if (d.party.remove(id)) d.party.add(0, id);
        Save.changed();
    }

    public static void setBuddy(Mon m) {
        if (m.egg()) return;
        Save.Data d = Save.get();
        d.buddy = d.buddy == m.id ? -1 : m.id;
        d.buddyWalked = d.buddyAfk = 0;
        Save.changed();
    }

    /** Lets one go for a bit of its family's essence. Your last mob stays. */
    public static boolean release(Mon m) {
        Save.Data d = Save.get();
        if (d.mobs.size() <= 1 || trading(m) || d.party.size() <= 1 && d.party.contains(m.id)) return false;
        d.mobs.remove(m);
        d.party.remove((Integer) m.id);
        if (d.buddy == m.id) d.buddy = -1;
        essence(m.dex(), 1);
        return true;
    }

    // ------------------------------------------------------------------ level rewards

    /** What reaching a level gives, once you claim it. */
    public static java.util.Map<Items, Integer> rewards(int level) {
        java.util.Map<Items, Integer> out = new java.util.EnumMap<>(Items.class);
        if (level < 2) return out;
        boolean five = level % 5 == 0;
        if (level < 20) {
            out.put(Items.COPPER_BALL, 10);
            out.put(Items.SWEET_BERRIES, 3);
            if (five) out.put(Items.IRON_BALL, 5);
        } else if (level < 50) {
            out.put(Items.IRON_BALL, 10);
            out.put(Items.SWEET_BERRIES, 3);
            if (five) out.put(Items.DIAMOND_BALL, 5);
        } else {
            out.put(Items.DIAMOND_BALL, five ? 15 : 10);
            out.put(Items.GLOW_BERRIES, 1);
        }
        if (five) out.merge(Items.GLOW_BERRIES, 2, Integer::sum);
        if (level == 20 || level == 40 || level >= 60 && level % 10 == 0) out.put(Items.NETHERITE_BALL, 1);
        return out;
    }

    public static boolean canClaim(int level) {
        return level >= 2 && level <= Save.get().level && !Save.get().claimed.contains(level);
    }

    public static int unclaimed() {
        int n = 0;
        for (int i = 2; i <= Save.get().level; i++) if (canClaim(i)) n++;
        return n;
    }

    public static void claim(int level) {
        if (!canClaim(level)) return;
        Save.get().claimed.add(level);
        rewards(level).forEach(Items::add);
        Save.changed();
    }

    // ------------------------------------------------------------------ trading

    /** It's in a trade that isn't over: it can't be let go, levelled up or evolved meanwhile. */
    public static boolean trading(Mon m) {
        for (Trade t : Save.get().trades.values()) if (t.open() && t.give == m.id) return true;
        return false;
    }

    /** A trade went through: yours goes, and theirs takes its place. */
    public static Mon traded(Trade t, String from) {
        Save.Data d = Save.get();
        Mon mine = mon(t.give), got = t.mob(t.theirs);
        if (mine == null || got == null || mine.caughtAt != t.gave) return null;   // not in this save (any more)
        got.level = Math.min(got.level, cap());
        got.hp = got.maxHp();
        got.from = from;
        got.id = d.nextId++;
        int at = d.party.indexOf(mine.id);
        got.box = mine.box;
        got.slot = mine.slot;
        if (at >= 0 && got.egg()) {   // an egg can't take its place in the party: the next one does
            d.party.remove(at);
            got.box = got.slot = -1;
        } else if (at >= 0) d.party.set(at, got.id);
        if (d.buddy == mine.id) d.buddy = -1;
        d.mobs.remove(mine);
        d.mobs.add(got);
        if (d.party.isEmpty()) {
            Mon next = d.mobs.stream().filter(m -> !m.egg()).findFirst().orElse(null);
            if (next == null) add(Mon.make(Dex.get("Phaze"), 5));   // nothing left that can fight: a new start
            else d.party.add(next.id);
        }
        tidy();
        caught(got.dex());
        Save.changed();
        return got;
    }

    // ------------------------------------------------------------------ walking

    public static final int WALK = 1000, AFK = 3600;   // metres, and seconds away, for 1 essence for your buddy's family
    private static float lastYaw, lastPitch;
    private static double lastMouseX, lastMouseY;
    private static long active, counted;   // when you last did something; when time away was last added up

    /** Client tick: time in a world without touching anything (a minute in, it counts). */
    static void afk(Minecraft mc) {
        long now = net.minecraft.util.Util.getMillis();
        LocalPlayer p = mc.player;
        var o = mc.options;
        double mx = dev.p01t3rphone.EarthApp.mouseX(), my = dev.p01t3rphone.EarthApp.mouseY();
        if (mx != lastMouseX || my != lastMouseY || p.getYRot() != lastYaw || p.getXRot() != lastPitch || o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown()
                || o.keyJump.isDown() || o.keyAttack.isDown() || o.keyUse.isDown() || active == 0) active = now;
        lastMouseX = mx;
        lastMouseY = my;
        lastYaw = p.getYRot();
        lastPitch = p.getXRot();
        double gone = Math.min(1, (now - counted) / 1000.0);
        counted = now;
        Mon b = buddy();
        if (b == null || mc.isPaused() || now - active < 60_000) return;
        Save.Data d = Save.get();
        d.buddyAfk += gone;
        if (d.buddyAfk >= AFK) {
            d.buddyAfk -= AFK;
            essence(b.dex(), 1);
            Earth.tell("Your buddy found 1 " + b.dex().family + " Essence");
        }
        if ((now / 1000) % 60 == 0) Save.changed();
    }

    private static double lastX, lastZ;
    private static boolean walking;

    static void stopped() {
        walking = false;
    }

    /** Client tick: distance on foot heals the party slowly, hatches spawners, and earns your buddy essence. */
    static void walk(Minecraft mc) {
        LocalPlayer p = mc.player;
        double x = p.getX(), z = p.getZ(), step = Math.hypot(x - lastX, z - lastZ);
        boolean on = !p.isPassenger() && !p.getAbilities().flying && !p.isFallFlying() && !p.isSpectator();
        boolean count = walking && on && step > 0.001 && step < 3;   // a longer one is a teleport
        lastX = x;
        lastZ = z;
        walking = on;
        Save.Data d = Save.get();
        if (!count || !d.started) return;
        d.walked += step;
        d.healWalked += step;
        d.buddyWalked += step;
        while (d.healWalked >= 100) {   // every 100 blocks: 5% HP for everyone in the party
            d.healWalked -= 100;
            if (Battle.now == null) for (Mon m : party()) m.heal(Math.max(1, m.maxHp() / 20));
        }
        Mon b = buddy();
        if (b == null) d.buddyWalked = 0;
        while (d.buddyWalked >= WALK) {
            d.buddyWalked -= WALK;
            essence(b.dex(), 1);
            Earth.tell("Your buddy found 1 " + b.dex().family + " Essence");
        }
        for (Save.Hatch h : List.copyOf(d.spawners)) {
            if (!h.on || h.ready()) continue;
            h.walked += step;
            if (h.ready()) Earth.tell("A spawner is ready! Open the app");   // it waits for you
        }
        Save.changed();
    }

    /** Opens the first spawner that's ready: what came out, or null when there's none. */
    public static Mon spawn() {
        Save.Data d = Save.get();
        for (Save.Hatch h : d.spawners) if (h.ready()) {
            d.spawners.remove(h);
            return hatch(h);
        }
        return null;
    }

    public static final int SPAWN_ESSENCE = 5;

    private static Mon hatch(Save.Hatch h) {
        int r = RNG.nextInt(100);
        Rarity want = switch (h.tier > 0 ? h.tier : h.metres == 500 ? 1 : h.metres == 1000 ? 2 : 3) {   // further to walk, better mobs
            case 1 -> r < 75 ? Rarity.COMMON : Rarity.UNCOMMON;
            case 2 -> r < 70 ? Rarity.UNCOMMON : Rarity.RARE;
            default -> r < 85 ? Rarity.RARE : Rarity.VERY_RARE;
        };
        List<Species> can = Dex.ALL.stream().filter(s -> s.rarity == want).toList();
        Species s = can.get(RNG.nextInt(can.size()));
        Mon m = Mon.make(s, Math.min(cap(), 5 + RNG.nextInt(6)));
        m.shiny = Model.hasShiny(s) && RNG.nextDouble() < Spawns.SHINY;
        add(m);
        essence(s, SPAWN_ESSENCE);
        Save.changed();
        return m;
    }
}
