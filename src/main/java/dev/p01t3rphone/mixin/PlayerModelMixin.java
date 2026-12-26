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
        model.rightArm.xRot = -0.81F;
        model.rightArm.yRot = -0.49F;
        model.rightArm.zRot = 0F;
        model.leftArm.xRot = -0.81F;
        model.leftArm.yRot = 0.49F;
        model.leftArm.zRot = 0F;
    }
}
