package dev.p01t3rphone.mixin;

import dev.p01t3rphone.PhoneHolder;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both arms reach forward and in, hands meeting at the phone's sides in front of the chest. */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void p01t3rphone$arms(AvatarRenderState state, CallbackInfo ci) {
        if (!(state instanceof PhoneHolder h) || !h.p01t3rphone$holding()) return;
        PlayerModel model = (PlayerModel) (Object) this;
        if (h.p01t3rphone$selfie()) {
            boolean left = dev.p01t3rphone.SelfiePreview.posing ? dev.p01t3rphone.SelfiePreview.leftArm
                    : dev.p01t3rphone.HeldRender.oneHand() == net.minecraft.world.entity.HumanoidArm.LEFT;
            var arm = left ? model.leftArm : model.rightArm;
            if (dev.p01t3rphone.SelfiePreview.posing) {   // the selfie preview: the arm reaching to the lens
                arm.xRot = dev.p01t3rphone.SelfiePreview.armX;
                arm.yRot = 0F;
                arm.zRot = dev.p01t3rphone.SelfiePreview.armZ;
                arm.yScale = dev.p01t3rphone.SelfiePreview.armLength;
                arm.xScale = 0.85F;   // a little slimmer, so it doesn't fill the picture
                arm.zScale = 0.85F;
                return;
            }
            // selfie photo: the arm reaching out to the camera (the phone), a little up; the other as usual
            arm.xRot = -1.85F + dev.p01t3rphone.SelfiePreview.armTilt;   // up or down with where you look
            arm.yRot = left ? -0.1F : 0.1F;
            arm.zRot = 0F;
            return;
        }
        // a small typing bob: the hands take turns going up and down
        float tap = (float) Math.sin(state.ageInTicks * 0.9F) * 0.06F;
        if (h.p01t3rphone$hand() != 1) {   // one hand: that arm up in front, the phone in it; the other at rest
            boolean left = h.p01t3rphone$hand() == 0;
            var arm = left ? model.leftArm : model.rightArm;
            arm.xRot = -0.95F + tap;
            arm.yRot = left ? 0.35F : -0.35F;
            arm.zRot = 0F;
            return;
        }
        model.rightArm.xRot = -0.81F + tap;
        model.rightArm.yRot = -0.49F;
        model.rightArm.zRot = 0F;
        model.leftArm.xRot = -0.81F - tap;
        model.leftArm.yRot = 0.49F;
        model.leftArm.zRot = 0F;
    }
}
