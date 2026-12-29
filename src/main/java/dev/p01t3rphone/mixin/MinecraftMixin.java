package dev.p01t3rphone.mixin;

import dev.p01t3rphone.Phone;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tabbing out while holding the phone doesn't open the pause menu ("Pause on lost focus"). */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    /** The Camera's shutter waits for whole frames drawn without the phone. */
    @Inject(method = "renderFrame", at = @At("TAIL"))
    private void p01t3rphone$frameDone(boolean advance, CallbackInfo ci) {
        dev.p01t3rphone.CameraApp.frameDone();
        dev.p01t3rphone.PhoneShot.frameDone();
    }

    @Inject(method = "pauseIfInactive", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$noPause(CallbackInfo ci) {
        if (Phone.held()) ci.cancel();
    }
}
