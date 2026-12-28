package dev.p01t3rphone;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

/**
 * CraftMine's 3D view: the mini world seen from your eyes, drawn into its own texture each frame (where the game
 * draws its inventory player picture, like the selfie camera) and shown on the phone.
 */
public final class MiniView {
    static final Identifier ID = Identifier.fromNamespaceAndPath("p01t3rphone", "minicraft_view");
    private static final int FULL_BRIGHT = 0xF000F0;
    static final int SKY = 0xFF8EB9F2;

    static boolean ready;
    /** Last time the phone showed the view; it's only drawn while someone's looking. */
    static long shownAt;
    /** The shape of the view on the phone (width / height). */
    static float aspect = 0.75F;

    private static GpuTexture color, depth;
    private static GpuTextureView colorView, depthView;
    static int texW, texH;
    private static final Projection projection = new Projection();
    private static ProjectionMatrixBuffer projectionBuffer, hudBuffer;
    private static final Projection hudProjection = new Projection();
    private static final SubmitNodeStorage storage = new SubmitNodeStorage();
    private static boolean warned;

    private MiniView() {
    }

    /** From the GUI renderer, next to the selfie preview. */
    public static void render(FeatureRenderDispatcher features) {
        if (Util.getMillis() - shownAt > 250 || !HeldRender.visible()) return;
        Minecraft mc = Minecraft.getInstance();
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        boolean pushed = false;
        try {
            MiniWorld w = MiniWorld.WORLD;
            w.mesh();
            GpuDevice device = RenderSystem.getDevice();
            int want = 384, wh = Math.max(64, Math.min(1024, Math.round(want / Math.max(0.2F, aspect))));
            if (color == null || texW != want || texH != wh) {
                if (color != null) {
                    colorView.close();
                    color.close();
                    depthView.close();
                    depth.close();
                }
                texW = want;
                texH = wh;
                color = device.createTexture(() -> "p01t3rphone minicraft", 13, GpuFormat.RGBA8_UNORM, texW, texH, 1, 1);
                colorView = device.createTextureView(color);
                depth = device.createTexture(() -> "p01t3rphone minicraft depth", 9, GpuFormat.D32_FLOAT, texW, texH, 1, 1);
                depthView = device.createTextureView(depth);
                if (projectionBuffer == null) projectionBuffer = new ProjectionMatrixBuffer("p01t3rphone minicraft");
            }
            device.createCommandEncoder().clearColorAndDepthTextures(color,
                    new org.joml.Vector4f(((SKY >> 16) & 255) / 255F, ((SKY >> 8) & 255) / 255F, (SKY & 255) / 255F, 1), depth, 0.0);

            float yaw = CraftMineApp.yaw(), pitch = CraftMineApp.pitch();
            var eye = CraftMineApp.eye();
            projection.setupPerspective(0.05F, 96F, 75F, texW, texH);
            RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.PERSPECTIVE);
            modelView.pushMatrix();
            pushed = true;
            modelView.identity();
            var f = CraftMineApp.forward();
            modelView.mul(new Matrix4f().lookAt(0, 0, 0, (float) f.x, (float) f.y, (float) f.z, 0, 1, 0));
            mc.gameRenderer.lighting().setupFor(Lighting.Entry.LEVEL);
            PoseStack ps = new PoseStack();
            ps.translate((float) -eye.x, (float) -eye.y, (float) -eye.z);
            if (w.quads > 0) {
                final int count = w.quads;
                final float[] T = w.tex, N = w.texNormal;
                final int[] C = w.texColor;
                storage.submitCustomGeometry(ps, RenderTypes.entityCutout(TextureAtlas.LOCATION_BLOCKS), (pose, buf) -> {
                    for (int q = 0; q < count; q++) {
                        int col = C[q], o = q * 20;
                        float nx = N[q * 3], ny = N[q * 3 + 1], nz = N[q * 3 + 2];
                        for (int v = 0; v < 4; v++, o += 5)
                            buf.addVertex(pose, T[o], T[o + 1], T[o + 2]).setColor(col).setUv(T[o + 3], T[o + 4])
                                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, nx, ny, nz);
                    }
                });
            }
            float[] outline = CraftMineApp.outline();   // the edges of the face you're looking at
            if (outline != null) {
                final float[] O = outline;
                storage.submitCustomGeometry(ps, RenderTypes.entitySolid(Canvas.WHITE), (pose, buf) -> {
                    for (int q = 0; q < O.length / 12; q++)
                        for (int v = 0; v < 4; v++) {
                            int o = q * 12 + v * 3;
                            buf.addVertex(pose, O[o], O[o + 1], O[o + 2]).setColor(0xFF101010).setUv(0.5F, 0.5F)
                                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
                        }
                });
            }
            try (FeatureRenderDispatcher.PreparedFrame frame = features.prepareFrame(storage)) {
                try (RenderPass pass = Platform.P.pass(() -> "p01t3rphone minicraft", colorView, depthView)) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                }
            }
            hud(device, features);
            Platform.P.external(ID, colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            ready = true;
        } catch (Throwable t) {
            ready = false;
            if (!warned) {
                warned = true;
                Phone.LOG.warn("CraftMine view failed: {}", t.toString());
            }
        } finally {
            if (pushed) modelView.popMatrix();
        }
    }

    /**
     * The hotbar, its blocks and the selection frame, drawn into the picture itself (flat, in its pixels), so the
     * see-through hotbar blends with the world behind it like in the game. One layer at a time.
     */
    private static void hud(GpuDevice device, FeatureRenderDispatcher features) {
        float[][] parts = CraftMineApp.hudParts(texW, texH);   // per sprite: texture index, x0, y0, x1, y1, u0, v0, u1, v1
        if (parts == null) return;
        if (hudBuffer == null) hudBuffer = new ProjectionMatrixBuffer("p01t3rphone minicraft hud");
        hudProjection.setupOrtho(-1000F, 1000F, texW, texH, true);
        RenderSystem.setProjectionMatrix(hudBuffer.getBuffer(hudProjection), ProjectionType.ORTHOGRAPHIC);
        RenderSystem.getModelViewStack().identity();
        Identifier[] textures = CraftMineApp.hudTextures();
        for (int layer = 0; layer < 3; layer++) {
            device.createCommandEncoder().clearDepthTexture(depth, 0.0);
            PoseStack ps = new PoseStack();
            boolean any = false;
            for (float[] q : parts) {
                if ((int) q[9] != layer) continue;
                any = true;
                final float[] Q = q;
                storage.submitCustomGeometry(ps, RenderTypes.text(textures[(int) q[0]]), (pose, buf) -> {
                    for (int side = 0; side < 2; side++) {   // both windings: whichever way the flip leaves it, it shows
                        float[][] v = {{Q[1], Q[4], Q[5], Q[8]}, {Q[3], Q[4], Q[7], Q[8]}, {Q[3], Q[2], Q[7], Q[6]}, {Q[1], Q[2], Q[5], Q[6]}};
                        for (int k = 0; k < 4; k++) {
                            float[] c = v[side == 0 ? k : 3 - k];
                            buf.addVertex(pose, c[0], c[1], 0).setColor(0xFFFFFFFF).setUv(c[2], c[3]).setLight(FULL_BRIGHT);
                        }
                    }
                });
            }
            if (!any) continue;
            try (FeatureRenderDispatcher.PreparedFrame frame = features.prepareFrame(storage)) {
                try (RenderPass pass = Platform.P.pass(() -> "p01t3rphone minicraft hud", colorView, depthView)) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                }
            }
        }
    }

}
