package dev.p01t3rphone.mixin;

import dev.p01t3rphone.Phone;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Typing into the phone's text box; Esc goes back a page. Everything else (walking...) passes through. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$key(long handle, int action, KeyEvent event, CallbackInfo ci) {
        if (handle != 0L && handle == minecraft.getWindow().handle() && Phone.onKey(event, action)) ci.cancel();
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$char(long handle, CharacterEvent event, CallbackInfo ci) {
        if (handle != 0L && handle == minecraft.getWindow().handle() && Phone.onChar(event.codepoint())) ci.cancel();
    }
}
