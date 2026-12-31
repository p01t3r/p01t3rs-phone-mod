package dev.p01t3rphone;

/** Colours for the phone screen, from the phone's own settings (appearance, accent, wallpaper). */
public final class Theme {
    public record Accent(String name, int color, int bubble) {
    }

    public record Wallpaper(String name, int top, int bottom, boolean light) {
    }

    public static final Accent[] ACCENTS = {
            new Accent("Maroon", 0xFF9C1D35, 0xFF7A1427),
            new Accent("Red", 0xFFE0333F, 0xFFB82733),
            new Accent("Orange", 0xFFEB7A1E, 0xFFC26214),
            new Accent("Yellow", 0xFFE3B21C, 0xFFB08812),
            new Accent("Green", 0xFF32AE55, 0xFF268A43),
            new Accent("Teal", 0xFF1BA8A1, 0xFF158680),
            new Accent("Blue", 0xFF3080EA, 0xFF2463BD),
            new Accent("Purple", 0xFF8D52D8, 0xFF7240B5),
            new Accent("Pink", 0xFFDA4C9E, 0xFFB43C82),
            new Accent("Graphite", 0xFF74747E, 0xFF56565E)};

    public static final Wallpaper[] WALLPAPERS = {
            new Wallpaper("Maroon", 0xFF5A1020, 0xFF121215, false),
            new Wallpaper("Midnight", 0xFF1B2A4A, 0xFF0B0E16, false),
            new Wallpaper("Forest", 0xFF1E4D2B, 0xFF0B140E, false),
            new Wallpaper("Sunset", 0xFFD9541E, 0xFF4A1450, false),
            new Wallpaper("Lavender", 0xFF6D3FC9, 0xFF1C1440, false),
            new Wallpaper("Ocean", 0xFF0E6E8C, 0xFF08202E, false),
            new Wallpaper("Graphite", 0xFF3A3A40, 0xFF0E0E10, false),
            new Wallpaper("Cloud", 0xFFE3ECF6, 0xFFA3B6CC, true)};

    static int bg, grouped, section, card, hover, line, field, txt, mut, fnt, accent, bubble, onAccent;

    private Theme() {
    }

    /** Re-read the settings; cheap, called once per drawn frame. */
    static void update() {
        Accent a = ACCENTS[Math.max(0, Math.min(ACCENTS.length - 1, PhoneConfig.accent))];
        accent = a.color();
        bubble = a.bubble();
        onAccent = 0xFFFFFFFF;
        if (PhoneConfig.dark) {
            bg = 0xFF151517;
            grouped = 0xFF0E0E10;
            section = 0xFF1F1F23;
            card = 0xFF2A2A30;
            hover = 0xFF29292F;
            line = 0xFF34343B;
            field = 0xFF101012;
            txt = 0xFFF1F1F1;
            mut = 0xFF8C8C94;
            fnt = 0xFF5A5A62;
        } else {
            bg = 0xFFFFFFFF;
            grouped = 0xFFF2F2F7;
            section = 0xFFFFFFFF;
            card = 0xFFE6E6EB;
            hover = 0xFFE9E9EE;
            line = 0xFFD6D6DB;
            field = 0xFFF2F2F7;
            txt = 0xFF111114;
            mut = 0xFF6E6E73;
            fnt = 0xFFAEAEB3;
        }
    }

    /** A darker shade, for pressed/hovered accents. */
    static int dark(int argb) {
        int r = ((argb >> 16) & 255) * 4 / 5, g = ((argb >> 8) & 255) * 4 / 5, b = (argb & 255) * 4 / 5;
        return (argb & 0xFF000000) | r << 16 | g << 8 | b;
    }

    static Wallpaper wallpaper() {
        Wallpaper wp = WALLPAPERS[Math.max(0, Math.min(WALLPAPERS.length - 1, PhoneConfig.wallpaper))];
        return customWallpaper() ? new Wallpaper("Photo", wp.top(), wp.bottom(), false) : wp;   // white text over a picture
    }

    public static boolean customWallpaper() {
        return PhoneConfig.customWallpaper && !PhoneConfig.wallpaperFile.isEmpty();
    }

    /** The wallpaper picture, or null (none chosen, still loading, or the file is gone). */
    static Images.Tex wallpaperImage() {
        return PhoneConfig.wallpaperFile.isEmpty() ? null : photo(PhoneConfig.wallpaperFile);
    }

    static Images.Tex photo(String path) {
        try {
            return Images.file(java.nio.file.Path.of(path), Images.VIEW);
        } catch (Exception e) {
            return null;
        }
    }

    /** Your wallpaper pictures, oldest first. */
    public static java.util.List<String> photos() {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String s : PhoneConfig.wallpaperPhotos.split("\\|")) if (!s.isBlank() && !out.contains(s)) out.add(s);
        if (!PhoneConfig.wallpaperFile.isEmpty() && !out.contains(PhoneConfig.wallpaperFile)) out.add(PhoneConfig.wallpaperFile);   // the one in use is always listed
        return out;
    }

    private static void savePhotos(java.util.List<String> list) {
        PhoneConfig.wallpaperPhotos = String.join("|", list);
        PhoneUI.settingsChanged();
        PhoneUI.saveIfChanged();
    }

    /** The one way a picture becomes a wallpaper (Photos, Photos' Wallpaper button, Paint): add it, use it. */
    static void setWallpaper(java.nio.file.Path file) {
        String path = file.toAbsolutePath().normalize().toString();
        java.util.List<String> list = photos();
        if (!list.contains(path)) list.add(path);
        PhoneConfig.wallpaperPhotos = String.join("|", list);
        useWallpaper(path);
    }

    /** Uses one of your wallpaper pictures (the tile in Settings, or Cloth Config). */
    static void useWallpaper(String path) {
        PhoneConfig.wallpaperFile = path;
        PhoneConfig.customWallpaper = true;
        PhoneUI.settingsChanged();
        PhoneUI.saveIfChanged();
    }

    /** Takes a picture off your wallpapers (the file itself stays in Photos). */
    static void removeWallpaper(String path) {
        java.util.List<String> list = photos();
        list.remove(path);
        PhoneConfig.wallpaperCrops.remove(path);
        if (path.equals(PhoneConfig.wallpaperFile)) {   // it was showing: back to the colour wallpaper
            PhoneConfig.wallpaperFile = "";
            PhoneConfig.customWallpaper = false;
        }
        savePhotos(list);
    }

    /** How a wallpaper picture is placed: zoom (1 = just covers the screen), and the middle of what shows (0..1). */
    static float[] crop(String path) {
        String v = PhoneConfig.wallpaperCrops.get(path);
        if (v != null) {
            try {
                String[] a = v.split(",");
                return new float[]{Float.parseFloat(a[0]), Float.parseFloat(a[1]), Float.parseFloat(a[2])};
            } catch (Exception ignored) {
            }
        }
        return new float[]{1, 0.5F, 0.5F};
    }

    static void setCrop(String path, float zoom, float cx, float cy) {
        if (Math.abs(zoom - 1) < 0.001F && Math.abs(cx - 0.5F) < 0.001F && Math.abs(cy - 0.5F) < 0.001F) PhoneConfig.wallpaperCrops.remove(path);
        else PhoneConfig.wallpaperCrops.put(path, zoom + "," + cx + "," + cy);
        PhoneUI.settingsChanged();
        PhoneUI.saveIfChanged();
    }

    /** The part of the picture that shows in a w x h box: u0, v0, u1, v1, with the middle kept inside the picture. */
    static float[] cropUV(Images.Tex t, float w, float h, float[] crop) {
        float ta = t.w() / (float) t.h(), ba = w / h;
        float ku = ta > ba ? ba / ta : 1, kv = ta > ba ? 1 : ta / ba;   // covering the box
        ku /= crop[0];
        kv /= crop[0];
        float cu = Math.max(ku / 2, Math.min(1 - ku / 2, crop[1])), cv = Math.max(kv / 2, Math.min(1 - kv / 2, crop[2]));
        return new float[]{cu - ku / 2, cv - kv / 2, cu + ku / 2, cv + kv / 2};
    }

    static void drawPlaced(Canvas c, Images.Tex t, float x0, float y0, float w, float h, float[] crop, int tint, int layer) {
        float[] uv = cropUV(t, w, h, crop);
        c.image(t.id(), x0, y0, x0 + w, y0 + h, uv[0], uv[1], uv[2], uv[3], tint, layer);
    }

    /** The part of the wallpaper picture that's on the screen (u0, v0, u1, v1). */
    static float[] wallpaperUV(Images.Tex t, float w, float h) {
        return cropUV(t, w, h, crop(PhoneConfig.wallpaperFile));
    }

    /** Fills the screen with the wallpaper; {@code dim} darkens it (behind a call). */
    static void paintWallpaper(Canvas c, float w, float h, boolean dim) {
        Wallpaper wp = wallpaper();
        Images.Tex t = customWallpaper() ? wallpaperImage() : null;
        // the colour wallpaper goes one step behind a picture (it shows through see-through parts); at the
        // same depth the two fought, and the colour could cover the picture
        c.gradient(0, 0, w, h, dim ? dark(wp.top()) : wp.top(), wp.bottom(), t != null ? -1 : 0);
        if (t != null) drawPlaced(c, t, 0, 0, w, h, crop(PhoneConfig.wallpaperFile), dim ? 0xFF7A7A7A : 0xFFD0D0D0, 0);   // a little darker, for white text
    }
}
