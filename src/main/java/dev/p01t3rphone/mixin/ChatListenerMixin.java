package dev.p01t3rphone.mixin;

import dev.p01t3rphone.VoiceBridge;
import net.minecraft.client.multiplayer.chat.ChatListener;
import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every system message from the server, before any mod can hide it: a voice chat invite rings the phone. */
@Mixin(ChatListener.class)
public abstract class ChatListenerMixin {
    @Inject(method = "handleSystemMessage", at = @At("HEAD"))
    private void p01t3rphone$invite(Component message, boolean overlay, CallbackInfo ci) {
        if (!overlay) VoiceBridge.systemMessage(message);
    }

    /** A /msg to us (signed player chat): a call PIN or a join request. */
    @Inject(method = "handlePlayerChatMessage", at = @At("HEAD"))
    private void p01t3rphone$whisper(PlayerChatMessage message, GameProfile sender, ChatType.Bound bound, CallbackInfo ci) {
        if (bound.chatType().is(ChatType.MSG_COMMAND_INCOMING)) VoiceBridge.whisperReceived(message.signedContent(), sender.name(), sender.id());
    }

    /** The same, from a server that sends whispers unsigned. */
    @Inject(method = "handleDisguisedChatMessage", at = @At("HEAD"))
    private void p01t3rphone$whisperUnsigned(Component message, ChatType.Bound bound, CallbackInfo ci) {
        if (bound.chatType().is(ChatType.MSG_COMMAND_INCOMING)) VoiceBridge.whisperReceived(message.getString(), bound.name().getString(), null);
    }
}
