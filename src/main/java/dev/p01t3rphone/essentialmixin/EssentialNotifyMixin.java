package dev.p01t3rphone.essentialmixin;


import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Essential's own pop-up and sound for a new chat message never show: the phone's notification takes their place (with
 * emojis as pictures). In a config of its own, added by {@link dev.p01t3rphone.compat.EssentialHook} once Essential is there.
 */
@Pseudo
@Mixin(targets = "gg.essential.network.connectionmanager.handler.chat.ServerChatChannelMessagePacketHandler$NotificationHandler", remap = false)
public abstract class EssentialNotifyMixin {
    @Inject(method = "accept(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void p01t3rphone$quiet(String name, CallbackInfo ci) {
        ci.cancel();   // Essential's own message pop-up and sound, always: the phone's notifications take their place
    }
}
