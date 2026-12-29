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
        java.util.List<String> wl = new java.util.ArrayList<>(java.util.Arrays.stream(Theme.WALLPAPERS).map(Theme.Wallpaper::name).toList());
        java.util.List<String> photos = Theme.photos();   // your pictures, added from the phone
        for (int k = 0; k < photos.size(); k++) wl.add("Photo " + (k + 1));
        String[] walls = wl.toArray(String[]::new);
        int now = photos.indexOf(PhoneConfig.wallpaperFile);
        String wallNow = Theme.customWallpaper() && now >= 0 ? "Photo " + (now + 1)
                : walls[Math.max(0, Math.min(Theme.WALLPAPERS.length - 1, PhoneConfig.wallpaper))];
        gen.addEntry(e.startSelector(t("Wallpaper"), walls, wallNow).setDefaultValue(walls[0]).setSaveConsumer(v -> {
            int idx = java.util.Arrays.asList(walls).indexOf(v);
            if (idx >= Theme.WALLPAPERS.length) {
                PhoneConfig.customWallpaper = true;
                PhoneConfig.wallpaperFile = photos.get(idx - Theme.WALLPAPERS.length);
            } else {
                PhoneConfig.customWallpaper = false;
                PhoneConfig.wallpaper = Math.max(0, idx);
            }
        }).build());
        gen.addEntry(e.startBooleanToggle(t("Landscape"), PhoneConfig.landscape).setDefaultValue(false)
                .setTooltip(t("Hold the phone sideways.")).setSaveConsumer(v -> PhoneConfig.landscape = v).build());
        String[] hands = {"Left", "Both", "Right"};
        gen.addEntry(e.startSelector(t("Hand"), hands, hands[Math.max(0, Math.min(2, PhoneConfig.hand))]).setDefaultValue("Both")
                .setSaveConsumer(v -> PhoneConfig.hand = java.util.Arrays.asList(hands).indexOf(v)).build());
        gen.addEntry(e.startIntSlider(t("Brightness"), PhoneConfig.brightness, 30, 100).setDefaultValue(100)
                .setTextGetter(v -> t(v + "%")).setSaveConsumer(v -> PhoneConfig.brightness = v).build());
        gen.addEntry(e.startIntSlider(t("Text size"), PhoneConfig.textScale, 75, 100).setDefaultValue(100)
                .setTextGetter(v -> t(v + "%")).setSaveConsumer(v -> PhoneConfig.textScale = v).build());
        gen.addEntry(e.startBooleanToggle(t("Phone above XP bar"), PhoneConfig.hudIcon).setDefaultValue(true)
                .setTooltip(t("Show the phone icon above the XP number.")).setSaveConsumer(v -> PhoneConfig.hudIcon = v).build());
        gen.addEntry(e.startBooleanToggle(t("New message dot"), PhoneConfig.unreadDot).setDefaultValue(true)
                .setTooltip(t("Red dot on the phone icon when you have unread messages.")).setSaveConsumer(v -> PhoneConfig.unreadDot = v).build());
        gen.addEntry(e.startIntSlider(t("SteadyHold"), PhoneConfig.steadyHold, 0, 100).setDefaultValue(0)
                .setTextGetter(v -> t(v + "%")).setTooltip(t("100% = no bobbing while holding the phone."))
                .setSaveConsumer(v -> PhoneConfig.steadyHold = v).build());
        gen.addEntry(e.startBooleanToggle(t("Toggle Look Around"), PhoneConfig.lookToggle).setDefaultValue(true)
                .setTooltip(t("On: press the Look Around key to look, press again to stop. Off: hold it."))
                .setSaveConsumer(v -> PhoneConfig.lookToggle = v).build());
        gen.addEntry(e.startBooleanToggle(t("Phone icon on nametags"), PhoneConfig.iconNametag).setDefaultValue(true)
                .setTooltip(t("Players with the mod.")).setSaveConsumer(v -> PhoneConfig.iconNametag = v).build());
        gen.addEntry(e.startBooleanToggle(t("Phone icon in tab list"), PhoneConfig.iconTab).setDefaultValue(true)
                .setSaveConsumer(v -> PhoneConfig.iconTab = v).build());
        gen.addEntry(e.startBooleanToggle(t("Hide crosshair while holding"), PhoneConfig.hideCrosshair).setDefaultValue(true)
                .setSaveConsumer(v -> PhoneConfig.hideCrosshair = v).build());
        gen.addEntry(e.startBooleanToggle(t("Lock screen"), PhoneConfig.lockScreen).setDefaultValue(true)
                .setSaveConsumer(v -> PhoneConfig.lockScreen = v).build());
        gen.addEntry(e.startBooleanToggle(t("Lite Mode"), PhoneConfig.lite).setDefaultValue(false)
                .setTooltip(t("For slower computers: less background work and the selfie view filling in more slowly."))
                .setSaveConsumer(v -> PhoneConfig.lite = v).build());
        gen.addEntry(e.startBooleanToggle(t("Notification banners"), PhoneConfig.banners).setDefaultValue(true)
                .setSaveConsumer(v -> PhoneConfig.banners = v).build());
        String[] corners = {"Top Right", "Top Left", "Top Middle", "Bottom Right", "Bottom Left"};
        String[] cornerIds = {"TOP_RIGHT", "TOP_LEFT", "TOP_MIDDLE", "BOTTOM_RIGHT", "BOTTOM_LEFT"};
        int ci = java.util.Arrays.asList(cornerIds).indexOf(PhoneConfig.bannerCorner);
        gen.addEntry(e.startSelector(t("Notification position"), corners, corners[Math.max(0, ci)]).setDefaultValue("Top Right")
                .setSaveConsumer(v -> PhoneConfig.bannerCorner = cornerIds[java.util.Arrays.asList(corners).indexOf(v)]).build());
        String[] notes = dev.p01t3rphone.Sfx.NOTES.stream().map(dev.p01t3rphone.Sfx::noteName).toArray(String[]::new);
        gen.addEntry(e.startSelector(t("Notification sound"), notes, dev.p01t3rphone.Sfx.noteName(PhoneConfig.notifySound)).setDefaultValue("Chime")
                .setSaveConsumer(v -> {
                    for (String id : dev.p01t3rphone.Sfx.NOTES) if (dev.p01t3rphone.Sfx.noteName(id).equals(v)) PhoneConfig.notifySound = id;
                }).build());
        gen.addEntry(e.startIntSlider(t("Volume"), PhoneConfig.volume, 0, 100).setDefaultValue(100)
                .setTextGetter(v -> t(v + "%")).setSaveConsumer(v -> PhoneConfig.volume = v).build());
        gen.addEntry(e.startBooleanToggle(t("24-hour clock"), PhoneConfig.clock24).setDefaultValue(false)
                .setSaveConsumer(v -> PhoneConfig.clock24 = v).build());

        ConfigCategory keys = b.getOrCreateCategory(t("Keybinds"));
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (k.getName().startsWith("key.p01t3rphone.")) keys.addEntry(e.fillKeybindingField(Component.translatable(k.getName()), k).build());
        }
        return b.build();
    }
}
