package dev.p01t3rphone.mixin;

import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No HUD for the frames a phone screenshot is taken from (the hands still drawn, unlike F1). */
@Mixin(Hud.class)
public abstract class HudShotMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void p01t3rphone$hideForShot(CallbackInfo ci) {
        if (dev.p01t3rphone.PhoneShot.hideHud()) ci.cancel();
    }

    /** The scoreboard at the side, switched off in the Server app. */
    @Inject(method = "displayScoreboardSidebar", at = @At("HEAD"), cancellable = true, require = 0)
    private void p01t3rphone$sidebar(CallbackInfo ci) {
        if (!dev.p01t3rphone.PhoneConfig.sidebar) ci.cancel();
    }
}
