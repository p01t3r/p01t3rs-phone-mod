package dev.p01t3rphone;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

public final class PhoneConfig {
    /** Phone size in percent of a held map. */
    public static int size = 100;
    public static boolean hudIcon = true;
    public static boolean unreadDot = true;
    public static boolean hideCrosshair = true;
    public static boolean lockScreen = true;
    public static boolean banners = true;
    /** Notifications silenced with the phone's top left button. */
    public static boolean silent = false;
    public static boolean clock24 = false;
    public static boolean dark = true;
    /** Index into {@link Theme#ACCENTS}. */
    public static int accent = 0;
    /** Index into {@link Theme#WALLPAPERS}. */
    public static int wallpaper = 0;
    /** A picture as the wallpaper instead (the preset still shows through its see-through parts). */
    public static boolean customWallpaper = false;
    /** The picture used as the wallpaper, a file path ("" for none yet). */
    public static String wallpaperFile = "";
    /** Your wallpaper pictures, file paths separated by '|'. */
    public static String wallpaperPhotos = "";
    /** How each wallpaper picture is placed: path -> "zoom,centreX,centreY" (0..1 of the picture). */
    public static final java.util.Map<String, String> wallpaperCrops = new java.util.HashMap<>();
    /** Screen brightness in percent. */
    public static int brightness = 100;
    /** Phone volume in percent (its sounds, and web pages' audio). */
    public static int volume = 100;
    /** Where notifications show on the game screen (Banners.Corner name). */
    public static String bannerCorner = "TOP_RIGHT";
    /** Notification sound: a note block sound id after "block.note_block.". */
    public static String notifySound = "chime";
    /** Text size on the phone screen in percent (scales the whole screen layout). */
    public static int textScale = 100;
    /** The phone held sideways. */
    public static boolean landscape = false;
    /** Which hand holds it: 0 left, 1 both (in the middle), 2 right. */
    public static int hand = 1;
    /** Snake's best score (from before the games kept theirs in {@link #bests}). */
    public static int snakeBest = 0;
    /** How much walking bob and sway the held phone loses: 0 all of it kept, 100 none. */
    public static int steadyHold = 0;
    /** Look Around: a press turns it on and the next turns it off, instead of holding the key. */
    public static boolean lookToggle = true;
    /** Lite mode: less work in the background and fewer extras, for slower computers. */
    public static boolean lite = false;
    /** Each game's best score. */
    public static final java.util.Map<String, Integer> bests = new java.util.HashMap<>();
    /** Apps on the home screen (comma separated ids); the rest are in the App Store. */
    public static String installedApps = HomeScreen.DEFAULT_INSTALLED;
    /** Little phone icons by modded players' names. */
    public static boolean iconNametag = true, iconChat = true, iconTab = true;
    /** Server app: names to ping you about when they join, comma separated. */
    public static String joinAlerts = "";
    /** App Store: shows the dev password was given (see DevLock). */
    public static String devKey = "";
    /** Server app: the game's scoreboard at the side of the screen (off: only on the phone). */
    public static boolean sidebar = true;
    /** Paint: your own colours used lately, newest first (RRGGBB, comma separated). */
    public static String paintRecent = "";
    /** Home screen app order, comma separated ids. */
    public static String appOrder = "chat,photos,settings";

    private PhoneConfig() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone.properties");
    }

    public static void load() {
        Path f = file();
        if (!Files.exists(f)) return;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f)) {
            p.load(r);
            size = clamp(parse(p.getProperty("size"), 100), 50, 150);
            hudIcon = Boolean.parseBoolean(p.getProperty("hudIcon", "true"));
            unreadDot = Boolean.parseBoolean(p.getProperty("unreadDot", "true"));
            hideCrosshair = Boolean.parseBoolean(p.getProperty("hideCrosshair", "true"));
            lockScreen = Boolean.parseBoolean(p.getProperty("lockScreen", "true"));
            banners = Boolean.parseBoolean(p.getProperty("banners", "true"));
            silent = Boolean.parseBoolean(p.getProperty("silent", "false"));
            clock24 = Boolean.parseBoolean(p.getProperty("clock24", "false"));
            dark = Boolean.parseBoolean(p.getProperty("dark", "true"));
            accent = clamp(parse(p.getProperty("accent"), 0), 0, Theme.ACCENTS.length - 1);
            wallpaper = clamp(parse(p.getProperty("wallpaper"), 0), 0, Theme.WALLPAPERS.length - 1);
            customWallpaper = Boolean.parseBoolean(p.getProperty("customWallpaper", "false"));
            wallpaperFile = p.getProperty("wallpaperFile", "");
            wallpaperPhotos = p.getProperty("wallpaperPhotos", wallpaperFile);   // 1.27 kept just one
            wallpaperCrops.clear();
            for (String k : p.stringPropertyNames())
                if (k.startsWith("wallpaperCrop.")) {
                    String v = p.getProperty(k);
                    int bar = v.indexOf('|');   // "zoom,x,y|path"
                    if (bar > 0) wallpaperCrops.put(v.substring(bar + 1), v.substring(0, bar));
                }
            brightness = clamp(parse(p.getProperty("brightness"), 100), 30, 100);
            landscape = Boolean.parseBoolean(p.getProperty("landscape", "false"));
            volume = clamp(parse(p.getProperty("volume"), 100), 0, 100);
            notifySound = p.getProperty("notifySound", "chime");
            bannerCorner = p.getProperty("bannerCorner", "TOP_RIGHT");
            if (!Sfx.NOTES.contains(notifySound)) notifySound = "chime";
            hand = clamp(parse(p.getProperty("hand"), 1), 0, 2);
            snakeBest = Math.max(0, parse(p.getProperty("snakeBest"), 0));
            steadyHold = Math.max(0, Math.min(100, parse(p.getProperty("steadyHold"), 0)));
            lookToggle = Boolean.parseBoolean(p.getProperty("lookToggleOn", "true"));
            lite = Boolean.parseBoolean(p.getProperty("liteMode", "false"));   // a new key: on for everyone once, then as they set it
            bests.clear();
            for (String k : p.stringPropertyNames()) if (k.startsWith("best.")) bests.put(k.substring(5), Math.max(0, parse(p.getProperty(k), 0)));
            if (snakeBest > bests.getOrDefault("snake", 0)) bests.put("snake", snakeBest);
            installedApps = p.getProperty("installedApps", HomeScreen.DEFAULT_INSTALLED);
            joinAlerts = p.getProperty("joinAlerts", "");
            devKey = p.getProperty("devKey", "");
            sidebar = Boolean.parseBoolean(p.getProperty("sidebar", "true"));
            paintRecent = p.getProperty("paintRecent", "");
            iconNametag = Boolean.parseBoolean(p.getProperty("iconNametag", "true"));
            iconChat = Boolean.parseBoolean(p.getProperty("iconChat", "true"));
            iconTab = Boolean.parseBoolean(p.getProperty("iconTab", "true"));
            appOrder = p.getProperty("appOrder", appOrder);
            // text size: 100% is now what 65% used to be (75% to 100% allowed); older settings are converted once
            if (p.getProperty("textSize") != null) textScale = clamp(parse(p.getProperty("textSize"), 100), 75, 100);
            else textScale = 100;
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't read phone settings", e);
        }
    }

    public static void save() {
        Properties p = new Properties();
        p.setProperty("size", String.valueOf(size));
        p.setProperty("hudIcon", String.valueOf(hudIcon));
        p.setProperty("unreadDot", String.valueOf(unreadDot));
        p.setProperty("hideCrosshair", String.valueOf(hideCrosshair));
        p.setProperty("lockScreen", String.valueOf(lockScreen));
        p.setProperty("banners", String.valueOf(banners));
        p.setProperty("silent", String.valueOf(silent));
        p.setProperty("clock24", String.valueOf(clock24));
        p.setProperty("dark", String.valueOf(dark));
        p.setProperty("accent", String.valueOf(accent));
        p.setProperty("wallpaper", String.valueOf(wallpaper));
        p.setProperty("customWallpaper", String.valueOf(customWallpaper));
        p.setProperty("wallpaperFile", wallpaperFile);
        p.setProperty("wallpaperPhotos", wallpaperPhotos);
        int n = 0;
        for (var e : wallpaperCrops.entrySet()) p.setProperty("wallpaperCrop." + (n++), e.getValue() + "|" + e.getKey());
        p.setProperty("brightness", String.valueOf(brightness));
        p.setProperty("landscape", String.valueOf(landscape));
        p.setProperty("volume", String.valueOf(volume));
        p.setProperty("notifySound", notifySound);
        p.setProperty("bannerCorner", bannerCorner);
        p.setProperty("hand", String.valueOf(hand));
        p.setProperty("snakeBest", String.valueOf(snakeBest));
        for (var e : bests.entrySet()) p.setProperty("best." + e.getKey(), String.valueOf(e.getValue()));
        p.setProperty("installedApps", installedApps);
        p.setProperty("joinAlerts", joinAlerts);
        p.setProperty("devKey", devKey);
        p.setProperty("sidebar", String.valueOf(sidebar));
        p.setProperty("paintRecent", paintRecent);
        p.setProperty("steadyHold", String.valueOf(steadyHold));
        p.setProperty("lookToggleOn", String.valueOf(lookToggle));
        p.setProperty("liteMode", String.valueOf(lite));
        p.setProperty("iconNametag", String.valueOf(iconNametag));
        p.setProperty("iconChat", String.valueOf(iconChat));
        p.setProperty("iconTab", String.valueOf(iconTab));
        p.setProperty("textSize", String.valueOf(textScale));
        p.setProperty("appOrder", appOrder);
        try {
            java.io.StringWriter w = new java.io.StringWriter();
            p.store(w, "p01t3r's Phone");
            SaveFile.write(file(), w.toString());
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save phone settings", e);
        }
    }

    private static int parse(String s, int def) {
        try {
            return s == null ? def : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
