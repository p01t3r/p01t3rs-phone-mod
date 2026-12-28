package dev.p01t3rphone.mixin;

import dev.p01t3rphone.VoiceBridge;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Every line that lands in the chat box, however it got there (system message, player chat, a plugin's own
 * format...): if you can see a voice chat invite in chat, the phone sees it too. (The phone icon by names is only on
 * nametags and the tab list, not in chat.)
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
    @ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Component p01t3rphone$line(Component message) {
        VoiceBridge.systemMessage(message);   // read the line as the server sent it
        return message;
    }
}
