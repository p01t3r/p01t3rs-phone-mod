package dev.p01t3rphone.compat;

import dev.p01t3rphone.HeldRender;
import java.lang.reflect.Proxy;
import java.util.function.BooleanSupplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.HumanoidArm;

/**
 * Punchy (first-person arm animations). It draws its arms before the game's own, on some set-ups before the phone's
 * code gets a say, so it has to be told: off while both hands hold the phone; with the phone in the off hand it keeps
 * animating the main hand, and only its off-hand arm and item go.
 */
public final class PunchyCompat {
    private static final int EVERYTHING = 1023;   // all of its layers: arm, armour, overlays, item

    private PunchyCompat() {
    }

    public static void init() {
        if (!FabricLoader.getInstance().isModLoaded("punchy")) return;
        Class<?> api;
        boolean perArm = false;
        try {
            api = Class.forName("punchy.api.PunchyApi", true, PunchyCompat.class.getClassLoader());
        } catch (Throwable none) {
            return;   // an older Punchy without this
        }
        try {
            Class<?> look = Class.forName("punchy.api.PunchyApi$LayerLook", true, api.getClassLoader());
            Object hide = Proxy.newProxyInstance(look.getClassLoader(), new Class<?>[]{look}, (self, m, args) -> switch (m.getName()) {
                case "hide" -> offHandOnly() && (boolean) args[1] == offIsLeft() ? EVERYTHING : 0;
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == args[0];
                case "toString" -> "p01t3rphone";
                default -> null;
            });
            api.getMethod("hideLayers", String.class, look).invoke(null, "p01t3rphone", hide);
            perArm = true;
        } catch (Throwable ignored) {
            // no hiding one arm: it's off whenever the phone is out
        }
        try {
            boolean keepMain = perArm;
            BooleanSupplier off = () -> HeldRender.visible() && !(keepMain && offHandOnly());
            api.getMethod("disable", String.class, BooleanSupplier.class).invoke(null, "p01t3rphone", off);
        } catch (Throwable ignored) {
        }
    }

    /** The phone is in the off hand and the main hand is free (as the hands are drawn). */
    private static boolean offHandOnly() {
        if (!HeldRender.visible()) return false;
        HumanoidArm one = HeldRender.oneHand();
        return one != null && one != Minecraft.getInstance().options.mainHand().get();
    }

    private static boolean offIsLeft() {
        return Minecraft.getInstance().options.mainHand().get() == HumanoidArm.RIGHT;
    }
}
