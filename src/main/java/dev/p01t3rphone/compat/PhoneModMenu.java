package dev.p01t3rphone.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.p01t3rphone.Phone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;

/** Mod Menu's settings button: opens the Phone page of p01t3r's Essentials if it's installed, otherwise Cloth. */
public final class PhoneModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            if (FabricLoader.getInstance().isModLoaded("p01t3ressentials")) {
                try {
                    Object s = Class.forName("dev.p01t3ressentials.EssentialsScreen").getMethod("openAt", Screen.class, String.class)
                            .invoke(null, parent, Phone.ID);
                    if (s instanceof Screen screen) return screen;
                } catch (Throwable t) {
                    Phone.LOG.warn("Couldn't open the Essentials menu, using the plain one: {}", t.toString());
                }
            }
            return PhoneClothScreen.create(parent);
        };
    }
}
