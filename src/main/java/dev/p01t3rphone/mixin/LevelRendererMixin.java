package dev.p01t3rphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.p01t3rphone.Phone;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With "Hide crosshair" on, the block selection outline goes too while the phone is out. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "submitBlockOutline", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$outline(PoseStack poseStack, SubmitNodeCollector out, LevelRenderState state, CallbackInfo ci) {
        if (Phone.hideCrosshair()) ci.cancel();
    }
}
