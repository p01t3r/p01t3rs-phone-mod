package dev.p01t3rphone.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The phone camera's zoom: narrows the world's field of view (the hands and the phone keep theirs). */
@Mixin(Camera.class)
public abstract class CameraFovMixin {
    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void p01t3rphone$zoom(float partialTick, CallbackInfoReturnable<Float> cir) {
        float z = dev.p01t3rphone.CameraApp.zoom();
        if (z > 1.001F) cir.setReturnValue(cir.getReturnValue() / z);
    }
}
