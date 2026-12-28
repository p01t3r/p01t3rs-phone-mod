package dev.p01t3rphone;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * CraftMine's world: 32 x 32 x 32 blocks of real Minecraft block states, generated as grassy hills with oak trees,
 * saved to config/p01t3rphone_craftmine.dat. Also builds the mesh the phone draws (the game's own block models,
 * hidden faces left out), and answers collision and "what am I looking at" questions.
 */
final class MiniWorld implements BlockGetter {
    static final int SX = 32, SY = 32, SZ = 32;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_craftmine.dat");
    private static final int GRASS_TINT = 0xFF91BD59, LEAF_TINT = 0xFF77AB2F;
    private static final Direction[] DIRS = Direction.values();

    static final MiniWorld WORLD = new MiniWorld();

    private final BlockState[] blocks = new BlockState[SX * SY * SZ];
    private boolean loaded, dirty, meshDirty = true;

    // the mesh: per quad 4 x (x, y, z, u, v), and colour + normal
    float[] tex = new float[0];
    int[] texColor = new int[0];
    float[] texNormal = new float[0];
    int quads;

    private MiniWorld() {
    }

    // ------------------------------------------------------------------ blocks

    static boolean inside(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < SX && y < SY && z < SZ;
    }

    BlockState get(int x, int y, int z) {
        if (!inside(x, y, z)) return Blocks.AIR.defaultBlockState();
        BlockState s = blocks[(y * SZ + z) * SX + x];
        return s == null ? Blocks.AIR.defaultBlockState() : s;
    }

    void set(int x, int y, int z, BlockState s) {
        if (!inside(x, y, z)) return;
        blocks[(y * SZ + z) * SX + x] = s.isAir() ? null : s;
        dirty = true;
        meshDirty = true;
    }

    @Override
    public BlockState getBlockState(BlockPos p) {
        return get(p.getX(), p.getY(), p.getZ());
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos p) {
        return null;
    }

    @Override
    public FluidState getFluidState(BlockPos p) {
        return Fluids.EMPTY.defaultFluidState();
    }

    @Override
    public int getHeight() {
        return SY;
    }

    @Override
    public int getMinY() {
        return 0;
    }

    // ------------------------------------------------------------------ making and keeping the world

    void load() {
        if (loaded) return;
        loaded = true;
        if (Files.exists(FILE)) {
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(FILE)))) {
                if (in.readInt() == 0x4D43 && in.readInt() == SX && in.readInt() == SY && in.readInt() == SZ) {
                    for (int i = 0; i < blocks.length; i++) {
                        int id = in.readInt();
                        BlockState s = id <= 0 ? null : Block.stateById(id);
                        blocks[i] = s == null || s.isAir() ? null : s;
                    }
                    meshDirty = true;
                    return;
                }
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't read the CraftMine world, making a new one: {}", e.toString());
            }
        }
        generate(new Random().nextLong());
    }

    void save() {
        if (!dirty) return;
        dirty = false;
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(FILE)))) {
            out.writeInt(0x4D43);
            out.writeInt(SX);
            out.writeInt(SY);
            out.writeInt(SZ);
            for (BlockState s : blocks) out.writeInt(s == null ? 0 : Block.getId(s));
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save the CraftMine world: {}", e.toString());
        }
    }

    /** Grassy hills over dirt and stone, with a few oak trees. */
    void generate(long seed) {
        java.util.Arrays.fill(blocks, null);
        Random r = new Random(seed);
        double a = r.nextDouble() * 6.28, b = r.nextDouble() * 6.28, c = r.nextDouble() * 6.28;
        int[][] height = new int[SX][SZ];
        for (int x = 0; x < SX; x++)
            for (int z = 0; z < SZ; z++) {
                double h = 9 + 2.2 * Math.sin(x * 0.21 + a) + 1.8 * Math.cos(z * 0.18 + b) + 1.4 * Math.sin((x + z) * 0.13 + c);
                height[x][z] = (int) Math.round(h);
                for (int y = 0; y <= height[x][z]; y++) {
                    Block bl = y == height[x][z] ? Blocks.GRASS_BLOCK : y > height[x][z] - 3 ? Blocks.DIRT : Blocks.STONE;
                    set(x, y, z, bl.defaultBlockState());
                }
            }
        for (int t = 0, tries = 0; t < 6 && tries < 200; tries++) {   // trees, away from the edges and each other
            int x = 3 + r.nextInt(SX - 6), z = 3 + r.nextInt(SZ - 6), y = height[x][z] + 1;
            if (get(x, y, z).getBlock() != Blocks.AIR || get(x, y - 1, z).getBlock() != Blocks.GRASS_BLOCK) continue;
            boolean near = false;
            for (int dx = -3; dx <= 3 && !near; dx++) for (int dz = -3; dz <= 3; dz++) if (get(x + dx, y, z + dz).getBlock() == Blocks.OAK_LOG) near = true;
            if (near) continue;
            int trunk = 4 + r.nextInt(2);
            BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true);
            for (int dy = trunk - 2; dy <= trunk + 1; dy++) {
                int rad = dy >= trunk ? 1 : 2;
                for (int dx = -rad; dx <= rad; dx++)
                    for (int dz = -rad; dz <= rad; dz++) {
                        if (Math.abs(dx) == rad && Math.abs(dz) == rad && (dy == trunk + 1 || r.nextBoolean())) continue;   // rounded corners
                        if (get(x + dx, y + dy, z + dz).isAir()) set(x + dx, y + dy, z + dz, leaves);
                    }
            }
            for (int dy = 0; dy < trunk; dy++) set(x, y + dy, z, Blocks.OAK_LOG.defaultBlockState());
            set(x, y - 1, z, Blocks.DIRT.defaultBlockState());
            t++;
        }
        dirty = true;
        meshDirty = true;
    }

    /** Where to stand: the middle of the world, on top. */
    Vec3 spawn() {
        int x = SX / 2, z = SZ / 2;
        for (int y = SY - 1; y >= 0; y--) if (!get(x, y, z).isAir()) return new Vec3(x + 0.5, y + 1.01, z + 0.5);
        return new Vec3(x + 0.5, 1, z + 0.5);
    }

    // ------------------------------------------------------------------ collision and looking

    /** The solid boxes touching {@code box}, in world coordinates (the world's sides and floor count as walls). */
    List<AABB> boxes(AABB box) {
        List<AABB> out = new ArrayList<>();
        int x0 = (int) Math.floor(box.minX) - 1, x1 = (int) Math.floor(box.maxX) + 1;
        int y0 = (int) Math.floor(box.minY) - 1, y1 = (int) Math.floor(box.maxY) + 1;
        int z0 = (int) Math.floor(box.minZ) - 1, z1 = (int) Math.floor(box.maxZ) + 1;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) {
                    if (!inside(x, y, z)) {   // invisible walls round the sides
                        if (y >= 0 && y < SY + 8) out.add(new AABB(x, y, z, x + 1, y + 1, z + 1));
                        continue;
                    }
                    BlockState s = get(x, y, z);
                    if (s.isAir()) continue;
                    p.set(x, y, z);
                    for (AABB b : s.getCollisionShape(this, p).toAabbs()) {
                        AABB w = b.move(x, y, z);
                        if (w.intersects(box)) out.add(w);
                    }
                }
        return out;
    }

    /** The block you're looking at (within {@code reach}), or null. */
    BlockHitResult look(Vec3 from, Vec3 dir, double reach) {
        Vec3 to = from.add(dir.scale(reach));
        int x = (int) Math.floor(from.x), y = (int) Math.floor(from.y), z = (int) Math.floor(from.z);
        int sx = dir.x > 0 ? 1 : -1, sy = dir.y > 0 ? 1 : -1, sz = dir.z > 0 ? 1 : -1;
        double tdx = dir.x == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.x), tdy = dir.y == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.y),
                tdz = dir.z == 0 ? Double.MAX_VALUE : Math.abs(1 / dir.z);
        double tx = dir.x == 0 ? Double.MAX_VALUE : ((sx > 0 ? x + 1 - from.x : from.x - x) * tdx);
        double ty = dir.y == 0 ? Double.MAX_VALUE : ((sy > 0 ? y + 1 - from.y : from.y - y) * tdy);
        double tz = dir.z == 0 ? Double.MAX_VALUE : ((sz > 0 ? z + 1 - from.z : from.z - z) * tdz);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 64; i++) {   // through the grid cell by cell; the first shape the line really hits wins
            if (inside(x, y, z)) {
                BlockState s = get(x, y, z);
                if (!s.isAir()) {
                    p.set(x, y, z);
                    BlockHitResult hit = s.getShape(this, p).clip(from, to, p.immutable());
                    if (hit != null) return hit;
                }
            }
            double t = Math.min(tx, Math.min(ty, tz));
            if (t > reach) return null;
            if (t == tx) {
                x += sx;
                tx += tdx;
            } else if (t == ty) {
                y += sy;
                ty += tdy;
            } else {
                z += sz;
                tz += tdz;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the mesh

    /** Rebuilds the mesh if a block has changed since. */
    void mesh() {
        if (!meshDirty) return;
        meshDirty = false;
        quads = 0;
        Minecraft mc = Minecraft.getInstance();
        var models = mc.getModelManager().getBlockStateModelSet();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        List<BlockStateModelPart> parts = new ArrayList<>();
        for (int y = 0; y < SY; y++)
            for (int z = 0; z < SZ; z++)
                for (int x = 0; x < SX; x++) {
                    BlockState s = get(x, y, z);
                    if (s.isAir() || s.getRenderShape() != RenderShape.MODEL) continue;
                    p.set(x, y, z);
                    BlockStateModel model = models.get(s);
                    parts.clear();
                    model.collectParts(RandomSource.create(p.asLong()), parts);
                    for (BlockStateModelPart part : parts) {
                        for (Direction d : DIRS) {
                            if (get(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ()).isSolidRender()) continue;   // hidden
                            for (BakedQuad q : part.getQuads(d)) add(x, y, z, q, tint(s, q));
                        }
                        for (BakedQuad q : part.getQuads(null)) add(x, y, z, q, tint(s, q));
                    }
                }
    }

    void remesh() {
        meshDirty = true;
    }

    static int tint(BlockState s, BakedQuad q) {
        if (q.materialInfo().tintIndex() < 0) return 0xFFFFFFFF;
        return s.getBlock() == Blocks.GRASS_BLOCK ? GRASS_TINT : LEAF_TINT;
    }

    private void add(float ox, float oy, float oz, BakedQuad q, int color) {
        if ((quads + 1) * 20 > tex.length) {
            int cap = Math.max(8192, quads * 2);
            tex = java.util.Arrays.copyOf(tex, cap * 20);
            texColor = java.util.Arrays.copyOf(texColor, cap);
            texNormal = java.util.Arrays.copyOf(texNormal, cap * 3);
        }
        int o = quads * 20;
        for (int v = 0; v < 4; v++) {
            Vector3fc p = q.position(v);
            long uv = q.packedUV(v);
            tex[o++] = ox + p.x();
            tex[o++] = oy + p.y();
            tex[o++] = oz + p.z();
            tex[o++] = UVPair.unpackU(uv);
            tex[o++] = UVPair.unpackV(uv);
        }
        texColor[quads] = color;
        Vector3f n = new Vector3f(q.position(1)).sub(q.position(0)).cross(new Vector3f(q.position(2)).sub(q.position(0)));
        if (n.lengthSquared() < 1e-12F) n.set(0, 1, 0);
        else n.normalize();
        texNormal[quads * 3] = n.x;
        texNormal[quads * 3 + 1] = n.y;
        texNormal[quads * 3 + 2] = n.z;
        quads++;
    }

    /** An icon for a block: a face's place on the block atlas (u0, v0, u1, v1) and its tint. */
    static float[] icon(BlockState s) {
        try {
            var model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(s);
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(0), parts);
            Direction face = s.getBlock() == Blocks.GRASS_BLOCK ? Direction.UP : Direction.NORTH;
            for (BlockStateModelPart part : parts) {
                List<BakedQuad> qs = part.getQuads(face);
                if (qs.isEmpty()) qs = part.getQuads(null);
                if (qs.isEmpty()) continue;
                BakedQuad q = qs.get(0);
                float u0 = 1, v0 = 1, u1 = 0, v1 = 0;
                for (int v = 0; v < 4; v++) {
                    long uv = q.packedUV(v);
                    u0 = Math.min(u0, UVPair.unpackU(uv));
                    u1 = Math.max(u1, UVPair.unpackU(uv));
                    v0 = Math.min(v0, UVPair.unpackV(uv));
                    v1 = Math.max(v1, UVPair.unpackV(uv));
                }
                return new float[]{u0, v0, u1, v1, Float.intBitsToFloat(tint(s, q))};
            }
            var sprite = model.particleMaterial().sprite();
            return new float[]{sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1(), Float.intBitsToFloat(0xFFFFFFFF)};
        } catch (Throwable t) {
            return null;
        }
    }
}
