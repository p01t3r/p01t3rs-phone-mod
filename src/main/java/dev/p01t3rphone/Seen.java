package dev.p01t3rphone;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

/**
 * Players known to have the phone mod: anyone seen holding their phone (the spare skin bit), and you. Remembered
 * in config/p01t3rphone_seen.txt. Their names get a little phone icon in nametags, the tab list and chat.
 */
public final class Seen {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_seen.txt");
    private static final Set<UUID> seen = new LinkedHashSet<>();
    /** Names of online players with the mod, for spotting them in chat lines. */
    private static Set<String> names = Set.of();
    private static boolean loaded;
    private static int timer;
    /** The icon: one glyph from the phone's own font. */
    private static final Style ICON_STYLE = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath(Phone.ID, "icons")))
            .withColor(ChatFormatting.WHITE).withBold(false).withItalic(false).withUnderlined(false).withStrikethrough(false).withObfuscated(false);

    private Seen() {
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (Files.exists(FILE)) for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                try {
                    seen.add(UUID.fromString(l.trim()));
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't read {}: {}", FILE, e.toString());
        }
    }

    public static boolean has(UUID uuid) {
        load();
        return uuid != null && seen.contains(uuid);
    }

    private static void add(UUID uuid) {
        if (uuid == null || !seen.add(uuid)) return;
        try {
            SaveFile.write(FILE, String.join("\n", seen.stream().map(UUID::toString).toList()) + "\n");
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save {}: {}", FILE, e.toString());
        }
    }

    /** Every second: look for players holding a phone, and refresh the names to mark in chat. */
    static void tick(Minecraft mc) {
        if (--timer > 0) return;
        timer = 20;
        load();
        if (mc.player != null) add(mc.player.getUUID());
        if (mc.level != null) {
            for (AbstractClientPlayer p : mc.level.players()) {
                byte parts = p.getEntityData().get(dev.p01t3rphone.mixin.AvatarAccessor.p01t3rphone$customisation());
                if ((parts & Phone.HOLD_BIT) != 0) add(p.getUUID());
            }
        }
        Set<String> n = new HashSet<>();
        if (mc.getConnection() != null) {
            for (PlayerInfo i : mc.getConnection().getOnlinePlayers()) if (seen.contains(i.getProfile().id())) n.add(i.getProfile().name());
        }
        names = n;
    }

    public static MutableComponent icon() {
        return Component.literal("\uE000").withStyle(ICON_STYLE);
    }

    /** The icon and a space, then the name. */
    public static Component mark(Component name) {
        return Component.empty().append(icon()).append(Component.literal(" ").withStyle(ICON_STYLE.withFont(FontDescription.DEFAULT))).append(name);
    }

    /** For the nametag over someone's head. */
    public static Component nametag(UUID uuid, Component tag) {
        return tag != null && PhoneConfig.iconNametag && has(uuid) ? mark(tag) : tag;
    }

    /** For the tab list. */
    public static Component tab(PlayerInfo info, Component name) {
        return name != null && PhoneConfig.iconTab && info != null && has(info.getProfile().id()) ? mark(name) : name;
    }

    /** A chat line: the icon goes in front of the first name of someone with the mod. */
    public static Component chat(Component line) {
        if (!PhoneConfig.iconChat || names.isEmpty() || line == null) return line;
        String plain = line.getString();
        int at = -1;
        for (String n : names) {
            int i = find(plain, n);
            if (i >= 0 && (at < 0 || i < at)) at = i;
        }
        if (at < 0 || at > 64) return line;   // only near the start, where the sender's name goes
        // rebuild the line from its styled pieces, with the icon slipped in before the name
        MutableComponent out = Component.empty();
        int[] pos = {0};
        boolean[] done = {false};
        final int where = at;
        Platform.P.visit(line, (style, text) -> {
            int start = pos[0], end = start + text.length();
            if (!done[0] && where >= start && where < end) {
                int cut = where - start;
                if (cut > 0) out.append(Component.literal(text.substring(0, cut)).withStyle(style));
                out.append(icon()).append(Component.literal(" ").withStyle(style));
                out.append(Component.literal(text.substring(cut)).withStyle(style));
                done[0] = true;
            } else out.append(Component.literal(text).withStyle(style));
            pos[0] = end;
        });
        return done[0] ? out : line;
    }

    /** The name as a whole word (not inside a longer name). */
    private static int find(String text, String name) {
        int from = 0;
        while (true) {
            int i = text.indexOf(name, from);
            if (i < 0) return -1;
            boolean before = i == 0 || !word(text.charAt(i - 1)), after = i + name.length() >= text.length() || !word(text.charAt(i + name.length()));
            if (before && after) return i;
            from = i + 1;
        }
    }

    private static boolean word(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }
}
