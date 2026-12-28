package dev.p01t3rphone.mixin;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.p01t3rphone.HeldRender;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remembers the camera and projection the hands are drawn with, so clicks can be mapped onto the phone screen. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow
    @Final
    private Projection hudProjection;

    @Shadow
    private void bobView(CameraRenderState cameraState, com.mojang.blaze3d.vertex.PoseStack poseStack) {
    }

    /** SteadyHold: less walking bob on the hands while the phone is out (the world's own bob is left alone). */
    @org.spongepowered.asm.mixin.injection.Redirect(method = "renderItemInHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void p01t3rphone$steady(GameRenderer self, CameraRenderState cameraState, com.mojang.blaze3d.vertex.PoseStack poseStack) {
        float bob = cameraState.entityRenderState.bob;
        if (HeldRender.visible()) cameraState.entityRenderState.bob = bob * (1 - dev.p01t3rphone.PhoneConfig.steadyHold / 100F);
        try {
            bobView(cameraState, poseStack);
        } finally {
            cameraState.entityRenderState.bob = bob;
        }
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void p01t3rphone$capture(CameraRenderState cameraState, PlayerRenderState playerState, GpuTextureView depth, CallbackInfo ci) {
        HeldRender.capture(cameraState.viewRotationMatrix, hudProjection);
        HeldRender.frame++;
        // Camera app: the world is drawn but the hands aren't yet; copy it for the phone's live view
        if (dev.p01t3rphone.HeldRender.wantsPreview() && !dev.p01t3rphone.HeldRender.shaderHands() && !dev.p01t3rphone.CameraPreview.black) {
            dev.p01t3rphone.CameraPreview.copy(((GameRenderer) (Object) this).mainRenderTarget());
        }
    }
}
