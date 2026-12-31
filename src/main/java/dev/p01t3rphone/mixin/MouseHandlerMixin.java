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
        if (handle != 0L && handle == minecraft.getWindow().handle() && Phone.onMouseButton(info.button(), action == 1)) {
            dev.p01t3rphone.VoiceBridge.mouse(info, action);   // push to talk still hears it
            ci.cancel();
        }
    }

    @Shadow
    private double accumulatedDX;
    @Shadow
    private double accumulatedDY;

    /** CraftMine has the mouse: moving it turns your view in the phone's world, not you. */
    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$craftLook(double frameTime, CallbackInfo ci) {
        if (!minecraft.mouseHandler.isMouseGrabbed() || !dev.p01t3rphone.CraftMineApp.wantsMouse()) return;
        double s = minecraft.options.sensitivity().get() * 0.6 + 0.2, k = s * s * s * 8 * 0.15;   // the game's own mouse speed
        dev.p01t3rphone.CraftMineApp.look(accumulatedDX * k, accumulatedDY * k * (minecraft.options.invertMouseY().get() ? -1 : 1));
        accumulatedDX = 0;
        accumulatedDY = 0;
        ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$scroll(long handle, double xoffset, double yoffset, CallbackInfo ci) {
        if (handle != 0L && handle == minecraft.getWindow().handle() && Phone.onScroll(yoffset)) ci.cancel();
    }
}
