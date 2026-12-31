package dev.p01t3rphone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Util;

/**
 * Screen time: how long the phone is out, in real-world time, per day (a new day starts at 00:00 UTC, like everything
 * daily on the phone). For each day it keeps the total, each hour (0-23, UTC) and each app. The last 30 days are kept in config/p01t3rphone_screentime.json.
 */
final class ScreenTime {
    static final class Day {
        long total;
        long[] hours = new long[24];
        Map<String, Long> apps = new LinkedHashMap<>();
        String since;   // the all-time record only: counting from this day
    }

    private static final String ALL = "all";   // kept with the days (sorts after them, so trimming old days leaves it)

    private static final Gson GSON = new GsonBuilder().create();
    private static TreeMap<String, Day> days;   // "2026-12-27" -> that day
    private static long lastAt, savedAt;
    private static boolean dirty;

    private ScreenTime() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_screentime.json");
    }

    private static TreeMap<String, Day> days() {
        if (days == null) {
            days = new TreeMap<>();
            try {
                Path f = file();
                if (Files.exists(f)) {
                    Map<String, Day> m = GSON.fromJson(Files.readString(f), new TypeToken<Map<String, Day>>() {
                    }.getType());
                    if (m != null) days.putAll(m);
                }
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't read screen time: {}", e.toString());
            }
        }
        return days;
    }

    static Day day(LocalDate date) {
        return days().get(date.toString());
    }

    /** Every minute the phone has been out, ever (counting from the first day on record). */
    static Day allTime() {
        TreeMap<String, Day> d = days();
        Day all = d.get(ALL);
        if (all == null) {   // first time: start from the days still on record
            Day fresh = new Day();
            fresh.hours = null;
            for (Map.Entry<String, Day> e : d.entrySet()) {
                Day day = e.getValue();
                fresh.total += day.total;
                if (day.apps != null) day.apps.forEach((k, v) -> fresh.apps.merge(k, v, Long::sum));
                if (fresh.since == null) fresh.since = e.getKey();
            }
            if (fresh.since == null) fresh.since = LocalDate.now(java.time.ZoneOffset.UTC).toString();
            d.put(ALL, fresh);
            dirty = true;
            all = fresh;
        }
        if (all.apps == null) all.apps = new LinkedHashMap<>();
        return all;
    }

    /** The app on the screen right now, by name. */
    static String app() {
        if (LockScreen.locked) return "Lock Screen";
        return switch (PhoneUI.page) {
            case HOME -> "Home Screen";
            case LIST, CHAT, GROUP -> "Chat";
            case SETTINGS -> "Settings";
            case PHOTOS -> "Photos";
            case CALC -> "Calculator";
            case NOTES -> "Notes";
            case CALLS -> "Phone";
            case CONTACTS -> "Contacts";
            case CAMERA -> "Camera";
            case PAINT -> "Paint";
            case SNAKE -> "Snake";
            case TETRIS -> "Tetris";
            case FLAPPY -> "Flappy";
            case PONG -> "Pong";
            case CROSSY -> "Crossy";
            case STORE -> "App Store";
            case MINEFINDER -> "MineFinder";
            case SPOTIFY -> "Spotify";
            case CRAFTMINE -> "CraftMine";
            case MAPS -> "Maps";
            case COMPASS -> "Compass";
            case HEALTH -> "Health";
            case SERVER -> "Server";
            case CLOCK -> "Clock";
            case CHESS -> "Chess";
            case BROWSER -> "Browser";
            case CONNECT4 -> "Connect 4";
            case TICTACTOE -> "Tic Tac Toe";
            case ADDON -> PhoneUI.addon.name;
        };
    }

    /** Client tick: adds the real time since the last tick while the phone is out. */
    static void tick(boolean out) {
        long now = System.currentTimeMillis();
        long d = lastAt == 0 ? 0 : Math.min(2000, Math.max(0, now - lastAt));   // gaps (pauses, lag) don't count past 2 s
        lastAt = now;
        if (out && d > 0) {
            LocalDateTime t = LocalDateTime.now(java.time.ZoneOffset.UTC);
            Day day = days().computeIfAbsent(t.toLocalDate().toString(), k -> new Day());
            if (day.hours == null || day.hours.length != 24) day.hours = new long[24];
            if (day.apps == null) day.apps = new LinkedHashMap<>();
            day.total += d;
            day.hours[t.getHour()] += d;
            day.apps.merge(app(), d, Long::sum);
            Day all = allTime();
            all.total += d;
            all.apps.merge(app(), d, Long::sum);
            dirty = true;
        }
        if (dirty && Util.getMillis() - savedAt > 30_000) save();
    }

    static void save() {
        if (!dirty || days == null) return;
        dirty = false;
        savedAt = Util.getMillis();
        while (days.size() > 30) days.pollFirstEntry();
        String json = GSON.toJson(days);
        Path f = file();
        Util.ioPool().execute(() -> {
            try {
                SaveFile.write(f, json);
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't save screen time: {}", e.toString());
            }
        });
    }

    /** "3d 4h" once it's past a day, otherwise as {@link #format}. */
    static String formatLong(long ms) {
        long h = ms / 3_600_000L;
        return h >= 24 ? (h / 24) + "d " + (h % 24) + "h" : format(ms);
    }

    /** "2h 5m", "12m", "<1m". */
    static String format(long ms) {
        long m = ms / 60_000;
        if (m < 1) return ms > 0 ? "<1m" : "0m";
        return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + "m";
    }
}
