package dev.p01t3rearth;

import dev.p01t3rearth.Dex.Rarity;
import dev.p01t3rearth.Dex.Species;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Where the wild mobs are. Nothing is random or remembered: everything comes from the fixed seed, the place and the
 * real-world time (UTC), so every phone works out the same mobs in the same places on every server and world.
 * Every 3 minutes each 32 x 32 cell has a 40% chance of a spawn, unless 2 are there already; they stay 20 minutes.
 */
public final class Spawns {
    private static final long SEED = 0x5E0F_EA27_4B10_C5L;
    private static final long SLOT = 180_000, LIFE = 1_200_000;
    static final double SHINY = 1 / 256.0;
    private static final int CELL = 32, RANGE = 48, LEAN = (int) ((LIFE - 1) / SLOT);   // a spawn is still there for this many slots after its own

    /** A wild mob that's about: where its seed point is, and where that puts it in this world right now. */
    public static final class Wild {
        public String key;
        public long until;
        int seedX, seedY, seedZ, homeX, homeZ;   // home: the seed point the mob was picked at (a cluster's middle)
        long hash;
        public Species species;
        public int level;
        public double x, y, z;
        public boolean cluster, placed, shiny;

        /** A second stage you've never caught is ??? until you're close. */
        public boolean unknown(double px, double py, double pz) {
            return species.stage > 1 && !Save.get().caught.containsKey(species.name) && distance(px, py, pz) > World.REACH;
        }

        public String name(boolean unknown) {
            return unknown ? "???" : (shiny ? "Shiny " : "") + species.name;
        }

        public double distance(double px, double py, double pz) {
            return Math.sqrt((x - px) * (x - px) + (y - py) * (y - py) + (z - pz) * (z - pz));
        }
    }

    private static Map<String, Wild> near = new HashMap<>();
    private static List<Wild> shown = List.of();
    private static int wait;

    private Spawns() {
    }

    /** The wild mobs around you that you haven't caught or beaten. */
    public static List<Wild> around() {
        return shown;
    }

    static void clear() {
        near = new HashMap<>();
        shown = List.of();
        wait = 0;
    }

    // ------------------------------------------------------------------ the dice

    private static long mix(long h) {
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return h ^ h >>> 31;
    }

    static long hash(long... v) {
        long h = SEED;
        for (long x : v) h = mix(h * 0x9E3779B97F4A7C15L + x + 0x632BE59BD9B4E019L);
        return h;
    }

    /** 0 to 1 from a hash. */
    private static double unit(long h) {
        return (h >>> 11) * 0x1.0p-53;
    }

    private static boolean rolls(int dim, int cx, int cz, long slot) {
        return unit(hash(dim, cx, cz, slot, 1)) < 0.4;
    }

    /**
     * The slots whose spawns are in a cell now. Whether a cell was full depends on what came before, so this goes back
     * to a quiet stretch long enough that the cell must have been empty, and plays it forward from there: the answer
     * is the same whenever a phone starts looking.
     */
    static List<Long> active(int dim, int cx, int cz, long now) {
        long slot = Math.floorDiv(now, SLOT), s = slot;
        for (int quiet = 0; quiet < LEAN; quiet++) if (rolls(dim, cx, cz, --s)) quiet = -1;
        List<Long> in = new ArrayList<>();
        for (long t = s; t <= slot; t++) {
            long at = t;
            in.removeIf(a -> (at - a) * SLOT >= LIFE);
            if (in.size() < 2 && rolls(dim, cx, cz, t)) in.add(t);
        }
        in.removeIf(a -> now - a * SLOT >= LIFE);
        return in;
    }

    // ------------------------------------------------------------------ around you

    /** The Nether and the End have layouts of their own; every other world shares the Overworld's. */
    static int dimension(Level level) {
        if (level.dimension() == Level.NETHER || level.dimensionTypeRegistration().is(BuiltinDimensionTypes.NETHER)) return 1;
        if (level.dimension() == Level.END || level.dimensionTypeRegistration().is(BuiltinDimensionTypes.END)) return 2;
        return 0;
    }

    static void tick(Minecraft mc) {
        if (--wait > 0) return;
        wait = 10;   // twice a second
        ClientLevel level = mc.level;
        long now = System.currentTimeMillis();
        int dim = dimension(level), px = mc.player.getBlockX(), pz = mc.player.getBlockZ(), reach = RANGE + 10;
        Map<String, Wild> found = new HashMap<>();
        for (int cx = Math.floorDiv(px - reach, CELL); cx <= Math.floorDiv(px + reach, CELL); cx++)
            for (int cz = Math.floorDiv(pz - reach, CELL); cz <= Math.floorDiv(pz + reach, CELL); cz++)
                for (long slot : active(dim, cx, cz, now)) add(level, dim, cx, cz, slot, found);
        near = found;
        Map<String, Long> used = Save.get().used;
        List<Wild> out = new ArrayList<>();
        for (Wild w : found.values()) if (w.placed && !used.containsKey(w.key) && Math.hypot(w.x - mc.player.getX(), w.z - mc.player.getZ()) <= RANGE) out.add(w);
        shown = out;
    }

    private static void add(ClientLevel level, int dim, int cx, int cz, long slot, Map<String, Wild> found) {
        long h = hash(dim, cx, cz, slot, 2);
        int x = cx * CELL + (int) (unit(hash(h, 1)) * CELL), z = cz * CELL + (int) (unit(hash(h, 2)) * CELL);
        int y = dim == 0 ? -64 + (int) (unit(hash(h, 3)) * 384) : (int) (unit(hash(h, 3)) * (dim == 1 ? 128 : 256));
        if (!level.hasChunk(x >> 4, z >> 4)) return;
        Species s = species(level, dim, x, y, z, h);
        boolean cluster = unit(hash(h, 5)) < 0.01 && s.stage == 1 && s.rarity.ordinal() < Rarity.RARE.ordinal();
        java.util.UUID you = Minecraft.getInstance().getUser().getProfileId();
        int count = cluster ? 2 + (int) (unit(hash(h, 6)) * 9) : 1;
        for (int i = 0; i < count; i++) {
            Wild w = new Wild();
            w.key = dim + ":" + cx + ":" + cz + ":" + slot + ":" + i;
            w.until = slot * SLOT + LIFE;
            w.cluster = cluster;
            w.hash = hash(h, 7, i);
            w.species = s;
            int low = s.stage > 1 ? EVOLVED_LEVEL : 1;
            w.level = low + (int) (unit(hash(w.hash, 1)) * (Player.cap() - low + 1));   // never above what yours can be
            w.shiny = Model.hasShiny(s) && unit(hash(w.hash, 9, you.getMostSignificantBits(), you.getLeastSignificantBits())) < SHINY;   // for you alone, and the same every time you look
            double turn = unit(hash(w.hash, 2)) * Math.PI * 2, out = i == 0 ? 0 : 1.5 + unit(hash(w.hash, 3)) * 8.5;
            w.homeX = x;
            w.homeZ = z;
            w.seedX = x + (int) Math.round(Math.cos(turn) * out);
            w.seedZ = z + (int) Math.round(Math.sin(turn) * out);
            w.seedY = y;
            place(level, w);
            found.put(w.key, w);
        }
    }

    /**
     * Puts it in the world: from its seed point, unless its block and the two above are all clear it goes down to the
     * first place where they are (none: the highest block there); from there it drops to the ground, or onto water when
     * it comes from above. Done again all the time, so when blocks change it falls to its new floor, the same on every phone.
     */
    private static void place(ClientLevel level, Wild w) {
        w.placed = false;
        int x = w.seedX, z = w.seedZ, min = level.getMinY();
        if (!level.hasChunk(x >> 4, z >> 4) || !level.getWorldBorder().isWithinBounds(x + 0.5, z + 0.5)) return;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);   // just above the highest block
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 3 && !clear(level, p.set(x, top, z)); i++) top++;   // carpet, thick snow, a flower pot: not counted as the highest block, but in the way
        boolean roof = level.dimensionType().hasCeiling();
        int y = settle(level, x, Math.max(min, Math.min(w.seedY, roof ? 120 : top)), z, min);
        if (y == STUCK) {
            y = settle(level, x, roof ? 120 : top, z, min);
            if (y == STUCK && !roof) y = top;
        }
        if (y <= min) return;   // nothing under it at all (the End's void)
        w.x = x + 0.5;
        w.y = top(level, x, y, z);
        w.z = z + 0.5;
        w.placed = true;
    }

    private static final int STUCK = Integer.MIN_VALUE;

    /** Down from y to somewhere to stand with room (three clear blocks): the lowest level if it falls out of the world, STUCK if there's no room. */
    private static int settle(ClientLevel level, int x, int y, int z, int min) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        for (; y > min; y--) {
            if (!room(level, p, y)) continue;
            boolean wet = !level.getFluidState(p.setY(y)).isEmpty();
            while (y > min) {
                p.setY(y - 1);
                if (solid(level, p) || !wet && !level.getFluidState(p).isEmpty()) break;
                y--;
            }
            if (y <= min) return min;
            if (room(level, p, y)) return y;   // or it came down in some leaves: on down
        }
        return STUCK;
    }

    private static final int TALL = 3;

    /** Its block and the ones above it, three in all, are clear. */
    private static boolean room(ClientLevel level, BlockPos.MutableBlockPos p, int y) {
        for (int i = 0; i < TALL; i++) if (!clear(level, p.setY(y + i))) return false;
        return true;
    }

    /** Nothing in the way (air, water, plants you walk through); leaves are, though a mob drops through them. */
    private static boolean clear(ClientLevel level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** The exact height to stand at, for feet in block y: on top of a slab, a lantern, some snow... as high as that really is. */
    static double top(ClientLevel level, int x, int y, int z) {
        BlockPos p = new BlockPos(x, y, z), under = p.below();
        BlockState in = level.getBlockState(p);
        if (in.getBlock() instanceof net.minecraft.world.level.block.SnowLayerBlock) return y + in.getShape(level, p).max(net.minecraft.core.Direction.Axis.Y);
        if (!solid(level, under)) return y;
        var shape = level.getBlockState(under).getShape(level, under);
        return shape.isEmpty() ? y : y - 1 + Math.min(1, shape.max(net.minecraft.core.Direction.Axis.Y));
    }

    static boolean solid(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return !s.isAir() && !(s.getBlock() instanceof LeavesBlock) && !s.getCollisionShape(level, p).isEmpty();
    }

    // ------------------------------------------------------------------ which mob

    private static final MethodHandle BIOME = biomeMethod();   // 26.4 takes x, y, z; 26.3 a position

    private static MethodHandle biomeMethod() {
        MethodHandles.Lookup l = MethodHandles.publicLookup();
        try {
            return l.findVirtual(Level.class, "getBiome", MethodType.methodType(Holder.class, int.class, int.class, int.class));
        } catch (ReflectiveOperationException e) {
            try {
                return l.findVirtual(Level.class, "getBiome", MethodType.methodType(Holder.class, BlockPos.class));
            } catch (ReflectiveOperationException e2) {
                throw new IllegalStateException(e2);
            }
        }
    }

    @SuppressWarnings("unchecked")
    static String biome(Level level, int x, int y, int z) {
        try {
            Holder<Biome> b = (Holder<Biome>) (BIOME.type().parameterCount() == 4 ? BIOME.invoke(level, x, y, z) : BIOME.invoke(level, new BlockPos(x, y, z)));
            return b.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
        } catch (Throwable t) {
            return "";
        }
    }

    /** The kinds of place a spot counts as (the words in the mob list's biome column). */
    static Set<String> places(Level level, int dim, int x, int y, int z) {
        String b = biome(level, x, y, z);
        Set<String> t = new HashSet<>();
        t.add("any");
        if (dim == 1) {
            t.add(b.contains("crimson") ? "crimson" : b.contains("warped") ? "warped" : b.contains("soul") ? "soul" : b.contains("basalt") ? "basalt" : "wastes");
            return t;
        }
        if (dim == 2) {
            t.add("end");
            return t;
        }
        if (y < level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 6 && level.getFluidState(new BlockPos(x, y, z)).isEmpty()) {   // under the ground
            t.add("cave");
            if (b.contains("lush")) t.add("lush");
            if (b.contains("dripstone") || b.contains("sulfur")) t.add("dripstone");
            if (b.contains("deep_dark")) t.add("deepdark");
            return t;
        }
        if (b.contains("ocean")) return Set.of("any", "ocean");
        if (b.contains("river")) return Set.of("any", "river");
        t.add(b.contains("beach") || b.contains("shore") ? "beach"   // one kind each, so every biome has its own mobs
                : b.contains("cherry") ? "cherry"
                : b.contains("pale") ? "pale"
                : b.contains("meadow") ? "meadow"
                : b.contains("mushroom") ? "mushroom"
                : b.contains("desert") ? "desert"
                : b.contains("badlands") ? "badlands"
                : b.contains("savanna") ? "savanna"
                : b.contains("jungle") ? "jungle"
                : b.contains("swamp") ? "swamp"
                : b.contains("windswept") || b.contains("peaks") || b.contains("slopes") ? "mountain"
                : b.contains("snow") || b.contains("ice") || b.contains("frozen") || b.equals("grove") ? "snow"
                : b.contains("dark_forest") ? "darkforest"
                : b.contains("taiga") ? "taiga"
                : b.contains("forest") || b.contains("birch") ? "forest"
                : "plains");   // and any biome that isn't known
        return t;
    }

    private static final Set<String> NO_SKY = Set.of("wastes", "crimson", "warped", "soul", "basalt", "end");

    private static boolean fits(Species s, Set<String> places, long clock, boolean rain, boolean storm) {
        boolean here = false;
        for (String p : s.where) here |= places.contains(p);
        if (!here) return false;
        if (places.contains("cave") || places.stream().anyMatch(NO_SKY::contains)) return s.when != 'r' && s.when != 's';   // no sky, no night or day
        boolean night = clock >= 13000 && clock < 23000;
        return switch (s.when) {
            case 'n' -> night;
            case 'd' -> !night;
            case 'r' -> rain;
            case 's' -> storm;
            default -> true;
        };
    }

    /** Is it night in the world (the night-time moves and mobs)? */
    static boolean night(Level level) {
        long clock = Math.floorMod(level.getOverworldClockTime(), 24000L);
        return clock >= 13000 && clock < 23000;
    }

    /**
     * How rare it is comes from the seed; which mob, from the biome at the seed point, the time of day and the weather
     * as they are now. Every mob that could be here draws a number from the seed and the highest wins, so when night
     * falls only the spots where a night mob drew higher change, on every phone at once.
     */
    private static Species species(ClientLevel level, int dim, int x, int y, int z, long h) {
        return choose(places(level, dim, x, y, z), Math.floorMod(level.getOverworldClockTime(), 24000L), level.isRaining(), level.isThundering(), h);
    }

    static final double EVOLVED = 0.05;    // spawns that are a second stage, where the biome has one
    static final int EVOLVED_LEVEL = 20;   // they're never below this, so they only come once you've got this far

    private static Species choose(Set<String> places, long clock, boolean rain, boolean storm, long h) {
        if (Player.cap() >= EVOLVED_LEVEL && unit(hash(h, 10)) < EVOLVED) {
            Species s = pick(-1, places, clock, rain, storm, h);
            if (s != null) return s;
        }
        double r = unit(hash(h, 4));
        int tier = r < 0.6 ? 0 : r < 0.9 ? 1 : r < 0.99 ? 2 : 3;
        Species s = pick(tier, places, clock, rain, storm, h);
        for (int t = tier - 1; s == null && t >= 0; t--) s = pick(t, places, clock, rain, storm, h);   // none that rare here: a commoner one of its own,
        for (int t = tier + 1; s == null && t < 4; t++) s = pick(t, places, clock, rain, storm, h);     // or else a rarer one
        return s == null ? Dex.ALL.get(0) : s;
    }

    /** One of a rarity (0 to 3), or a second stage (-1), that could be here now. */
    private static Species pick(int tier, Set<String> places, long clock, boolean rain, boolean storm, long h) {
        Species best = null;
        long high = Long.MIN_VALUE;
        for (Species s : Dex.ALL) {
            if ((tier < 0 ? s.stage == 1 : s.stage > 1 || s.rarity.ordinal() != tier) || !fits(s, places, clock, rain, storm)) continue;
            long draw = hash(h, 8, s.name.hashCode());
            if (best == null || draw > high) {
                best = s;
                high = draw;
            }
        }
        return best;
    }
}
