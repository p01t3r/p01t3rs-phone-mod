package dev.p01t3rphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.p01t3rphone.HeldRender;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the phone is out, both hands hold it the way they'd hold a map, whatever is really in them. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class FirstPersonRendererMixin {
    @Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$holdPhone(float partialTicks, PoseStack poseStack, SubmitNodeCollector out, PlayerRenderState playerState,
                                       FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        if (!HeldRender.visible()) return;
        ci.cancel();   // no main- or off-hand items while the phone is out
        // a shader pack draws the hands twice (solid, then see-through): the phone once, in the first
        if (HeldRender.shaderHands() && HeldRender.drawnFrame == HeldRender.frame) return;
        HeldRender.drawnFrame = HeldRender.frame;
        AvatarRenderState avatar = playerState.avatarRenderState;
        if (avatar == null) return;
        poseStack.pushPose();
        // same view sway vanilla applies before drawing the hands
        float keep = 1 - dev.p01t3rphone.PhoneConfig.steadyHold / 100F;   // SteadyHold takes the sway away
        poseStack.rotateDegrees(Axis.XP, (state.viewXRot - state.xBob) * 0.1F * keep);
        poseStack.rotateDegrees(Axis.YP, (state.viewYRot - state.yBob) * 0.1F * keep);
        HeldRender.tremble(poseStack);   // hurt: shaking hands
        HeldRender.drawing = true;
        try {
                        // the map hold lowers the phone as you look up; the Camera keeps it raised in front of you as if looking down
            HumanoidArm one = HeldRender.oneHand();
            if (one != null) {   // one hand (picked with the hand key, or the selfie camera): screen toward you
                HeldRender.selfieHold = true;
                HeldRender.offHand = one != net.minecraft.client.Minecraft.getInstance().options.mainHand().get();
                poseStack.translate(0.0F, 0.08F, 0.0F);   // a little higher than a one-handed map
                dev.p01t3rphone.Platform.P.mapHands(this, poseStack, out, avatar.lightCoords, true, one, 0, HeldRender.lowered(partialTicks), playerState, state);
            } else {
                float pitch = HeldRender.cameraRaised() ? 90.0F : avatar.xRot;
                dev.p01t3rphone.Platform.P.mapHands(this, poseStack, out, avatar.lightCoords, false, null, pitch, HeldRender.lowered(partialTicks), playerState, state);
            }
        } finally {
            HeldRender.drawing = false;
            HeldRender.selfieHold = false;
            HeldRender.offHand = false;
            poseStack.popPose();
        }
    }
}
