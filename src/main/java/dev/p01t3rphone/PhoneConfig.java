package dev.p01t3rphone;

import java.io.Reader;
import java.io.Writer;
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
    /** Screen brightness in percent. */
    public static int brightness = 100;
    /** Text size on the phone screen in percent (scales the whole screen layout). */
    public static int textScale = 100;
    /** The phone held sideways. */
    public static boolean landscape = false;
    /** Which hand holds it: 0 left, 1 both (in the middle), 2 right. */
    public static int hand = 1;
    /** Snake's best score. */
    public static int snakeBest = 0;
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
            clock24 = Boolean.parseBoolean(p.getProperty("clock24", "false"));
            dark = Boolean.parseBoolean(p.getProperty("dark", "true"));
            accent = clamp(parse(p.getProperty("accent"), 0), 0, Theme.ACCENTS.length - 1);
            wallpaper = clamp(parse(p.getProperty("wallpaper"), 0), 0, Theme.WALLPAPERS.length - 1);
            customWallpaper = Boolean.parseBoolean(p.getProperty("customWallpaper", "false"));
            wallpaperFile = p.getProperty("wallpaperFile", "");
            wallpaperPhotos = p.getProperty("wallpaperPhotos", wallpaperFile);   // 1.27 kept just one
            brightness = clamp(parse(p.getProperty("brightness"), 100), 30, 100);
            landscape = Boolean.parseBoolean(p.getProperty("landscape", "false"));
            hand = clamp(parse(p.getProperty("hand"), 1), 0, 2);
            snakeBest = Math.max(0, parse(p.getProperty("snakeBest"), 0));
            int oldZoom = parse(p.getProperty("zoom"), 1);   // 1.1.0 had three zoom steps
            int fromOld = oldZoom == 2 ? 85 : 100;
            appOrder = p.getProperty("appOrder", appOrder);
            textScale = clamp(parse(p.getProperty("textScale"), fromOld), 50, 100);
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
        p.setProperty("clock24", String.valueOf(clock24));
        p.setProperty("dark", String.valueOf(dark));
        p.setProperty("accent", String.valueOf(accent));
        p.setProperty("wallpaper", String.valueOf(wallpaper));
        p.setProperty("customWallpaper", String.valueOf(customWallpaper));
        p.setProperty("wallpaperFile", wallpaperFile);
        p.setProperty("wallpaperPhotos", wallpaperPhotos);
        p.setProperty("brightness", String.valueOf(brightness));
        p.setProperty("landscape", String.valueOf(landscape));
        p.setProperty("hand", String.valueOf(hand));
        p.setProperty("snakeBest", String.valueOf(snakeBest));
        p.setProperty("textScale", String.valueOf(textScale));
        p.setProperty("appOrder", appOrder);
        try (Writer w = Files.newBufferedWriter(file())) {
            p.store(w, "p01t3r's Phone");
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
