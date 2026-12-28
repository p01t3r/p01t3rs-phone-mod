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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

/**
 * The back camera's live view when a shader pack is on. Shader packs draw the world somewhere the phone can't
 * copy from before the hands go on (that's why some people only saw black), so the phone draws the view itself:
 * the blocks and creatures around you from your eyes, the way you look, like the selfie camera does. The photo
 * itself is still the real (shaded) screen.
 */
public final class BackCameraView {
    static final Identifier ID = Identifier.fromNamespaceAndPath("p01t3rphone", "back_camera_view");
    static final int SIZE = 512;

    static boolean ready;
    private static GpuTexture color, depth;
    private static GpuTextureView colorView, depthView;
    private static final Projection projection = new Projection();
    private static ProjectionMatrixBuffer projectionBuffer;
    private static final SubmitNodeStorage storage = new SubmitNodeStorage();
    private static boolean warned;

    private BackCameraView() {
    }

    /** Only needed with a shader pack on, while the back camera is showing. */
    static boolean needed() {
        return (HeldRender.shaderHands() || CameraPreview.black) && HeldRender.wantsPreview() && !CameraApp.selfieActive();
    }

    /** From the GUI renderer, next to the selfie preview. */
    public static void render(FeatureRenderDispatcher features) {
        if (!needed()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        boolean pushed = false;
        try {
            GpuDevice device = RenderSystem.getDevice();
            if (color == null) {
                color = device.createTexture(() -> "p01t3rphone back camera", 13, GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
                colorView = device.createTextureView(color);
                depth = device.createTexture(() -> "p01t3rphone back camera depth", 9, GpuFormat.D32_FLOAT, SIZE, SIZE, 1, 1);
                depthView = device.createTextureView(depth);
                projectionBuffer = new ProjectionMatrixBuffer("p01t3rphone back camera");
            }
            int fog = 0xFF8AB4E8;   // the sky: the game's own fog colour
            try {
                var fd = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.fogData;
                if (fd != null && fd.color != null)
                    fog = 0xFF000000 | Math.round(fd.color.x * 255) << 16 | Math.round(fd.color.y * 255) << 8 | Math.round(fd.color.z * 255);
            } catch (Throwable ignored) {
            }
            device.createCommandEncoder().clearColorAndDepthTextures(color,
                    new org.joml.Vector4f(((fog >> 16) & 255) / 255F, ((fog >> 8) & 255) / 255F, (fog & 255) / 255F, 1), depth, 0.0);

            float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
            Vec3 eye = player.getEyePosition(pt);
            Vec3 look = player.getViewVector(pt);
            // the square in the middle of the screen: the screen's height, at the game's field of view (and the zoom)
            float fov = (float) mc.options.fov().get() / CameraApp.zoom();
            projection.setupPerspective(0.05F, 64F, fov, SIZE, SIZE);
            RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.PERSPECTIVE);
            modelView.pushMatrix();
            pushed = true;
            modelView.identity();
            modelView.mul(new Matrix4f().lookAt(0, 0, 0, (float) look.x, (float) look.y, (float) look.z, 0, 1, 0));
            mc.gameRenderer.lighting().setupFor(Lighting.Entry.LEVEL);
            PoseStack ps = new PoseStack();
            Vec3 feet = player.getPosition(pt);
            SelfieWorld.update(mc.level, player.blockPosition());
            BlockPos a = SelfieWorld.anchor();
            ps.pushPose();
            ps.translate((float) (feet.x - eye.x), (float) (feet.y - eye.y), (float) (feet.z - eye.z));
            if (a != null) SelfieWorld.submit(ps, storage, (float) (a.getX() - feet.x), (float) (a.getY() - feet.y), (float) (a.getZ() - feet.z));
            for (Entity e : mc.level.entitiesForRendering()) {   // creatures and players in view, not you
                if (e == player || e.isInvisible()) continue;
                Vec3 at = e.getPosition(pt).subtract(feet);
                if (at.lengthSqr() > 32 * 32) continue;
                EntityRenderState s = mc.getEntityRenderDispatcher().getRenderer(e).createRenderState(e, pt);
                s.shadowPieces.clear();
                s.outlineColor = 0;
                s.nameTag = null;
                mc.getEntityRenderDispatcher().submit(s, new CameraRenderState(), at.x, at.y, at.z, ps, storage);
            }
            ps.popPose();
            try (FeatureRenderDispatcher.PreparedFrame frame = features.prepareFrame(storage)) {
                try (RenderPass pass = Platform.P.pass(() -> "p01t3rphone back camera", colorView, depthView)) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                }
            }
            Platform.P.external(ID, colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            ready = true;
        } catch (Throwable t) {
            ready = false;
            if (!warned) {
                warned = true;
                Phone.LOG.warn("Back camera view failed: {}", t.toString());
            }
        } finally {
            if (pushed) modelView.popMatrix();
        }
    }

}
