package dev.p01t3rphone.compat;

import dev.p01t3rphone.HeldRender;
import dev.p01t3rphone.Phone;
import java.lang.reflect.Proxy;
import net.fabricmc.loader.api.FabricLoader;

/** First-person Model (your body when you look down): off while the phone is out, or its body holds a second phone behind it. */
public final class FirstPersonModelCompat {
    private FirstPersonModelCompat() {
    }

    public static void init() {
        if (!FabricLoader.getInstance().isModLoaded("firstperson")) return;
        try {
            ClassLoader cl = FirstPersonModelCompat.class.getClassLoader();
            Class<?> handler = Class.forName("dev.tr7zw.firstperson.api.ActivationHandler", true, cl);
            Object h = Proxy.newProxyInstance(cl, new Class<?>[]{handler}, (proxy, method, args) -> switch (method.getName()) {
                case "preventFirstperson" -> Phone.held() || HeldRender.visible();
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> "p01t3rphone";
            });
            Class.forName("dev.tr7zw.firstperson.api.FirstPersonAPI", true, cl).getMethod("registerPlayerHandler", Object.class).invoke(null, h);
        } catch (Throwable ignored) {
            // another version without this
        }
    }
}
