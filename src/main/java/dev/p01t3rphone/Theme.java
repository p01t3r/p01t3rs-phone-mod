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
        return WALLPAPERS[Math.max(0, Math.min(WALLPAPERS.length - 1, PhoneConfig.wallpaper))];
    }
}
