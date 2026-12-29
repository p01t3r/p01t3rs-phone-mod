package dev.p01t3rphone;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The world around you for the selfie camera: the blocks within 64 of you with their real textures (the game's
 * own block models, tinted like grass and leaves are), lit with the world's light. Water and lava are flat
 * coloured surfaces. Within 24 blocks everything from 12 below you up is drawn; further out just the ground's
 * surface (or, underground, the same band as near you). Built a few milliseconds each frame, nearest first, into
 * a second copy that takes over once it's done, so there's no hitch. Chests, signs and other block entities and
 * mobs aren't drawn.
 */
final class SelfieWorld {
    private static final int NEAR = 24, RADIUS = 64, BELOW = 12, ABOVE = 20, FAR_UP = 48, FAR_DEPTH = 8;
    private static final long REBUILD_MS = 3000, BUDGET_NS = 3_000_000L;
    private static final Direction[] DIRS = Direction.values();

    /** One built copy of the world: textured quads, and flat coloured ones for water and lava. */
    private static final class Mesh {
        // textured quads: per quad 4 x (x, y, z, u, v), then colour, light and the normal
        float[] tex = new float[0];
        int[] texInfo = new int[0];
        float[] texNormal = new float[0];
        int texQuads;
        // coloured quads (water, lava): per quad 4 x (x, y, z), colour, light, normal
        float[] flat = new float[0];
        int[] flatInfo = new int[0];
        float[] flatNormal = new float[0];
        int flatQuads;

        void clear() {
            texQuads = flatQuads = 0;
        }

        void addTextured(float ox, float oy, float oz, BakedQuad q, int color, int light) {
            if ((texQuads + 1) * 20 > tex.length) {
                int cap = Math.max(4096, texQuads * 2);
                tex = java.util.Arrays.copyOf(tex, cap * 20);
                texInfo = java.util.Arrays.copyOf(texInfo, cap * 2);
                texNormal = java.util.Arrays.copyOf(texNormal, cap * 3);
            }
            int o = texQuads * 20;
            for (int v = 0; v < 4; v++) {
                Vector3fc p = q.position(v);
                long uv = q.packedUV(v);
                tex[o++] = ox + p.x();
                tex[o++] = oy + p.y();
                tex[o++] = oz + p.z();
                tex[o++] = UVPair.unpackU(uv);
                tex[o++] = UVPair.unpackV(uv);
            }
            texInfo[texQuads * 2] = color;
            texInfo[texQuads * 2 + 1] = light;
            Vector3f n = normal(q.position(0), q.position(1), q.position(2));
            texNormal[texQuads * 3] = n.x;
            texNormal[texQuads * 3 + 1] = n.y;
            texNormal[texQuads * 3 + 2] = n.z;
            texQuads++;
        }

        /** A flat top for water or lava, {@code top} blocks up from the block's bottom. */
        void addSurface(float x, float y, float z, float top, int color, int light) {
            if ((flatQuads + 1) * 12 > flat.length) {
                int cap = Math.max(1024, flatQuads * 2);
                flat = java.util.Arrays.copyOf(flat, cap * 12);
                flatInfo = java.util.Arrays.copyOf(flatInfo, cap * 2);
                flatNormal = java.util.Arrays.copyOf(flatNormal, cap * 3);
            }
            float[] c = {x, y + top, z, x, y + top, z + 1, x + 1, y + top, z + 1, x + 1, y + top, z};
            System.arraycopy(c, 0, flat, flatQuads * 12, 12);
            flatInfo[flatQuads * 2] = color;
            flatInfo[flatQuads * 2 + 1] = light;
            flatNormal[flatQuads * 3] = 0;
            flatNormal[flatQuads * 3 + 1] = 1;
            flatNormal[flatQuads * 3 + 2] = 0;
            flatQuads++;
        }
    }

    private static Mesh front = new Mesh(), back = new Mesh();
    private static BlockPos frontAnchor, buildAnchor;
    private static int next = -1;          // the next column of the build in progress, or -1
    private static boolean underground;    // the build in progress: no sky where you stand
    private static long builtAt;
    private static int[] order;            // columns within RADIUS, nearest first: dx, dz pairs

    private SelfieWorld() {
    }

    private static int light(ClientLevel level, BlockPos p) {
        return level.getBrightness(LightLayer.SKY, p) << 20 | level.getBrightness(LightLayer.BLOCK, p) << 4;
    }

    private static Vector3f normal(Vector3fc a, Vector3fc b, Vector3fc c) {
        Vector3f n = new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
        return n.lengthSquared() < 1e-12F ? new Vector3f(0, 1, 0) : n.normalize();
    }

    private static int[] order() {
        if (order == null) {
            List<int[]> cols = new ArrayList<>();
            for (int dx = -RADIUS; dx <= RADIUS; dx++)
                for (int dz = -RADIUS; dz <= RADIUS; dz++) if (dx * dx + dz * dz <= RADIUS * RADIUS) cols.add(new int[]{dx, dz});
            cols.sort(java.util.Comparator.comparingInt(c -> c[0] * c[0] + c[1] * c[1]));
            order = new int[cols.size() * 2];
            for (int i = 0; i < cols.size(); i++) {
                order[i * 2] = cols.get(i)[0];
                order[i * 2 + 1] = cols.get(i)[1];
            }
        }
        return order;
    }

    private static void start(ClientLevel level, BlockPos at) {
        back.clear();
        buildAnchor = at;
        next = 0;
        underground = level.getBrightness(LightLayer.SKY, at.above()) == 0;
        builtAt = Util.getMillis();
    }

    /** A few milliseconds more of the build; when it's done it becomes the one drawn. */
    private static void step(ClientLevel level) {
        int[] o = order();
        long until = System.nanoTime() + (PhoneConfig.lite ? BUDGET_NS / 3 : BUDGET_NS);   // Lite mode: builds slower, costs less a frame
        Minecraft mc = Minecraft.getInstance();
        var models = mc.getModelManager().getBlockStateModelSet();
        var colors = mc.getBlockColors();
        List<BlockStateModelPart> parts = new ArrayList<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
        int columns = o.length / 2;
        while (next < columns) {
            for (int k = 0; k < 32 && next < columns; k++, next++) column(level, models, colors, parts, p, n, o[next * 2], o[next * 2 + 1]);
            if (System.nanoTime() > until) break;
        }
        if (next >= columns) {   // done: it takes over
            Mesh t = front;
            front = back;
            back = t;
            frontAnchor = buildAnchor;
            next = -1;
        }
    }

    private static void column(ClientLevel level, net.minecraft.client.renderer.block.BlockStateModelSet models, net.minecraft.client.color.block.BlockColors colors,
                               List<BlockStateModelPart> parts, BlockPos.MutableBlockPos p, BlockPos.MutableBlockPos n, int dx, int dz) {
        BlockPos at = buildAnchor;
        int x = at.getX() + dx, z = at.getZ() + dz;
        if (!level.hasChunkAt(x, z)) return;
        boolean near = dx * dx + dz * dz <= NEAR * NEAR;
        int yMin = at.getY() - BELOW, yMax = at.getY() + ABOVE;
        if (!underground) {
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            yMax = Math.max(near ? yMax : Integer.MIN_VALUE, Math.min(top, at.getY() + FAR_UP));
            if (!near) yMin = Math.max(at.getY() - BELOW * 2, top - FAR_DEPTH);
            if (yMin > yMax) return;
        }
        Mesh m = back;
        for (int y = yMin; y <= yMax; y++) {
            int dy = y - at.getY();
            p.set(x, y, z);
            BlockState s = level.getBlockState(p);
            if (s.isAir()) continue;
            if (s.liquid() || !s.getFluidState().isEmpty()) {   // a flat surface where there's air above
                n.set(x, y + 1, z);
                BlockState above = level.getBlockState(n);
                if (above.getFluidState().isEmpty() && !above.isSolidRender()) {
                    MapColor mapColor = s.getMapColor(level, p);
                    int col = mapColor == MapColor.NONE ? 0xFF3F76E4 : 0xFF000000 | mapColor.col;
                    m.addSurface(dx, dy, dz, 0.875F, col, light(level, n));
                }
                if (s.liquid()) continue;
            }
            if (s.getRenderShape() != RenderShape.MODEL) continue;
            BlockStateModel model = models.get(s);
            parts.clear();
            model.collectParts(RandomSource.create(p.asLong()), parts);
            int own = light(level, p);
            for (BlockStateModelPart part : parts) {
                for (Direction d : DIRS) {
                    n.set(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ());
                    if (level.getBlockState(n).isSolidRender()) continue;   // hidden behind a full block
                    int lt = light(level, n);
                    for (BakedQuad q : part.getQuads(d)) m.addTextured(dx, dy, dz, q, tint(colors, s, level, p, q), lt);
                }
                for (BakedQuad q : part.getQuads(null)) m.addTextured(dx, dy, dz, q, tint(colors, s, level, p, q), own);
            }
        }
    }

    /** Grass, leaves, water and the like are tinted by biome; everything else is drawn as it is. */
    private static int tint(net.minecraft.client.color.block.BlockColors colors, BlockState s, ClientLevel level, BlockPos p, BakedQuad q) {
        int index = q.materialInfo().tintIndex();
        if (index < 0) return 0xFFFFFFFF;
        try {
            BlockTintSource src = colors.getTintSource(s, index);
            return src == null ? 0xFFFFFFFF : 0xFF000000 | src.colorInWorld(s, level, p);
        } catch (Throwable t) {
            return 0xFFFFFFFF;
        }
    }

    /** Keeps a build going, starting a new one when you've moved away or it's getting old. */
    static void update(ClientLevel level, BlockPos feet) {
        if (next < 0 && (frontAnchor == null || frontAnchor.distManhattan(feet) > 4 || Util.getMillis() - builtAt > REBUILD_MS)) start(level, feet);
        if (next >= 0) step(level);
    }

    /** The finished copy; before the first one's finished, the one being built (it fills in from the middle). */
    private static Mesh shown() {
        return frontAnchor != null ? front : next >= 0 ? back : null;
    }

    static BlockPos anchor() {
        return frontAnchor != null ? frontAnchor : next >= 0 ? buildAnchor : null;
    }

    static void forget() {
        frontAnchor = buildAnchor = null;
        next = -1;
        front.clear();
        back.clear();
    }

    /**
     * Adds the mesh to {@code out}. The pose is in the player's frame, already turned so the world lines up;
     * {@code ox, oy, oz} is the anchor's offset from the player's feet.
     */
    static void submit(PoseStack ps, SubmitNodeCollector out, float ox, float oy, float oz) {
        Mesh m = shown();
        if (m == null) return;
        ps.pushPose();
        ps.translate(ox, oy, oz);
        if (m.texQuads > 0) {
            final int count = m.texQuads;
            final float[] T = m.tex, N = m.texNormal;
            final int[] I = m.texInfo;
            out.submitCustomGeometry(ps, RenderTypes.entityCutout(TextureAtlas.LOCATION_BLOCKS), (pose, buf) -> {
                for (int q = 0; q < count; q++) {
                    int color = I[q * 2], light = I[q * 2 + 1], o = q * 20;
                    float nx = N[q * 3], ny = N[q * 3 + 1], nz = N[q * 3 + 2];
                    for (int v = 0; v < 4; v++, o += 5) {
                        buf.addVertex(pose, T[o], T[o + 1], T[o + 2]).setColor(color).setUv(T[o + 3], T[o + 4])
                                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
                    }
                }
            });
        }
        if (m.flatQuads > 0) {
            final int count = m.flatQuads;
            final float[] F = m.flat, N = m.flatNormal;
            final int[] I = m.flatInfo;
            out.submitCustomGeometry(ps, RenderTypes.entitySolid(Canvas.WHITE), (pose, buf) -> {
                for (int q = 0; q < count; q++) {
                    int color = I[q * 2], light = I[q * 2 + 1], o = q * 12;
                    for (int v = 0; v < 4; v++, o += 3) {
                        buf.addVertex(pose, F[o], F[o + 1], F[o + 2]).setColor(color).setUv(0.5F, 0.5F)
                                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, N[q * 3], N[q * 3 + 1], N[q * 3 + 2]);
                    }
                }
            });
        }
        ps.popPose();
    }

    /** A selfie stick: a thin dark rod from {@code a} to {@code b} (in the pose's frame), drawn with the world. */
    static void stick(PoseStack ps, SubmitNodeCollector out, Vector3f a, Vector3f b, float half, int light) {
        Vector3f axis = new Vector3f(b).sub(a);
        if (axis.lengthSquared() < 1e-6F) return;
        axis.normalize();
        Vector3f side = new Vector3f(axis).cross(Math.abs(axis.y) > 0.9F ? 1 : 0, Math.abs(axis.y) > 0.9F ? 0 : 1, 0).normalize().mul(half);
        Vector3f up = new Vector3f(axis).cross(side).normalize().mul(half);
        Vector3f[] ring = {new Vector3f(side).add(up), new Vector3f(side).sub(up), new Vector3f(side).negate().sub(up), new Vector3f(side).negate().add(up)};
        out.submitCustomGeometry(ps, RenderTypes.entitySolid(Canvas.WHITE), (pose, buf) -> {
            for (int i = 0; i < 4; i++) {
                Vector3f r0 = ring[i], r1 = ring[(i + 1) % 4];
                Vector3f nrm = new Vector3f(r0).add(r1).normalize();
                int col = i % 2 == 0 ? 0xFF2C2C30 : 0xFF3A3A40;
                Vector3f[] quad = {new Vector3f(a).add(r0), new Vector3f(b).add(r0), new Vector3f(b).add(r1), new Vector3f(a).add(r1)};
                for (Vector3f v : quad) buf.addVertex(pose, v.x, v.y, v.z).setColor(col).setUv(0.5F, 0.5F)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nrm.x, nrm.y, nrm.z);
            }
        });
    }
}
