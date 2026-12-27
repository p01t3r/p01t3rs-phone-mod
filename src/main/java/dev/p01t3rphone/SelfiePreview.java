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
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;

/**
 * The selfie camera's live view: your player seen from the phone in your outstretched right hand, through a wide
 * lens, so your arm comes in from the bottom corner like a real selfie. Drawn each frame into its own texture
 * (where the game draws the inventory's player) and shown on the phone flipped like a mirror.
 */
public final class SelfiePreview extends AbstractTexture {
    static final Identifier ID = Identifier.fromNamespaceAndPath("p01t3rphone", "selfie_preview");
    static final int SIZE = 512;
    private static final float FOV = 90F;
    /** Model pixels to blocks (players are drawn at 15/16 size). */
    private static final float PX = 0.9375F / 16F;

    static boolean ready;
    /** While true the right arm takes the preview's pose (see PlayerModelMixin). */
    public static boolean posing;
    public static float armX, armZ, armLength = 1F;
    /** The phone is in the left hand (the preview's arm is the left one). */
    public static boolean leftArm;

    private static SelfiePreview instance;
    private static GpuTexture color, depth;
    private static GpuTextureView colorView, depthView;
    private static final Projection projection = new Projection();
    private static ProjectionMatrixBuffer projectionBuffer;
    private static final SubmitNodeStorage storage = new SubmitNodeStorage();
    private static boolean warned;
    private static float camYaw = Float.NaN;
    private static long lastAt;

    private SelfiePreview() {
    }

    /** From the GUI renderer, at the point where the game draws its own entity pictures. */
    public static void render(FeatureRenderDispatcher features) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !HeldRender.selfie() || CameraApp.capturing()) return;
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        boolean pushed = false;
        try {
            GpuDevice device = RenderSystem.getDevice();
            if (color == null) {
                color = device.createTexture(() -> "p01t3rphone selfie", 13, GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
                colorView = device.createTextureView(color);
                depth = device.createTexture(() -> "p01t3rphone selfie depth", 9, GpuFormat.D32_FLOAT, SIZE, SIZE, 1, 1);
                depthView = device.createTextureView(depth);
                projectionBuffer = new ProjectionMatrixBuffer("p01t3rphone selfie");
            }
            // the sky: the game's own fog colour, which is what the horizon fades to
            int fog = 0xFF8AB4E8;
            try {
                var fd = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.fogData;
                if (fd != null && fd.color != null)
                    fog = 0xFF000000 | Math.round(fd.color.x * 255) << 16 | Math.round(fd.color.y * 255) << 8 | Math.round(fd.color.z * 255);
            } catch (Throwable ignored) {
            }
            device.createCommandEncoder().clearColorAndDepthTextures(color,
                    new org.joml.Vector4f(((fog >> 16) & 255) / 255F, ((fog >> 8) & 255) / 255F, (fog & 255) / 255F, 1), depth, 0.0);

            // The phone is held steady: it turns after you, slowly, so your head turns when you look around.
            float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
            float yaw = player.getViewYRot(pt), pitch = player.getXRot(pt);
            if (Float.isNaN(camYaw) || Util.getMillis() - lastAt > 500) camYaw = yaw;
            float behind = Mth.wrapDegrees(yaw - camYaw);
            camYaw += behind * 0.06F;
            behind = Mth.wrapDegrees(yaw - camYaw);
            if (Math.abs(behind) > 60) camYaw = yaw - Math.signum(behind) * 60;
            lastAt = Util.getMillis();

            // In the phone's frame: your feet at the origin, facing +z, your right side towards -x, y up.
            EntityRenderState state = mc.getEntityRenderDispatcher().getRenderer(player).createRenderState(player, pt);
            state.shadowPieces.clear();
            state.outlineColor = 0;
            float eyeY = player.getEyeHeight();
            // the phone: an arm's length in front, up a little and out to the side of the hand holding it;
            // you sit a little to that side of the middle, so the arm reaches the corner at its own length
            leftArm = HeldRender.oneHand() == net.minecraft.world.entity.HumanoidArm.LEFT;
            float sd = leftArm ? -1 : 1;   // your right side is towards -x
            Vector3f cam = new Vector3f(-0.30F * sd, eyeY + 0.10F, 1.0F);
            Vector3f aim = new Vector3f(0.12F * sd, eyeY - 0.15F, 0);
            if (state instanceof LivingEntityRenderState l) {
                l.bodyRot = 0F;
                l.yRot = Math.max(-70F, Math.min(70F, Mth.wrapDegrees(yaw - camYaw)));   // where you're really looking
                l.xRot = Math.max(-50F, Math.min(50F, pitch));
                l.boundingBoxWidth /= l.scale;
                l.boundingBoxHeight /= l.scale;
                l.scale = 1F;
            }
            // the right arm reaches to the lens's bottom corner (the picture's bottom right, once mirrored)
            Vector3f f = new Vector3f(aim).sub(cam).normalize();
            Vector3f r = new Vector3f(f).cross(0, 1, 0).normalize();
            Vector3f u = new Vector3f(r).cross(f);
            float near = 0.5F, edge = 0.85F * near * (float) Math.tan(Math.toRadians(FOV / 2));
            Vector3f hand = new Vector3f(cam).fma(near, f).fma(-edge * sd, r).fma(-edge, u);
            Vector3f shoulder = new Vector3f(-5 * PX * sd, 22 * PX, 0);
            Vector3f d = new Vector3f(hand).sub(shoulder);
            armLength = Math.max(0.9F, Math.min(1.6F, d.length() / (10 * PX)));
            d.normalize();
            // model space has x the same, y and z flipped; the arm hangs along +y at rest
            armX = (float) Math.asin(Math.max(-1, Math.min(1, -d.z)));
            armZ = (float) Math.atan2(-d.x, -d.y);

            // the world behind you, in low detail
            net.minecraft.world.phys.Vec3 feet = player.getPosition(pt);
            SelfieWorld.update(mc.level, player.blockPosition());

            projection.setupPerspective(0.05F, 64F, FOV, SIZE, SIZE);
            RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.PERSPECTIVE);
            modelView.pushMatrix();
            pushed = true;
            modelView.identity();
            modelView.mul(new Matrix4f().lookAt(0, 0, 0, f.x, f.y, f.z, 0, 1, 0));   // the camera's turn (world-aligned lights)
            mc.gameRenderer.lighting().setupFor(Lighting.Entry.LEVEL);
            PoseStack ps = new PoseStack();
            ps.pushPose();
            ps.translate(-cam.x, -cam.y, -cam.z);
            ps.rotate(new org.joml.Quaternionf().rotationY((float) Math.toRadians(camYaw)));   // the world, turned to the phone's frame
            BlockPos a = SelfieWorld.anchor();
            if (a != null) SelfieWorld.submit(ps, storage, (float) (a.getX() - feet.x), (float) (a.getY() - feet.y), (float) (a.getZ() - feet.z));
            ps.popPose();
            posing = true;
            try {
                mc.getEntityRenderDispatcher().submit(state, new CameraRenderState(), -cam.x, -cam.y, -cam.z, ps, storage);
                try (FeatureRenderDispatcher.PreparedFrame frame = features.prepareFrame(storage)) {
                    try (RenderPass pass = device.createCommandEncoder().createRenderPass(() -> "p01t3rphone selfie", colorView, Optional.empty(), depthView, OptionalDouble.empty())) {
                        RenderSystem.bindDefaultUniforms(pass);
                        FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                    }
                }
            } finally {
                posing = false;
            }
            if (instance == null) {
                instance = new SelfiePreview();
                mc.getTextureManager().register(ID, instance);
            }
            instance.texture = color;
            instance.textureView = colorView;
            instance.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            ready = true;
        } catch (Throwable t) {
            ready = false;
            if (!warned) {
                warned = true;
                Phone.LOG.warn("Selfie preview failed: {}", t.toString());
            }
        } finally {
            if (pushed) modelView.popMatrix();
        }
    }

    /**
     * Copies the picture as the phone shows it (flipped like a mirror) into an image for {@code done}, once the
     * graphics card has it. False if there's no picture yet.
     */
    static boolean capture(java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> done) {
        if (!ready || color == null) return false;
        try {
            GpuDevice device = RenderSystem.getDevice();
            int bs = color.getFormat().blockSize();
            var buffer = device.createBuffer(() -> "p01t3rphone selfie photo", 9, (long) SIZE * SIZE * bs);
            device.createCommandEncoder().copyTextureToBuffer(color, buffer, 0L, () -> {
                com.mojang.blaze3d.platform.NativeImage img = new com.mojang.blaze3d.platform.NativeImage(SIZE, SIZE, false);
                try (var read = buffer.map(true, false)) {
                    for (int y = 0; y < SIZE; y++)
                        for (int x = 0; x < SIZE; x++) {
                            int abgr = read.data().getInt((x + y * SIZE) * bs);
                            img.setPixelABGR(SIZE - 1 - x, SIZE - 1 - y, abgr | 0xFF000000);   // stored upside down; mirrored
                        }
                } finally {
                    buffer.close();
                }
                done.accept(img);
            }, 0);
            return true;
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't take the selfie: {}", t.toString());
            return false;
        }
    }

    @Override
    public void close() {
        // the textures are kept for the next selfie; nothing here owns them
        texture = null;
        textureView = null;
        ready = false;
    }
}
