package dev.p01t3rphone;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.services.ProfileResult;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;

/** Names and skin faces for chat members, looked up once each and cached. Only touched on the main thread. */
final class People {
    private static final Map<UUID, String> names = new HashMap<>();
    private static final Set<UUID> nameAsked = new HashSet<>();
    private static final Map<UUID, Identifier> skins = new HashMap<>();
    private static final Set<UUID> skinAsked = new HashSet<>();

    private People() {
    }

    private static PlayerInfo online(UUID uuid) {
        ClientPacketListener c = Minecraft.getInstance().getConnection();
        return c == null ? null : c.getPlayerInfo(uuid);
    }

    static String name(UUID uuid) {
        if (uuid == null) return "?";
        String n = names.get(uuid);
        if (n != null) return n;
        PlayerInfo p = online(uuid);
        if (p != null) {
            names.put(uuid, p.getProfile().name());
            return p.getProfile().name();
        }
        if (nameAsked.add(uuid)) {
            CompletableFuture<String> f = EssentialBridge.lookupName(uuid);
            if (f != null) {
                f.whenComplete((name, err) -> {
                    if (name != null && !name.isBlank()) Minecraft.getInstance().execute(() -> names.put(uuid, name));
                });
            }
            skin(uuid);   // the profile fetch fills in the name too if Essential doesn't
        }
        return "...";
    }

    /** Skin texture for drawing a face. Falls back to the default skin until the real one arrives. */
    static Identifier skin(UUID uuid) {
        if (uuid == null) return DefaultPlayerSkin.getDefaultTexture();
        PlayerInfo p = online(uuid);
        if (p != null) return p.getSkin().body().texturePath();
        Identifier s = skins.get(uuid);
        if (s != null) return s;
        if (skinAsked.add(uuid)) {
            Minecraft mc = Minecraft.getInstance();
            CompletableFuture.supplyAsync(() -> mc.services().sessionService().fetchProfile(uuid, false), Util.nonCriticalIoPool())
                    .thenCompose((ProfileResult r) -> {
                        if (r == null) return CompletableFuture.completedFuture(Optional.<PlayerSkin>empty());
                        GameProfile profile = r.profile();
                        if (profile.name() != null && !profile.name().isBlank()) {
                            String n = profile.name();
                            mc.execute(() -> names.putIfAbsent(uuid, n));
                        }
                        return mc.getSkinManager().get(profile);
                    })
                    .whenComplete((skin, err) -> {
                        if (skin != null && skin.isPresent()) {
                            Identifier tex = skin.get().body().texturePath();
                            mc.execute(() -> skins.put(uuid, tex));
                        }
                    });
        }
        return DefaultPlayerSkin.get(uuid).body().texturePath();
    }

    static void clear() {
        nameAsked.removeIf(u -> !names.containsKey(u));   // retry failed lookups next session
        skinAsked.removeIf(u -> !skins.containsKey(u));
    }
}
