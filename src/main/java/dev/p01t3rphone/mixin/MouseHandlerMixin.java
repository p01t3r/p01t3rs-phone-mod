package dev.p01t3rphone.mixin;

import dev.p01t3rphone.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clicks and scrolling go to the phone while it's out. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$click(long handle, MouseButtonInfo info, int action, CallbackInfo ci) {
        if (handle != 0L && handle == minecraft.getWindow().handle() && Phone.onMouseButton(info.button(), action == 1)) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$scroll(long handle, double xoffset, double yoffset, CallbackInfo ci) {
        if (handle != 0L && handle == minecraft.getWindow().handle() && Phone.onScroll(yoffset)) ci.cancel();
    }
}
