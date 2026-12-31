package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The Maps app's map: what you've seen from above (the highest block of every column), coloured like Xaero's
 * maps do it: each block's own texture averaged, tinted by its biome (grass, leaves, water), shaded by height,
 * water see-through to the bottom when shallow. Kept in 256 x 256 block tiles per world and dimension, saved as
 * pictures in config/p01t3rphone_maps.
 */
final class MapData {
    static final int TILE = 256;
    private static final Path ROOT = FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_maps");
    private static final int MAX_TILES = 64;

    /** A tile: its pixels (0 = never seen), a texture once it's been shown, and whether it needs saving / uploading. */
    static final class Tile {
        final int tx, tz;
        final int[] px = new int[TILE * TILE];
        Platform.Dyn tex;
        Identifier id;
        boolean dirtyDisk, dirtyTex = true;
        long usedAt;

        Tile(int tx, int tz) {
            this.tx = tx;
            this.tz = tz;
        }
    }

    private static final Map<Long, Tile> tiles = new LinkedHashMap<>();
    private static final Map<Long, Long> scannedAt = new HashMap<>();
    private static final java.util.Set<Long> noFile = new java.util.HashSet<>();   // tiles known not to be on disk
    private static final Map<BlockState, int[]> blockColors = new IdentityHashMap<>();   // {colour, tint index (-1 none)}
    private static final Map<Identifier, Integer> spriteColors = new HashMap<>();
    private static String place = "";   // world + dimension folder
    private static int ring = -1;   // the chunk you're in comes first
    private static long savedAt;
    private static int texCount;

    private MapData() {
    }

    private static long key(int tx, int tz) {
        return ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
    }

    // ------------------------------------------------------------------ which world

    /** A folder name for this server or single player world, and the dimension. */
    static String placeNow(Minecraft mc) {
        String world;
        if (mc.getSingleplayerServer() != null)
            world = "sp_" + mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize().getFileName();
        else if (mc.getCurrentServer() != null) world = "mp_" + mc.getCurrentServer().ip;
        else world = "unknown";
        String dim = mc.level == null ? "none" : mc.level.dimension().identifier().toString();
        return clean(world) + "/" + clean(dim);
    }

    private static String clean(String s) {
        return s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }

    /** Left the world (or changed dimension): save everything and start over. */
    static void leave() {
        saveAll(true);
        for (Tile t : tiles.values()) release(t);
        tiles.clear();
        scannedAt.clear();
        noFile.clear();
        ring = -1;
        place = "";
    }

    // ------------------------------------------------------------------ scanning

    /** Each tick (while Maps is installed): look at a few loaded chunks around you. */
    private static int idleTick;

    static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        String now = placeNow(mc);
        if (!now.equals(place)) {
            if (!place.isEmpty()) leave();
            place = now;
            blockColors.clear();   // a new world can have different textures (resource packs)
        }
        ClientLevel level = mc.level;
        int pcx = mc.player.blockPosition().getX() >> 4, pcz = mc.player.blockPosition().getZ() >> 4;
        int r = Math.max(2, mc.options.getEffectiveRenderDistance());
        long t = Util.getMillis();
        int done = 0;
        // walk outwards in rings from you, a few chunks a tick; each chunk again after a while
        // a few chunks a tick while you're looking at Maps; in the background one (Lite mode: one every 4 ticks)
        boolean looking = Phone.held() && (PhoneUI.page == PhoneUI.Page.MAPS || PhoneUI.page == PhoneUI.Page.ADDON);
        int budget = looking ? 3 : PhoneConfig.lite ? (++idleTick % 4 == 0 ? 1 : 0) : 1;
        for (int tries = 0; tries < 64 && done < budget; tries++) {
            ring = (ring + 1) % ((2 * r + 1) * (2 * r + 1));
            int[] off = spiral(ring);
            int cx = pcx + off[0], cz = pcz + off[1];
            long k = key(cx, cz);
            Long at = scannedAt.get(k);
            if (at != null && t - at < (Math.abs(off[0]) <= 1 && Math.abs(off[1]) <= 1 ? 2000 : 20000)) continue;
            if (!level.hasChunk(cx, cz)) continue;
            scan(level, level.getChunk(cx, cz));
            scannedAt.put(k, t);
            done++;
        }
        if (mc.player != null) VoxyMap.background(place, mc.player.getX(), mc.player.getZ());   // Voxy's world, slowly, all the time
        for (int i = 0; i < 4; i++) {   // pieces read from Voxy's world
            VoxyMap.Piece piece = VoxyMap.next();
            if (piece == null) break;
            paint(level, piece);
        }
        if (t - savedAt > 30000) {
            savedAt = t;
            saveAll(false);
        }
    }

    /** This world and dimension's folder name ("" when not in a world). */
    static String place() {
        return place;
    }

    /** A piece of Voxy's world, painted where the map is still blank (what you've seen yourself stays). */
    private static void paint(ClientLevel level, VoxyMap.Piece p) {
        if (!p.place().equals(place)) return;
        Tile tile = tile(Math.floorDiv(p.x0(), TILE), Math.floorDiv(p.z0(), TILE), true);
        boolean changed = false;
        for (int lz = 0; lz < 32; lz++)
            for (int lx = 0; lx < 32; lx++) {
                int col = lz * 32 + lx;
                BlockState s = p.top()[col];
                if (s == null) continue;
                int x = p.x0() + lx, z = p.z0() + lz;
                int i = (z - tile.tz * TILE) * TILE + (x - tile.tx * TILE);
                if (tile.px[i] != 0) continue;
                Biome b = VoxyMap.biome(level, p.biome()[col]);
                int c;
                if (s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                    BlockState under = p.under()[col];
                    int bottom = under != null ? color(level, under, b, x, z) : 0xFF3F3F3F;
                    int water = multiply(0xFF000000 | (b != null ? b.getWaterColor() : 0x3F76E4), 0xFFB0B0B0);
                    c = Canvas.lerp(bottom, water, Math.min(0.9F, 0.5F + p.depth()[col] * 0.06F));
                } else {
                    c = color(level, s, b, x, z);
                    int y = p.y()[col], north = lz > 0 && p.top()[col - 32] != null ? p.y()[col - 32] : y;
                    c = scale(c, y > north ? 1.12F : y < north ? 0.86F : 1F);
                }
                tile.px[i] = c | 0xFF000000;
                changed = true;
            }
        if (changed) {
            tile.dirtyDisk = true;
            tile.dirtyTex = true;
        }
    }

    /** A block's colour, tinted for a biome we only know by name (Voxy's world: the chunk isn't loaded). */
    private static int color(ClientLevel level, BlockState s, Biome b, int x, int z) {
        if (b == null) return color(level, s, new BlockPos(x, 64, z));
        int[] c = blockColors.computeIfAbsent(s, MapData::baseColor);
        if (c[1] < 0) return c[0];
        int tint;
        if (s.is(Blocks.SPRUCE_LEAVES) || s.is(Blocks.BIRCH_LEAVES) || s.is(Blocks.MANGROVE_LEAVES) || s.is(Blocks.LILY_PAD))
            return color(level, s, BlockPos.ZERO);   // these are always the same colour
        else if (s.is(net.minecraft.tags.BlockTags.LEAVES) || s.is(Blocks.VINE)) tint = b.getFoliageColor();
        else if (!s.getFluidState().isEmpty()) tint = b.getWaterColor();
        else tint = b.getGrassColor(x, z);
        return multiply(c[0], 0xFF000000 | tint);
    }

    /** The n-th chunk of a square spiral round (0, 0). */
    private static int[] spiral(int n) {
        if (n == 0) return new int[]{0, 0};
        int k = (int) Math.ceil((Math.sqrt(n + 1) - 1) / 2), t = 2 * k + 1, m = t * t;
        t--;
        if (n >= m - t) return new int[]{k - (m - n), -k};
        m -= t;
        if (n >= m - t) return new int[]{-k, -k + (m - n)};
        m -= t;
        if (n >= m - t) return new int[]{-k + (m - n), k};
        return new int[]{k, k - (m - n - t)};
    }

    private static void scan(ClientLevel level, LevelChunk chunk) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        Tile tile = tile(Math.floorDiv(x0, TILE), Math.floorDiv(z0, TILE), true);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        boolean changed = false;
        int minY = level.getMinY();
        for (int lz = 0; lz < 16; lz++)
            for (int lx = 0; lx < 16; lx++) {
                int x = x0 + lx, z = z0 + lz;
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
                if (y < minY) continue;
                p.set(x, y, z);
                BlockState s = chunk.getBlockState(p);
                if (s.isAir()) continue;
                int c;
                if (!s.getFluidState().isEmpty() && s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                    // water: see the bottom through it, less the deeper it is
                    int depth = 0;
                    BlockState under = s;
                    while (depth < 24 && p.getY() > minY) {
                        p.setY(p.getY() - 1);
                        under = chunk.getBlockState(p);
                        if (under.getFluidState().isEmpty()) break;
                        depth++;
                    }
                    int bottom = under.getFluidState().isEmpty() && !under.isAir() ? color(level, under, p) : 0xFF3F3F3F;
                    p.set(x, y, z);
                    int water = 0xFF000000 | net.minecraft.client.renderer.BiomeColors.getAverageWaterColor(level, p);
                    water = multiply(water, 0xFFB0B0B0);
                    c = Canvas.lerp(bottom, water, Math.min(0.9F, 0.5F + depth * 0.06F));
                } else {
                    c = color(level, s, p);
                    // shading: lighter facing a drop to the north, darker below a rise (like a lit relief)
                    int north = level.hasChunk((x) >> 4, (z - 1) >> 4) ? level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - 1) - 1 : y;
                    float shade = y > north ? 1.12F : y < north ? 0.86F : 1F;
                    c = scale(c, shade);
                }
                int i = (z - tile.tz * TILE) * TILE + (x - tile.tx * TILE);
                c |= 0xFF000000;
                if (tile.px[i] != c) {
                    tile.px[i] = c;
                    changed = true;
                }
            }
        if (changed) {
            tile.dirtyDisk = true;
            tile.dirtyTex = true;
        }
    }

    /** A block's colour on the map: its top texture's average, tinted where the block is tinted (biome). */
    private static int color(ClientLevel level, BlockState s, BlockPos p) {
        int[] c = blockColors.computeIfAbsent(s, MapData::baseColor);
        if (c[1] < 0) return c[0];
        try {
            var src = Minecraft.getInstance().getBlockColors().getTintSource(s, c[1]);
            if (src == null) return c[0];
            return multiply(c[0], 0xFF000000 | src.colorInWorld(s, level, p));
        } catch (Throwable t) {
            return c[0];
        }
    }

    private static int[] baseColor(BlockState s) {
        try {
            var model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(s);
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(42), parts);
            for (BlockStateModelPart part : parts) {
                List<BakedQuad> qs = part.getQuads(Direction.UP);
                if (qs.isEmpty()) qs = part.getQuads(null);
                if (qs.isEmpty()) continue;
                // grass blocks have a tinted overlay on the side, but their top is one tinted texture
                BakedQuad q = qs.get(0);
                Identifier sprite = q.materialInfo().sprite().contents().name();
                return new int[]{spriteColor(sprite), q.materialInfo().tintIndex()};
            }
            var sp = model.particleMaterial().sprite();
            return new int[]{spriteColor(sp.contents().name()), -1};
        } catch (Throwable t) {
            int mc = s.getMapColor(Minecraft.getInstance().level, BlockPos.ZERO).col;
            return new int[]{0xFF000000 | mc, -1};
        }
    }

    /** A texture's average colour (its first frame, the opaque pixels), read from the resource packs. */
    private static int spriteColor(Identifier sprite) {
        return spriteColors.computeIfAbsent(sprite, id -> {
            Identifier file = Identifier.fromNamespaceAndPath(id.getNamespace(), "textures/" + id.getPath() + ".png");
            try {
                var res = Minecraft.getInstance().getResourceManager().getResource(file);
                if (res.isEmpty()) return 0xFF808080;
                BufferedImage img;
                try (var in = res.get().open()) {
                    img = ImageIO.read(in);
                }
                int w = img.getWidth(), h = Math.min(img.getHeight(), w);   // animated: the first frame
                long r = 0, g = 0, b = 0, n = 0;
                for (int y = 0; y < h; y++)
                    for (int x = 0; x < w; x++) {
                        int c = img.getRGB(x, y);
                        if ((c >>> 24) < 128) continue;
                        r += (c >> 16) & 255;
                        g += (c >> 8) & 255;
                        b += c & 255;
                        n++;
                    }
                if (n == 0) return 0xFF808080;
                return 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
            } catch (Exception e) {
                return 0xFF808080;
            }
        });
    }

    private static int multiply(int a, int b) {
        int r = ((a >> 16) & 255) * ((b >> 16) & 255) / 255, g = ((a >> 8) & 255) * ((b >> 8) & 255) / 255, bl = (a & 255) * (b & 255) / 255;
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private static int scale(int c, float k) {
        int r = Math.min(255, Math.round(((c >> 16) & 255) * k)), g = Math.min(255, Math.round(((c >> 8) & 255) * k)), b = Math.min(255, Math.round((c & 255) * k));
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    // ------------------------------------------------------------------ tiles

    /** A tile (from memory or disk; made empty if {@code create} and there's none). */
    static Tile tile(int tx, int tz, boolean create) {
        long k = key(tx, tz);
        Tile t = tiles.get(k);
        if (t == null) {
            if (!create && noFile.contains(k)) return null;   // looked before: nothing there
            Path f = file(tx, tz);
            if (Files.exists(f)) {
                t = new Tile(tx, tz);
                try {
                    BufferedImage img = ImageIO.read(f.toFile());
                    if (img != null && img.getWidth() == TILE && img.getHeight() == TILE) img.getRGB(0, 0, TILE, TILE, t.px, 0, TILE);
                } catch (Exception e) {
                    Phone.LOG.warn("Couldn't read map tile {}: {}", f, e.toString());
                }
            } else if (create) {
                t = new Tile(tx, tz);
                noFile.remove(k);   // it will be saved
            }
            else {
                noFile.add(k);
                return null;
            }
            t.usedAt = Util.getMillis();   // before trimming, so the newest tile is never the one dropped
            tiles.put(k, t);
            trim();
        }
        t.usedAt = Util.getMillis();
        return t;
    }

    private static Path file(int tx, int tz) {
        return ROOT.resolve(place).resolve(tx + "_" + tz + ".png");
    }

    /** Too many tiles in memory: save and drop the ones unused longest. */
    private static void trim() {
        if (tiles.size() <= MAX_TILES) return;
        List<Tile> list = new ArrayList<>(tiles.values());
        list.sort((a, b) -> Long.compare(a.usedAt, b.usedAt));
        for (int i = 0; i < list.size() - MAX_TILES; i++) {
            Tile t = list.get(i);
            if (t.dirtyDisk) save(t);
            release(t);
            tiles.remove(key(t.tx, t.tz));
        }
    }

    private static void release(Tile t) {
        if (t.tex != null) {
            Platform.P.release(t.id, t.tex);
            t.tex = null;
        }
    }

    /** The tile's picture for drawing (uploaded again if it changed; at most a few uploads a frame). */
    static Identifier texture(Tile t, int[] uploadsLeft) {
        if (t.tex == null) {
            if (uploadsLeft[0] <= 0) return null;
            t.id = Identifier.fromNamespaceAndPath(Phone.ID, "map/t" + (texCount++));
            t.tex = Platform.P.dynamic(t.id, "p01t3rphone map tile", new NativeImage(TILE, TILE, false), Platform.Filter.NEAREST);
            t.dirtyTex = true;
        }
        if (t.dirtyTex && uploadsLeft[0] > 0) {
            uploadsLeft[0]--;
            t.dirtyTex = false;
            NativeImage img = t.tex.getPixels();
            for (int i = 0; i < t.px.length; i++) img.setPixel(i % TILE, i / TILE, t.px[i]);
            t.tex.upload();
        }
        t.usedAt = Util.getMillis();
        return t.id;
    }

    private static void save(Tile t) {
        t.dirtyDisk = false;
        Path f = file(t.tx, t.tz);
        int[] copy = t.px.clone();
        Util.ioPool().execute(() -> {
            try {
                Files.createDirectories(f.getParent());
                BufferedImage img = new BufferedImage(TILE, TILE, BufferedImage.TYPE_INT_ARGB);
                img.setRGB(0, 0, TILE, TILE, copy, 0, TILE);
                ImageIO.write(img, "png", f.toFile());
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't save map tile {}: {}", f, e.toString());
            }
        });
    }

    static void saveAll(boolean all) {
        if (place.isEmpty()) return;
        for (Iterator<Tile> it = tiles.values().iterator(); it.hasNext(); ) {
            Tile t = it.next();
            if (t.dirtyDisk) save(t);
        }
    }

    /** The colour on the map at a block (0 if never seen), for the edge of the screen and the like. */
    static int at(int x, int z) {
        Tile t = tile(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE), false);
        return t == null ? 0 : t.px[Math.floorMod(z, TILE) * TILE + Math.floorMod(x, TILE)];
    }
}
