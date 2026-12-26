package dev.p01t3rphone.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Always the plain Cloth settings screen. p01t3r's Essentials builds its Phone page from this. */
public final class PhoneClothFactory implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return PhoneClothScreen::create;
    }
}
