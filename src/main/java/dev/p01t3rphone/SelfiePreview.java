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
public final class SelfiePreview {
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

    private static GpuTexture color, depth;
    private static GpuTextureView colorView, depthView;
    private static final Projection projection = new Projection();
    private static ProjectionMatrixBuffer projectionBuffer;
    private static final SubmitNodeStorage storage = new SubmitNodeStorage();
    private static boolean warned;
    private static float camYaw = Float.NaN, camPitch;
    /** How far the phone has swung up (-) or down (+) with where you look, in radians (the arm follows it in F5). */
    public static float armTilt;
    private static long lastAt;

    private SelfiePreview() {
    }

    /** From the GUI renderer, at the point where the game draws its own entity pictures. */
    public static void render(FeatureRenderDispatcher features) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !HeldRender.selfie() || CameraApp.capturing()) return;
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        boolean pushed = false;
        try {
            GpuDevice device = RenderSystem.getDevice();
            if (color == null) {
                color = device.createTexture(() -> "p01t3rphone selfie", 15, GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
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
            if (Float.isNaN(camYaw) || Util.getMillis() - lastAt > 500) {
                camYaw = yaw;
                camPitch = pitch;
            }
            camPitch += (pitch - camPitch) * 0.15F;   // up and down follows too, smoothly
            float behind = Mth.wrapDegrees(yaw - camYaw);
            camYaw += behind * 0.06F;
            behind = Mth.wrapDegrees(yaw - camYaw);
            if (Math.abs(behind) > 60) camYaw = yaw - Math.signum(behind) * 60;
            lastAt = Util.getMillis();

            // In the phone's frame: your feet at the origin, facing +z, your right side towards -x, y up.
            EntityRenderState state = mc.getEntityRenderDispatcher().getRenderer(player).createRenderState(player, pt);
            state.shadowPieces.clear();
            state.outlineColor = 0;
            state.nameTag = null;   // Essential can give you one of your own
            float eyeY = player.getEyeHeight();
            // the phone: an arm's length in front, up a little and out to the side of the hand holding it;
            // you sit a little to that side of the middle, so the arm reaches the corner at its own length
            leftArm = HeldRender.oneHand() == net.minecraft.world.entity.HumanoidArm.LEFT;
            float sd = leftArm ? -1 : 1;   // your right side is towards -x
            // the selfie stick: 1 is the phone in your hand, up to 4 blocks out (and a little higher), but never
            // through a wall: it stops short of whatever's in the way
            float stick = CameraApp.stick();
            if (stick > 1.01F) stick = clear(mc, player, pt, stick, sd, eyeY);
            float ext = (stick - 1) / 3F;   // 0 in hand .. 1 all the way out
            Vector3f cam = new Vector3f(-(0.30F + 0.12F * (stick - 1)) * sd, eyeY + 0.10F + 0.30F * (stick - 1), stick);
            Vector3f aim = new Vector3f(0.20F * sd * (1 - ext), eyeY - 0.15F - 0.35F * ext, 0);   // aimed past you, so you sit to the side
            // dragged on the phone: the phone slid sideways or up and down, still facing the same way (you off to
            // one side for a group selfie); further on a longer stick
            if (CameraApp.selfiePanX != 0 || CameraApp.selfiePanY != 0) {
                Vector3f side = new Vector3f(aim).sub(cam).cross(0, 1, 0).normalize();
                float ox = CameraApp.selfiePanX * (0.35F + 0.55F * (stick - 1)), oy = CameraApp.selfiePanY * (0.25F + 0.25F * (stick - 1));
                cam.fma(ox, side).add(0, oy, 0);
                aim.fma(ox, side).add(0, oy, 0);
            }
            // looking up or down swings the phone up or down round your head (look down: it's lower, looking up at you)
            float tilt = (float) Math.toRadians(Math.max(-55F, Math.min(55F, camPitch * 0.8F)));
            armTilt = tilt;
            if (Math.abs(tilt) > 1e-4F) {
                float cs = Mth.cos(tilt), sn = Mth.sin(tilt);
                for (Vector3f v : new Vector3f[]{cam, aim}) {
                    float dy = v.y - eyeY, dz = v.z;
                    v.y = eyeY + dy * cs - dz * sn;
                    v.z = dy * sn + dz * cs;
                }
            }
            if (state instanceof LivingEntityRenderState l) {
                l.bodyRot = 0F;
                // looking into the lens, turning a little with where you really look
                float toCamYaw = (float) Math.toDegrees(Math.atan2(-cam.x, cam.z));
                float toCamPitch = (float) -Math.toDegrees(Math.atan2(cam.y - eyeY, Math.hypot(cam.x, cam.z)));
                l.yRot = Math.max(-70F, Math.min(70F, toCamYaw + 0.2F * Mth.wrapDegrees(yaw - camYaw)));
                l.xRot = Math.max(-50F, Math.min(50F, toCamPitch + 0.2F * pitch));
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
            // on the stick, the hand holds its end, an arm's length out towards the phone
            float onStick = Math.max(0, Math.min(1, (stick - 1) / 0.35F));
            Vector3f toCam = new Vector3f(cam).sub(shoulder).normalize();
            Vector3f stickHand = new Vector3f(shoulder).fma(0.62F, toCam);
            if (onStick > 0) hand.lerp(stickHand, onStick);
            Vector3f d = new Vector3f(hand).sub(shoulder);
            armLength = Math.max(0.9F, Math.min(1.6F, d.length() / (10 * PX)));
            d.normalize();
            // model space has x the same, y and z flipped; the arm hangs along +y at rest
            armX = (float) Math.asin(Math.max(-1, Math.min(1, -d.z)));
            armZ = (float) Math.atan2(-d.x, -d.y);

            // the world behind you, in low detail
            net.minecraft.world.phys.Vec3 feet = player.getPosition(pt);
            SelfieWorld.update(mc.level, player.blockPosition());

            projection.setupPerspective(0.05F, 192F, FOV, SIZE, SIZE);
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
            // other players, mobs, items and the rest nearby, where they really are
            int drawn = 0;
            java.util.List<net.minecraft.world.entity.Entity> all = new java.util.ArrayList<>(mc.level.players());   // players first: always in, however much else is about
            for (net.minecraft.world.entity.Entity o : mc.level.entitiesForRendering()) if (!(o instanceof net.minecraft.world.entity.player.Player)) all.add(o);
            for (net.minecraft.world.entity.Entity o : all) {
                if (o == player || o.isSpectator() || o.isInvisible() || drawn >= 200) continue;
                net.minecraft.world.phys.Vec3 at = o.getPosition(pt).subtract(feet);
                if (at.lengthSqr() > 64 * 64) continue;
                drawn++;
                try {
                    EntityRenderState os = mc.getEntityRenderDispatcher().getRenderer(o).createRenderState(o, pt);
                    os.shadowPieces.clear();
                    os.outlineColor = 0;
                    os.nameTag = null;   // no floating names in the photo
                    mc.getEntityRenderDispatcher().submit(os, new CameraRenderState(), at.x, at.y, at.z, ps, storage);
                } catch (Throwable t) {   // one odd modded entity shouldn't break the picture
                    Phone.LOG.debug("Selfie couldn't draw {}: {}", o, t.toString());
                }
            }
            ps.popPose();
            if (onStick > 0.05F) {   // the stick, from your hand to just behind the lens
                BlockPos bp = player.blockPosition();
                int light = mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, bp) << 20 | mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, bp) << 4;
                Vector3f from = new Vector3f(stickHand).sub(cam), to = new Vector3f(toCam).mul(-0.15F);
                SelfieWorld.stick(ps, storage, from, to, 0.022F, light);
            }
            posing = true;
            try {
                mc.getEntityRenderDispatcher().submit(state, new CameraRenderState(), -cam.x, -cam.y, -cam.z, ps, storage);
                try (FeatureRenderDispatcher.PreparedFrame frame = features.prepareFrame(storage)) {
                    try (RenderPass pass = Platform.P.pass(() -> "p01t3rphone selfie", colorView, depthView)) {
                        RenderSystem.bindDefaultUniforms(pass);
                        FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                    }
                }
            } finally {
                posing = false;
            }
            Platform.P.external(ID, colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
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
     * How far the stick can reach before hitting a block, from your eyes towards where the phone would be (the
     * phone's frame turned into the world's, the way the world is turned the other way when drawn).
     */
    private static float clear(Minecraft mc, LocalPlayer player, float pt, float stick, float sd, float eyeY) {
        try {
            double yaw = Math.toRadians(Float.isNaN(camYaw) ? player.getViewYRot(pt) : camYaw);
            float lx = -(0.30F + 0.12F * (stick - 1)) * sd, ly = eyeY + 0.10F + 0.30F * (stick - 1), lz = stick;
            double wx = lx * Math.cos(yaw) - lz * Math.sin(yaw), wz = lx * Math.sin(yaw) + lz * Math.cos(yaw);
            net.minecraft.world.phys.Vec3 feet = player.getPosition(pt), eye = feet.add(0, eyeY, 0), to = feet.add(wx, ly, wz);
            var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.VISUAL,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, player));
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) return stick;
            double len = eye.distanceTo(to), free = eye.distanceTo(hit.getLocation()) - 0.3;
            return (float) Math.max(1, Math.min(stick, stick * free / len));
        } catch (Throwable t) {
            return stick;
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
            Platform.P.readBack(color, buffer, () -> {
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
            });
            return true;
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't take the selfie: {}", t.toString());
            return false;
        }
    }

}
