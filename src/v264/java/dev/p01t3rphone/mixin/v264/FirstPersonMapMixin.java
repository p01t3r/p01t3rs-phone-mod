package dev.p01t3rphone.mixin.v264;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.p01t3rphone.HeldRender;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 26.4: the phone drawn where the map would be. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class FirstPersonMapMixin {
    @Inject(method = "submitMap", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$phoneInsteadOfMap(PoseStack poseStack, SubmitNodeCollector out, int lightCoords, boolean mainHand,
                                               FirstPersonHandsAndItemsRenderState state, CallbackInfo ci) {
        if (!HeldRender.drawing) return;
        ci.cancel();
        HeldRender.drawPhone(poseStack, out, lightCoords);
    }
}
