package dev.p01t3rphone;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/** Interface sounds by their id ("ui.button.click"): the same on every game version. */
public final class Sfx {
    private static final Map<String, SoundEvent> EVENTS = new HashMap<>();

    private Sfx() {
    }

    /** Every note block sound (block.note_block.*), for the notification sound. */
    public static final java.util.List<String> NOTES = java.util.List.of("harp", "basedrum", "snare", "hat", "bass", "flute", "bell", "guitar",
            "chime", "xylophone", "iron_xylophone", "cow_bell", "didgeridoo", "bit", "banjo", "pling", "trumpet", "trumpet_exposed",
            "trumpet_weathered", "trumpet_oxidized", "imitate.zombie", "imitate.skeleton", "imitate.creeper", "imitate.ender_dragon",
            "imitate.wither_skeleton", "imitate.piglin");

    /** A note sound's name for the settings ("iron_xylophone" -> "Iron Xylophone", "imitate.zombie" -> "Zombie"). */
    public static String noteName(String id) {
        String s = id.startsWith("imitate.") ? id.substring(8) : id;
        StringBuilder b = new StringBuilder();
        for (String w : s.split("_")) b.append(b.length() == 0 ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return b.toString();
    }

    /** The chosen notification sound (unless notifications are off). */
    static void notify(float pitch) {
        if (!PhoneConfig.silent) play("block.note_block." + PhoneConfig.notifySound, pitch, 0.9F);
    }

    /** Played at the phone's volume. */
    static void play(String id, float pitch, float volume) {
        volume *= PhoneConfig.volume / 100F;
        if (volume <= 0) return;
        Platform.P.playUi(EVENTS.computeIfAbsent(id, k -> SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace(k))), pitch, volume);
    }
}
