package dev.p01t3rphone;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.function.Consumer;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * Apps still being made: in the App Store, but getting one asks for the dev password. Until then the app counts as not on
 * the phone, whatever the settings file says. The password isn't in here, only a one-way check of it.
 */
final class DevLock {
    private static final Set<String> APPS = Set.of("earth");
    private static final int ROUNDS = 300000;   // slow on purpose, against guessing
    private static final String SALT = "143db4fbd3ecd1559f8c6db02d21057d";
    private static final String CHECK = "32b43610a82ad8b5871bf187960b64b632bd8a3cb768833486fc00e95cdc13a4";
    private static String tested;            // the key last looked at, and whether it was right
    private static boolean right;

    private DevLock() {
    }

    static boolean needs(String app) {
        return APPS.contains(app);
    }

    /** Locked, and the password hasn't been given for it. */
    static boolean locked(String app) {
        if (!APPS.contains(app)) return false;
        String key = PhoneConfig.devKey;
        if (!key.equals(tested)) {
            right = opens(key);
            tested = key;
        }
        return !right;
    }

    private static boolean opens(String key) {
        try {
            return !key.isEmpty() && CHECK.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(HexFormat.of().parseHex(key))));
        } catch (Exception e) {
            return false;
        }
    }

    /** Tries a password (off the main thread, it takes a moment); {@code done} hears whether it was right. */
    static void enter(String password, Consumer<Boolean> done) {
        Util.ioPool().execute(() -> {
            String key = "";
            try {
                PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), HexFormat.of().parseHex(SALT), ROUNDS, 256);
                key = HexFormat.of().formatHex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't check the dev password: {}", e.toString());
            }
            String k = key;
            Minecraft.getInstance().execute(() -> {
                boolean ok = opens(k);
                if (ok) PhoneConfig.devKey = k;   // saved with the settings when the app is added
                done.accept(ok);
            });
        });
    }

    /** The app was removed: getting it again asks again. */
    static void forget(String app) {
        if (APPS.contains(app)) PhoneConfig.devKey = "";
    }
}
