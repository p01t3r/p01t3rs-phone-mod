package dev.p01t3rphone.compat;

import dev.p01t3rphone.Phone;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;

/**
 * Essential's loader adds Essential to the game after mods' mixins have been read, so one aimed at it in the usual config
 * finds nothing and is dropped. This adds that one when the mod starts (Essential is there by then) and has it read.
 */
public final class EssentialHook {
    private static final String TARGET = "gg/essential/network/connectionmanager/handler/chat/ServerChatChannelMessagePacketHandler$NotificationHandler.class";

    private EssentialHook() {
    }

    public static void apply() {
        try {
            if (EssentialHook.class.getClassLoader().getResource(TARGET) == null) return;   // no Essential, or not this version of it
            Mixins.addConfiguration("p01t3rphone.essential.mixins.json");
            Object transformer = MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
            Field f = transformer.getClass().getDeclaredField("processor");
            f.setAccessible(true);
            Object processor = f.get(transformer);
            Method select = processor.getClass().getDeclaredMethod("select", MixinEnvironment.class);   // normally only before the game's classes load
            select.setAccessible(true);
            select.invoke(processor, MixinEnvironment.getCurrentEnvironment());
        } catch (Throwable t) {
            Phone.LOG.warn("Essential's own message pop-ups stay on: {}", t.toString());
        }
    }
}
