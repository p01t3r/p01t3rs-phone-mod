package dev.p01t3rearth;

import com.google.gson.Gson;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * Your progress, in config/p01t3rearth/&lt;account&gt;.dat: scrambled, with a seal made from what's in it and your
 * account. A file whose seal is wrong was changed by hand (or is someone else's): the save is marked Modified for
 * good. The last 3 saves that checked out are kept next to it, and stand in if the file can't be read.
 */
public final class Save {
    public static final class Hatch {
        public int metres;       // how far it has to be walked: 2000, 5000 or 10000
        public int tier;         // how good it is: 1, 2 or 3; 0 for one from when they were 500, 1000 and 2000
        public double walked;
        public boolean on;       // counting your steps: only once you press Hatch

        public boolean ready() {
            return walked >= metres;
        }
    }

    public static final class Data {
        public boolean modified, started, auto, hidden;   // auto: your buddy battles by itself; hidden: no mobs drawn in the world
        public int level = 1, nextId = 1, buddy = -1;
        public long xp, lastBell, startedAt;
        public int bells;
        public Map<Integer, String> boxNames = new HashMap<>();
        public double walked, buddyWalked, healWalked, buddyAfk;   // metres; and seconds away from the keyboard
        public List<Mon> mobs = new ArrayList<>();
        public List<Integer> party = new ArrayList<>();
        public List<Hatch> spawners = new ArrayList<>();
        public Map<String, Integer> essence = new HashMap<>(), items = new HashMap<>(), seen = new HashMap<>(), caught = new HashMap<>();
        public Set<Integer> claimed = new HashSet<>();                 // levels whose rewards you took
        public Map<String, Trade> trades = new LinkedHashMap<>();       // open ones and the last few that are over, by id
        public Set<String> closed = new HashSet<>();                    // every one that's over: its messages don't count again
        /** Spawns caught or beaten already, and ones that already gave XP and essence, until they'd be gone anyway. */
        public Map<String, Long> used = new HashMap<>(), rewarded = new HashMap<>();
    }

    private static final int BACKUPS = 3;
    private static final byte[] MAGIC = "P01T3R-EARTH-1\n".getBytes(StandardCharsets.US_ASCII);
    private static final Gson GSON = new Gson();
    private static Data data;
    private static boolean dirty;
    private static long savedAt;

    private Save() {
    }

    public static Data get() {
        if (data == null) load();
        return data;
    }

    /** Something changed: written within a few seconds. */
    public static void changed() {
        dirty = true;
    }

    static void tick() {
        if (dirty && Util.getMillis() - savedAt > 3000) write(true);
    }

    static void flush() {
        if (dirty) write(false);
    }

    // ------------------------------------------------------------------ files

    private static String account() {
        return Minecraft.getInstance().getUser().getProfileId().toString();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rearth").resolve(account() + ".dat");
    }

    private static Path backup(int i) {
        return file().resolveSibling(account() + ".good" + i);
    }

    private static void load() {
        data = null;
        boolean tampered = false;
        Path f = file();
        try {
            if (Files.exists(f) && Files.size(f) > 0) {
                byte[] raw = Files.readAllBytes(f);
                boolean good = sealed(raw);
                data = open(raw);
                tampered = !good;
                if (good && data != null) keep(raw);   // this one checked out: it joins the last 3
            }
        } catch (IOException e) {
            Earth.LOG.warn("Couldn't read the save: {}", e.toString());
        }
        for (int i = 1; data == null && i <= BACKUPS; i++) {   // unreadable or missing: the newest good one
            try {
                Path b = backup(i);
                if (!Files.exists(b)) continue;
                byte[] raw = Files.readAllBytes(b);
                if (sealed(raw)) data = open(raw);
                if (data != null) Earth.LOG.info("Save restored from backup {}", i);
            } catch (IOException e) {
                Earth.LOG.warn("Couldn't read backup {}: {}", i, e.toString());
            }
        }
        if (data == null) data = new Data();
        if (tampered && !data.modified) {
            data.modified = true;
            dirty = true;
            Earth.LOG.warn("The save's seal is wrong: marked Modified");
        }
        data.mobs.removeIf(m -> m.dex() == null);   // a mob that's no longer in the game
        if (data.started && data.startedAt == 0) data.startedAt = data.mobs.stream().mapToLong(m -> m.caughtAt).min().orElse(System.currentTimeMillis());   // from before it was kept
    }

    /** The save that was just read moves into first place of the last 3 good ones. */
    private static void keep(byte[] raw) throws IOException {
        if (Files.exists(backup(1)) && Arrays.equals(Files.readAllBytes(backup(1)), raw)) return;
        for (int i = BACKUPS; i > 1; i--) if (Files.exists(backup(i - 1))) Files.move(backup(i - 1), backup(i), StandardCopyOption.REPLACE_EXISTING);
        Files.write(backup(1), raw);
    }

    private static void write(boolean background) {
        dirty = false;
        savedAt = Util.getMillis();
        long now = System.currentTimeMillis();
        data.used.values().removeIf(t -> t < now);
        data.rewarded.values().removeIf(t -> t < now);
        String json = GSON.toJson(data), who = account();
        Path f = file();
        Runnable r = () -> store(f, who, json);
        if (background) Util.ioPool().execute(r);
        else r.run();
    }

    private static synchronized void store(Path f, String who, String json) {
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.write(tmp, seal(json, who));
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | GeneralSecurityException e) {
            Earth.LOG.warn("Couldn't save: {}", e.toString());
        }
    }

    /** Start over from nothing (offered on the You page). The old one and its backups are gone. */
    public static void startNew() {
        for (int i = 1; i <= BACKUPS; i++) {
            try {
                Files.deleteIfExists(backup(i));
            } catch (IOException e) {
                Earth.LOG.warn("Couldn't delete backup {}: {}", i, e.toString());
            }
        }
        data = new Data();
        write(false);
    }

    // ------------------------------------------------------------------ the lock

    private static byte[] key(String use, String who) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest((use + "|bestiary keeper|" + who).getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] scramble(int mode, byte[] body, byte[] iv, String who) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
        c.init(mode, new SecretKeySpec(key("lock", who), "AES"), new IvParameterSpec(iv));
        return c.doFinal(body);
    }

    private static byte[] stamp(byte[] raw, int length, String who) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key("seal", who), "HmacSHA256"));
        m.update(raw, 0, length);
        return m.doFinal();
    }

    /** The file: a header, 16 random bytes, the scrambled save, and 32 bytes of seal over all of it. */
    private static byte[] seal(String json, String who) throws IOException, GeneralSecurityException {
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(zip)) {
            z.write(json.getBytes(StandardCharsets.UTF_8));
        }
        byte[] iv = new byte[16];
        new SecureRandom().nextBytes(iv);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(MAGIC);
        out.write(iv);
        out.write(scramble(Cipher.ENCRYPT_MODE, zip.toByteArray(), iv, who));
        byte[] body = out.toByteArray();
        out.write(stamp(body, body.length, who));
        return out.toByteArray();
    }

    private static boolean sealed(byte[] raw) {
        int n = raw.length - 32;
        try {
            return n > MAGIC.length + 16 && MessageDigest.isEqual(stamp(raw, n, account()), Arrays.copyOfRange(raw, n, raw.length));
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    /** What's in a save file, or null when it can't be made out. */
    private static Data open(byte[] raw) {
        try {
            int at = MAGIC.length;
            byte[] iv = Arrays.copyOfRange(raw, at, at + 16), body = Arrays.copyOfRange(raw, at + 16, raw.length - 32);
            try (GZIPInputStream z = new GZIPInputStream(new ByteArrayInputStream(scramble(Cipher.DECRYPT_MODE, body, iv, account())))) {
                return GSON.fromJson(new String(z.readAllBytes(), StandardCharsets.UTF_8), Data.class);
            }
        } catch (Exception e) {
            return null;
        }
    }
}
