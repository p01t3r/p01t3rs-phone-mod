package dev.p01t3rphone.compat;

import dev.p01t3rphone.PhoneConfig;
import dev.p01t3rphone.Theme;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class PhoneClothScreen {
    private PhoneClothScreen() {
    }

    private static Component t(String s) {
        return Component.literal(s);
    }

    public static Screen create(Screen parent) {
        ConfigBuilder b = ConfigBuilder.create().setParentScreen(parent).setTitle(t("Phone"));
        b.setSavingRunnable(PhoneConfig::save);
        ConfigEntryBuilder e = b.entryBuilder();

        ConfigCategory gen = b.getOrCreateCategory(t("General"));
        gen.addEntry(e.startIntSlider(t("Phone size"), PhoneConfig.size, 50, 150).setDefaultValue(100)
                .setTextGetter(v -> t(v + "%")).setTooltip(t("Size of the phone in your hands."))
                .setSaveConsumer(v -> PhoneConfig.size = v).build());
        gen.addEntry(e.startSelector(t("Appearance"), new String[]{"Dark", "Light"}, PhoneConfig.dark ? "Dark" : "Light").setDefaultValue("Dark")
                .setSaveConsumer(v -> PhoneConfig.dark = v.equals("Dark")).build());
        String[] accents = java.util.Arrays.stream(Theme.ACCENTS).map(Theme.Accent::name).toArray(String[]::new);
        gen.addEntry(e.startSelector(t("Accent color"), accents, accents[Math.max(0, Math.min(accents.length - 1, PhoneConfig.accent))])
                .setDefaultValue(accents[0]).setSaveConsumer(v -> PhoneConfig.accent = java.util.Arrays.asList(accents).indexOf(v)).build());
        String[] walls = java.util.Arrays.stream(Theme.WALLPAPERS).map(Theme.Wallpaper::name).toArray(String[]::new);
        gen.addEntry(e.startSelector(t("Wallpaper"), walls, walls[Math.max(0, Math.min(walls.length - 1, PhoneConfig.wallpaper))])
                .setDefaultValue(walls[0]).setSaveConsumer(v -> PhoneConfig.wallpaper = java.util.Arrays.asList(walls).indexOf(v)).build());
        gen.addEntry(e.startIntSlider(t("Brightness"), PhoneConfig.brightness, 30, 100).setDefaultValue(100)
                .setTextGetter(v -> t(v + "%")).setSaveConsumer(v -> PhoneConfig.brightness = v).build());
        gen.addEntry(e.startIntSlider(t("Text size"), PhoneConfig.textScale, 50, 100).setDefaultValue(100)
                .setTextGetter(v -> t(v + "%")).setSaveConsumer(v -> PhoneConfig.textScale = v).build());
        gen.addEntry(e.startBooleanToggle(t("Phone above XP bar"), PhoneConfig.hudIcon).setDefaultValue(true)
                .setTooltip(t("Show the phone icon above the XP number.")).setSaveConsumer(v -> PhoneConfig.hudIcon = v).build());
        gen.addEntry(e.startBooleanToggle(t("New message dot"), PhoneConfig.unreadDot).setDefaultValue(true)
                .setTooltip(t("Red dot on the phone icon when you have unread messages.")).setSaveConsumer(v -> PhoneConfig.unreadDot = v).build());
        gen.addEntry(e.startBooleanToggle(t("Hide crosshair while holding"), PhoneConfig.hideCrosshair).setDefaultValue(true)
                .setSaveConsumer(v -> PhoneConfig.hideCrosshair = v).build());
        gen.addEntry(e.startBooleanToggle(t("Lock screen"), PhoneConfig.lockScreen).setDefaultValue(true)
                .setSaveConsumer(v -> PhoneConfig.lockScreen = v).build());
        gen.addEntry(e.startBooleanToggle(t("Notification banners"), PhoneConfig.banners).setDefaultValue(true)
                .setSaveConsumer(v -> PhoneConfig.banners = v).build());
        gen.addEntry(e.startBooleanToggle(t("24-hour clock"), PhoneConfig.clock24).setDefaultValue(false)
                .setSaveConsumer(v -> PhoneConfig.clock24 = v).build());

        ConfigCategory keys = b.getOrCreateCategory(t("Keybinds"));
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (k.getName().startsWith("key.p01t3rphone.")) keys.addEntry(e.fillKeybindingField(Component.translatable(k.getName()), k).build());
        }
        return b.build();
    }
}
