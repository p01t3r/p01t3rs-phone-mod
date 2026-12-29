package dev.p01t3rphone.mixin;

import dev.p01t3rphone.Phone;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Essential's own pop-up and sound for a new chat message stay quiet while the phone is out: the phone shows its own
 * notification then (and will have messages of its own going back and forth, for games). Only applies if Essential
 * is installed and has this class; otherwise it's skipped.
 */
@Pseudo
@Mixin(targets = "gg.essential.network.connectionmanager.handler.chat.ServerChatChannelMessagePacketHandler$NotificationHandler", remap = false)
public abstract class EssentialNotifyMixin {
    @Inject(method = "accept(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void p01t3rphone$quiet(String name, CallbackInfo ci) {
        ci.cancel();   // Essential's own message pop-up and sound, always: the phone's notifications take their place
    }
}
