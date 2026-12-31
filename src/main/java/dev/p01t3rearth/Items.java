package dev.p01t3rearth;

import java.util.random.RandomGenerator;
import net.minecraft.resources.Identifier;

/** What's in the bag: capsules to catch with (called balls in here and in the save), berries to heal with. */
public enum Items {
    COPPER_BALL("Copper Capsule", "Catches mobs", 1, 0, "p01t3rearth", "textures/item/copper_capsule.png"),
    IRON_BALL("Iron Capsule", "1.5x catch chance", 1.5F, 0, "p01t3rearth", "textures/item/iron_capsule.png"),
    DIAMOND_BALL("Diamond Capsule", "2x catch chance", 2, 0, "p01t3rearth", "textures/item/diamond_capsule.png"),
    NETHERITE_BALL("Netherite Capsule", "Always catches", 255, 0, "p01t3rearth", "textures/item/netherite_capsule.png"),   // from level rewards
    SWEET_BERRIES("Sweet Berries", "Heals 30% HP", 0, 30, "minecraft", "textures/item/sweet_berries.png"),
    GLOW_BERRIES("Glow Berries", "Heals all HP", 0, 100, "minecraft", "textures/item/glow_berries.png");

    public final String label, about;
    public final float ball;      // how much better it catches; 0 for berries
    public final int heal;        // % of its HP; 0 for balls
    public final Identifier icon;
    static final int MAX_SPAWNERS = 6;
    private static final RandomGenerator RNG = RandomGenerator.getDefault();

    Items(String label, String about, float ball, int heal, String space, String path) {
        this.label = label;
        this.about = about;
        this.ball = ball;
        this.heal = heal;
        this.icon = Identifier.fromNamespaceAndPath(space, path);
    }

    public int count() {
        return Save.get().items.getOrDefault(name(), 0);
    }

    void add(int n) {
        Save.get().items.merge(name(), n, Integer::sum);
        Save.changed();
    }

    boolean take() {
        if (count() <= 0) return false;
        add(-1);
        return true;
    }

    /** Feeds a berry to one of your mobs outside a battle. */
    public boolean feed(Mon m) {
        if (heal == 0 || m.hp >= m.maxHp() || !take()) return false;
        m.heal(Math.max(1, m.maxHp() * heal / 100));
        return true;
    }

    /** A bell was rung: some balls, some berries, and mostly a spawner too. One ring a minute, whichever bell it is. */
    static void ring() {
        Save.Data d = Save.get();
        long now = System.currentTimeMillis(), left = d.lastBell + 60_000 - now;
        if (left > 0 && left <= 60_000) {
            Earth.tell("Ring again in " + (left + 999) / 1000 + "s");
            return;
        }
        d.lastBell = now;
        d.bells++;
        int r = RNG.nextInt(100), balls = 2 + RNG.nextInt(3);
        Items ball = r < 70 ? COPPER_BALL : r < 93 ? IRON_BALL : DIAMOND_BALL;
        ball.add(balls);
        Items berry = RNG.nextInt(5) == 0 ? GLOW_BERRIES : SWEET_BERRIES;
        int berries = berry == GLOW_BERRIES ? 1 : 1 + RNG.nextInt(2);
        berry.add(berries);
        String got = balls + " " + ball.label + "s, " + berries + " " + berry.label;
        if (RNG.nextInt(100) < 80 && d.spawners.size() < MAX_SPAWNERS) {
            Save.Hatch h = new Save.Hatch();
            int k = RNG.nextInt(10);
            h.tier = k < 6 ? 1 : k < 9 ? 2 : 3;
            h.metres = h.tier == 1 ? 2000 : h.tier == 2 ? 5000 : 10000;
            d.spawners.add(h);
            got += " and a " + distance(h.metres) + " Spawner";
        }
        Save.changed();
        Earth.tell("Got " + got);
    }

    public static String distance(int metres) {
        return metres < 1000 ? "0." + metres / 100 + " km" : metres / 1000 + " km";
    }
}
