package dev.p01t3rphone;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix4f;

/**
 * Third person: the phone held in front of the chest with both hands, screen tilted up toward the face.
 * Works in the player model's own space (y points down, the face looks toward -z, units are blocks).
 */
public final class PhoneLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    /** Phone centre, between the two hands (see the arm angles in PlayerModelMixin). */
    static final float SCALE = 0.70F;   // twice the old size
    // The hands end about (0, 8.9, -6.4) model pixels from the neck (arm angles in PlayerModelMixin). The phone's
    // bottom edge rests on top of them, (0, 0.43, -0.40), and it reaches up and away from there along its top-edge
    // direction (0, -0.305, -0.952) by half its height (0.35): so the hands hold the bottom of the phone.
    static final float X = 0, Y = 0.43F - 0.305F * SCALE / 2, Z = -0.40F - 0.952F * SCALE / 2;

    public PhoneLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack ps, SubmitNodeCollector out, int light, AvatarRenderState state, float yRot, float xRot) {
        if (!(state instanceof PhoneHolder h) || !h.p01t3rphone$holding()) return;
        if (h.p01t3rphone$selfie()) {
            if (dev.p01t3rphone.SelfiePreview.posing) return;   // in the selfie itself the phone is the camera, so it isn't in the picture
            // seen from outside (F5): out in that hand, on the selfie stick if it's out
            selfie(ps, out, light, HeldRender.oneHand() == net.minecraft.world.entity.HumanoidArm.LEFT, CameraApp.stick());
            return;
        }
        if (h.p01t3rphone$hand() != 1) {   // in one hand
            oneHand(ps, out, light, h.p01t3rphone$hand() == 0, h.p01t3rphone$landscape());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // screen faces up and a little back toward the eyes; the phone's top edge points away from the body
        float nx = 0, ny = -0.952F, nz = 0.305F;   // screen direction
        float ux = 0, uy = -0.305F, uz = -0.952F;  // top edge direction
        Matrix4f m = new Matrix4f(
                -1, 0, 0, 0,
                ux, uy, uz, 0,
                nx, ny, nz, 0,
                X, Y, Z, 1);
        ps.pushPose();
        // follow the arms when they move from their usual place (crouching lowers them 3.2 pixels)
        var arm = getParentModel().rightArm;
        var rest = arm.getInitialPose();
        ps.translate(0, (arm.y - rest.y()) / 16F, (arm.z - rest.z()) / 16F);
        ps.mulPose(m);
        ps.scale(SCALE, SCALE, SCALE);
        if (h.p01t3rphone$landscape()) ps.rotateDegrees(com.mojang.math.Axis.ZP, 90.0F);   // sideways
        PhoneItem.submit(ps, out, light);
        ps.popPose();
    }

    /** In one hand: across the end of the arm, screen turned back towards the face. */
    private void oneHand(PoseStack ps, SubmitNodeCollector out, int light, boolean left, boolean landscape) {
        float s = SELFIE_SCALE;
        ps.pushPose();
        (left ? getParentModel().leftArm : getParentModel().rightArm).translateAndRotate(ps);
        Matrix4f m = new Matrix4f(
                -1, 0, 0, 0,                                      // phone's x
                0, 0, -1, 0,                                      // phone's top edge: up when the arm points ahead
                0, -1, 0, 0,                                      // screen: back along the arm, toward the face
                (left ? 1 : -1) / 16F, 11 / 16F, -s * 0.3F, 1);   // the hand holds the lower part
        ps.mulPose(m);
        ps.scale(s, s, s);
        if (landscape) ps.rotateDegrees(com.mojang.math.Axis.ZP, 90.0F);
        PhoneItem.submit(ps, out, light);
        ps.popPose();
    }

    static final float SELFIE_SCALE = 0.5F;

    /**
     * Selfie: in the outstretched right hand, square across the end of the arm, screen turned back along the arm
     * toward the face and the top edge pointing up. In the arm's own space (y runs down the arm to the hand).
     */
    private void selfie(PoseStack ps, SubmitNodeCollector out, int light, boolean left, float stick) {
        ps.pushPose();
        (left ? getParentModel().leftArm : getParentModel().rightArm).translateAndRotate(ps);
        float ext = Math.max(0, stick - 1);   // the stick out past the hand, in blocks
        if (ext > 0.02F) {   // from the hand along the arm, the phone at its end
            SelfieWorld.stick(ps, out, new org.joml.Vector3f(0, 10 / 16F, 0), new org.joml.Vector3f(0, 10 / 16F + ext, 0), 0.03F, light);
            ps.translate(0, ext, 0);
        }
        Matrix4f m = new Matrix4f(
                -1, 0, 0, 0,                                     // phone's x
                0, 0, -1, 0,                                     // phone's top edge: up when the arm points ahead
                0, -1, 0, 0,                                     // screen: back along the arm, toward the face
                (left ? 1 : -1) / 16F, 11 / 16F, -SELFIE_SCALE * 0.3F, 1);    // the hand holds the lower part
        ps.mulPose(m);
        ps.scale(SELFIE_SCALE, SELFIE_SCALE, SELFIE_SCALE);
        PhoneItem.submit(ps, out, light);
        ps.popPose();
    }
}
