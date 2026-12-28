package dev.p01t3rphone;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Maps from Voxy's saved world (when Voxy is installed): places you've been but aren't loaded now, read in the
 * background 32 x 32 blocks at a time and painted onto the map where it's still blank. Voxy is reached by reflection
 * only, so the phone works the same without it.
 */
final class VoxyMap {
    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("voxy");
    private static boolean broken;   // something didn't match this Voxy version: stop trying

    private static Method ofEngine, acquire, release, copyData, getMapper, stateOf, biomeEntries, isLive;
    private static Field entryId, entryBiome;

    /** What one 32 x 32 piece looks like from above: per column the top block, its height, the biome, and under water what's below. */
    record Piece(String place, int x0, int z0, BlockState[] top, BlockState[] under, int[] y, byte[] depth, String[] biome) {
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "p01t3rphone voxy map");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Set<Long> asked = ConcurrentHashMap.newKeySet();
    private static final ConcurrentLinkedQueue<Piece> done = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger waiting = new AtomicInteger();
    private static final Map<String, Biome> biomes = new HashMap<>();
    private static String askedFor = "";

    private VoxyMap() {
    }

    private static boolean ready() {
        if (!PRESENT || broken) return false;
        if (ofEngine != null) return true;
        try {
            Class<?> id = Class.forName("me.cortex.voxy.commonImpl.WorldIdentifier");
            Class<?> engine = Class.forName("me.cortex.voxy.common.world.WorldEngine");
            Class<?> section = Class.forName("me.cortex.voxy.common.world.WorldSection");
            Class<?> mapper = Class.forName("me.cortex.voxy.common.world.other.Mapper");
            Class<?> entry = Class.forName("me.cortex.voxy.common.world.other.Mapper$BiomeEntry");
            ofEngine = id.getMethod("ofEngineNullable", net.minecraft.world.level.Level.class);
            acquire = engine.getMethod("acquireIfExists", int.class, int.class, int.class, int.class);
            isLive = engine.getMethod("isLive");
            getMapper = engine.getMethod("getMapper");
            release = section.getMethod("release");
            copyData = section.getMethod("copyData");
            stateOf = mapper.getMethod("getBlockStateFromBlockId", int.class);
            biomeEntries = mapper.getMethod("getBiomeEntries");
            entryId = entry.getField("id");
            entryBiome = entry.getField("biome");
            return true;
        } catch (Throwable t) {
            broken = true;
            Phone.LOG.warn("Voxy found, but its world can't be read for Maps: {}", t.toString());
            return false;
        }
    }

    /** The engine for this world (null when Voxy has none, or isn't running); a new place starts afresh. */
    private static Object engine(ClientLevel level, String place) {
        if (!place.equals(askedFor)) {   // another world or dimension
            asked.clear();
            done.clear();
            biomes.clear();
            askedFor = place;
            bgCx = Integer.MIN_VALUE;
        }
        try {
            Object engine = ofEngine.invoke(null, level);
            return engine != null && (boolean) isLive.invoke(engine) ? engine : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Asks for one 32 x 32 piece in the background (false if it was asked for already). */
    private static boolean request(Object engine, String place, int sx, int sz, int minY, int maxY) {
        long k = ((long) sx << 32) ^ (sz & 0xFFFFFFFFL);
        if (!asked.add(k)) return false;
        waiting.incrementAndGet();
        WORKER.execute(() -> {
            try {
                Piece p = read(engine, place, sx, sz, minY, maxY);
                if (p != null) done.add(p);
            } catch (Throwable t) {
                asked.remove(k);   // try again later
                Phone.LOG.debug("Voxy map piece {} {}: {}", sx, sz, t.toString());
            } finally {
                waiting.decrementAndGet();
            }
        });
        return true;
    }

    /** The map is showing blocks x0..x1, z0..z1: ask Voxy for the pieces of it not asked for yet (a few at a time). */
    static void want(String place, double x0, double z0, double x1, double z1, double px, double pz) {
        if (!ready()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || place.isEmpty()) return;
        Object engine = engine(level, place);
        if (engine == null || waiting.get() > 24) return;
        int cx0 = (int) Math.floor(x0) >> 5, cx1 = (int) Math.floor(x1) >> 5, cz0 = (int) Math.floor(z0) >> 5, cz1 = (int) Math.floor(z1) >> 5;
        int mx = (int) Math.floor(px) >> 5, mz = (int) Math.floor(pz) >> 5;
        int minY = level.getMinY(), maxY = level.getMaxY();
        // nearest the middle first
        int sent = 0;
        for (int r = 0; sent < 6 && r <= Math.max(Math.max(Math.abs(cx0 - mx), Math.abs(cx1 - mx)), Math.max(Math.abs(cz0 - mz), Math.abs(cz1 - mz))); r++)
            for (int sx = mx - r; sx <= mx + r && sent < 6; sx++)
                for (int sz = mz - r; sz <= mz + r && sent < 6; sz++) {
                    if (Math.max(Math.abs(sx - mx), Math.abs(sz - mz)) != r) continue;   // just this ring
                    if (sx < cx0 || sx > cx1 || sz < cz0 || sz > cz1) continue;
                    if (request(engine, place, sx, sz, minY, maxY)) sent++;
                }
    }

    // the slow background fill: a spiral out from where you are, one piece at a time
    private static final int BG_RINGS = 64;   // out to 64 pieces (2048 blocks) each way
    private static int bgCx = Integer.MIN_VALUE, bgCz, bgRing, bgIdx;
    private static long bgAt;

    /**
     * With the app closed too: every quarter second, when nothing else is being read, one more piece of Voxy's world
     * around you, spiralling outwards. Moving far away starts a new spiral (pieces already read are skipped).
     */
    static void background(String place, double px, double pz) {
        if (!ready() || place.isEmpty()) return;
        long now = net.minecraft.util.Util.getMillis();
        if (now - bgAt < 250 || waiting.get() > 0) return;
        bgAt = now;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        Object engine = engine(level, place);
        if (engine == null) return;
        int mx = (int) Math.floor(px) >> 5, mz = (int) Math.floor(pz) >> 5;
        if (bgCx == Integer.MIN_VALUE || Math.abs(mx - bgCx) > 8 || Math.abs(mz - bgCz) > 8) {
            bgCx = mx;
            bgCz = mz;
            bgRing = 0;
            bgIdx = 0;
        }
        int minY = level.getMinY(), maxY = level.getMaxY();
        for (int tries = 0; tries < 512 && bgRing <= BG_RINGS; tries++) {
            int sx, sz;
            if (bgRing == 0) {
                sx = bgCx;
                sz = bgCz;
            } else {   // ring r has 8r pieces: along the top, right, bottom and left
                int side = bgIdx / (2 * bgRing), t = bgIdx % (2 * bgRing), r = bgRing;
                sx = bgCx + switch (side) {
                    case 0 -> -r + t;
                    case 1 -> r;
                    case 2 -> r - t;
                    default -> -r;
                };
                sz = bgCz + switch (side) {
                    case 0 -> -r;
                    case 1 -> -r + t;
                    case 2 -> r;
                    default -> r - t;
                };
            }
            if (++bgIdx >= Math.max(1, 8 * bgRing)) {
                bgRing++;
                bgIdx = 0;
            }
            if (request(engine, place, sx, sz, minY, maxY)) return;
        }
    }

    /** Pieces read since last time (on the game's thread, to paint them). */
    static Piece next() {
        return done.poll();
    }

    /** A biome by Voxy's name for it ("minecraft:plains"). */
    static Biome biome(ClientLevel level, String name) {
        if (name == null) return null;
        return biomes.computeIfAbsent(name, n -> {
            try {
                return level.registryAccess().lookupOrThrow(Registries.BIOME).getValue(Identifier.parse(n));
            } catch (Throwable t) {
                return null;
            }
        });
    }

    // ------------------------------------------------------------------ the background thread

    // Voxy's packed ids: air, block and biome bits (as in its Mapper)
    private static boolean air(long id) {
        return (id & 140737354137600L) == 0L;
    }

    private static int blockId(long id) {
        return (int) (id >> 27 & 1048575L);
    }

    private static int biomeId(long id) {
        return (int) (id >> 47 & 511L);
    }

    private static Piece read(Object engine, String place, int sx, int sz, int minY, int maxY) throws Exception {
        int syTop = (maxY - 1) >> 5, syBottom = minY >> 5, n = syTop - syBottom + 1;
        long[][] data = new long[n][];
        boolean any = false;
        for (int i = 0; i < n; i++) {
            Object sec = acquire.invoke(engine, 0, sx, syTop - i, sz);
            if (sec == null) continue;
            try {
                data[i] = (long[]) copyData.invoke(sec);
                any = true;
            } finally {
                release.invoke(sec);
            }
        }
        if (!any) return null;
        Object mapper = getMapper.invoke(engine);
        Map<Integer, String> biomeNames = new HashMap<>();
        for (Object e : (Object[]) biomeEntries.invoke(mapper)) if (e != null) biomeNames.put(entryId.getInt(e), (String) entryBiome.get(e));
        Map<Integer, BlockState> states = new HashMap<>();
        BlockState[] top = new BlockState[1024], under = new BlockState[1024];
        int[] ys = new int[1024];
        byte[] depth = new byte[1024];
        String[] biome = new String[1024];
        boolean found = false;
        for (int z = 0; z < 32; z++)
            for (int x = 0; x < 32; x++) {
                int col = z * 32 + x;
                outer:
                for (int i = 0; i < n; i++) {
                    long[] d = data[i];
                    if (d == null) continue;
                    for (int y = 31; y >= 0; y--) {
                        long id = d[y << 10 | z << 5 | x];
                        if (air(id)) continue;
                        int bid = blockId(id);
                        BlockState s = states.get(bid);
                        if (s == null) {
                            s = (BlockState) stateOf.invoke(mapper, bid);
                            states.put(bid, s);
                        }
                        if (s == null || s.isAir()) continue;
                        if (top[col] == null) {
                            top[col] = s;
                            ys[col] = ((syTop - i) << 5) + y;
                            biome[col] = biomeNames.get(biomeId(id));
                            found = true;
                            if (s.getFluidState().isEmpty()) break outer;
                            continue;
                        }
                        // under water: count how deep until the bottom
                        if (!s.getFluidState().isEmpty()) {
                            if (++depth[col] >= 24) break outer;
                            continue;
                        }
                        under[col] = s;
                        break outer;
                    }
                }
            }
        return found ? new Piece(place, sx << 5, sz << 5, top, under, ys, depth, biome) : null;
    }
}
