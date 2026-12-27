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
import net.minecraft.world.level.material.MapColor;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The world around you for the selfie camera: the blocks within 24 of you with their real textures (the game's
 * own block models, tinted like grass and leaves are), lit with the world's light. Water and lava are flat
 * coloured surfaces. Built a couple of times a second, drawn every frame. Chests, signs and other block
 * entities, mobs and other players aren't drawn.
 */
final class SelfieWorld {
    private static final int RADIUS = 24, BELOW = 12, ABOVE = 20;
    private static final long REBUILD_MS = 3000;
    private static final Direction[] DIRS = Direction.values();

    // textured quads: per quad 4 x (x, y, z, u, v), then colour, light and the normal
    private static float[] tex = new float[0];
    private static int[] texInfo = new int[0];
    private static float[] texNormal = new float[0];
    private static int texQuads;
    // coloured quads (water, lava): per quad 4 x (x, y, z), colour, light, normal
    private static float[] flat = new float[0];
    private static int[] flatInfo = new int[0];
    private static float[] flatNormal = new float[0];
    private static int flatQuads;

    private static BlockPos anchor;
    private static long builtAt;

    private SelfieWorld() {
    }

    private static int light(ClientLevel level, BlockPos p) {
        return level.getBrightness(LightLayer.SKY, p) << 20 | level.getBrightness(LightLayer.BLOCK, p) << 4;
    }

    private static void addTextured(float ox, float oy, float oz, BakedQuad q, int color, int light) {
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

    private static Vector3f normal(Vector3fc a, Vector3fc b, Vector3fc c) {
        Vector3f n = new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
        return n.lengthSquared() < 1e-12F ? new Vector3f(0, 1, 0) : n.normalize();
    }

    /** A flat top for water or lava, {@code top} blocks up from the block's bottom. */
    private static void addSurface(float x, float y, float z, float top, int color, int light) {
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
        flatNormal[flatQuads * 3 + 1] = 1;
        flatQuads++;
    }

    private static void build(ClientLevel level, BlockPos at) {
        texQuads = 0;
        flatQuads = 0;
        anchor = at;
        builtAt = Util.getMillis();
        Minecraft mc = Minecraft.getInstance();
        var models = mc.getModelManager().getBlockStateModelSet();
        var colors = mc.getBlockColors();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
        List<BlockStateModelPart> parts = new ArrayList<>();
        for (int dx = -RADIUS; dx <= RADIUS; dx++)
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (dx * dx + dz * dz > RADIUS * RADIUS) continue;
                if (!level.hasChunkAt(at.getX() + dx, at.getZ() + dz)) continue;
                for (int dy = -BELOW; dy <= ABOVE; dy++) {
                    p.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    BlockState s = level.getBlockState(p);
                    if (s.isAir()) continue;
                    if (s.liquid() || !s.getFluidState().isEmpty()) {   // a flat surface where there's air above
                        n.set(p.getX(), p.getY() + 1, p.getZ());
                        BlockState above = level.getBlockState(n);
                        if (above.getFluidState().isEmpty() && !above.isSolidRender()) {
                            MapColor mapColor = s.getMapColor(level, p);
                            int col = mapColor == MapColor.NONE ? 0xFF3F76E4 : 0xFF000000 | mapColor.col;
                            addSurface(dx, dy, dz, 0.875F, col, light(level, n));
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
                            n.set(p.getX() + d.getStepX(), p.getY() + d.getStepY(), p.getZ() + d.getStepZ());
                            if (level.getBlockState(n).isSolidRender()) continue;   // hidden behind a full block
                            int lt = light(level, n);
                            for (BakedQuad q : part.getQuads(d)) addTextured(dx, dy, dz, q, tint(colors, s, level, p, q), lt);
                        }
                        for (BakedQuad q : part.getQuads(null)) addTextured(dx, dy, dz, q, tint(colors, s, level, p, q), own);
                    }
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

    /** Builds the mesh if it's missing, old or you've moved away from it. */
    static void update(ClientLevel level, BlockPos feet) {
        if (anchor == null || anchor.distManhattan(feet) > 4 || Util.getMillis() - builtAt > REBUILD_MS) build(level, feet);
    }

    static BlockPos anchor() {
        return anchor;
    }

    static void forget() {
        anchor = null;
        texQuads = flatQuads = 0;
    }

    /**
     * Adds the mesh to {@code out}. The pose is in the player's frame, already turned so the world lines up;
     * {@code ox, oy, oz} is the anchor's offset from the player's feet.
     */
    static void submit(PoseStack ps, SubmitNodeCollector out, float ox, float oy, float oz) {
        if (anchor == null) return;
        ps.pushPose();
        ps.translate(ox, oy, oz);
        if (texQuads > 0) {
            final int count = texQuads;
            final float[] T = tex, N = texNormal;
            final int[] I = texInfo;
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
        if (flatQuads > 0) {
            final int count = flatQuads;
            final float[] F = flat, N = flatNormal;
            final int[] I = flatInfo;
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
}
