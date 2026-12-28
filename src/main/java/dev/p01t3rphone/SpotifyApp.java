package dev.p01t3rphone;

import net.minecraft.util.Util;

/**
 * Spotify: controls the Spotify app on your computer. Opening this starts Spotify if it isn't running; once
 * it is, shows the cover, song and artist, a progress bar you can drag, and shuffle / back / play / forward /
 * repeat, plus a button that switches to the Spotify window.
 */
final class SpotifyApp {
    static final int GREEN = 0xFF1ED760;
    private static boolean launched;
    private static long openedAt;
    private static float seekTo = -1;   // dragging the progress bar (seconds)

    private SpotifyApp() {
    }

    static void reset() {
        launched = false;
        openedAt = Util.getMillis();
        seekTo = -1;
        SpotifyBridge.known = false;
        SpotifyBridge.wanted();
    }

    private static String time(double s) {
        int t = (int) Math.max(0, s);
        return t / 60 + ":" + String.format(java.util.Locale.ROOT, "%02d", t % 60);
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        SpotifyBridge.wanted();
        SpotifyBridge.State s = SpotifyBridge.state;
        float gh = Math.round(H * 0.55F);   // the background: a fade at the top, then flat (side by side, not on top of each other)
        c.gradient(0, 0, W, gh, 0xFF2A2A2A, 0xFF121212, 0);
        c.fill(0, gh, W, H, 0xFF121212, 0);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        c.text(PhoneUI.bold("Spotify"), 6, 17, 0xFFFFFFFF, 1);
        if (!SpotifyBridge.supported()) {
            centre(c, "Not available on this computer", H / 2F, 0xFFB3B3B3);
            return;
        }
        if (!SpotifyBridge.known) {
            centre(c, "Looking for Spotify...", H / 2F, 0xFFB3B3B3);
            return;
        }
        if (!s.running()) {   // not running: start it (once per visit), and say so
            if (!launched) {
                launched = true;
                SpotifyBridge.command("open");
            }
            boolean waiting = Util.getMillis() - openedAt < 20000;
            centre(c, waiting ? "Opening Spotify..." : "Spotify isn't running", H / 2F - 10, 0xFFB3B3B3);
            pill(c, W / 2F, H / 2F + 6, "Open Spotify", () -> SpotifyBridge.command("open"));
            return;
        }
        if (!s.track()) {
            centre(c, "Nothing playing", H / 2F - 10, 0xFFB3B3B3);
            pill(c, W / 2F, H / 2F + 6, "Go to Spotify", () -> SpotifyBridge.command("focus"));
            return;
        }
        boolean land = W > H;
        float top = 33;
        // the cover
        float art = land ? Math.min(H - top - 8, W * 0.42F) : Math.min(W - 24, (H - top) * 0.46F);
        float ax = land ? 8 : (W - art) / 2, ay = land ? top + (H - top - art) / 2 - 2 : top + 2;
        if (SpotifyBridge.hasArt) {
            c.exact(true);
            c.image(SpotifyBridge.ART, ax, ay, art, art, 1);
            c.exact(false);
        } else {
            c.image(noteCover(), ax, ay, art, art, 1);   // no cover: your placeholder, the note in the phone's accent colour
        }
        // the text and controls: under the cover, or beside it
        float x0 = land ? ax + art + 10 : 10, x1 = W - 10, y = land ? ay + 2 : ay + art + 8;
        c.text(PhoneUI.bold(PhoneUI.fit(c, s.title(), x1 - x0)), x0, y, 0xFFFFFFFF, 1);
        y += 10;
        c.text(PhoneUI.fit(c, s.artist(), x1 - x0), x0, y, 0xFFB3B3B3);
        y += land ? 14 : 15;
        // progress bar (drag to seek)
        double now = seekTo >= 0 ? seekTo : s.now();
        float k = s.dur() > 0 ? (float) (now / s.dur()) : 0;
        float by = y + 2;
        c.round(x0, by, x1, by + 2, 1, 0xFF4D4D4D, 2);
        boolean barHot = PhoneUI.hover(x0 - 2, by - 4, x1 + 2, by + 6) || seekTo >= 0;
        c.round(x0, by, x0 + (x1 - x0) * k, by + 2, 1, barHot ? GREEN : 0xFFFFFFFF, 3);
        if (barHot) c.round(x0 + (x1 - x0) * k - 2.5F, by - 1.5F, x0 + (x1 - x0) * k + 2.5F, by + 3.5F, 2, 0xFFFFFFFF, 4);
        final float bx0 = x0, bx1 = x1;
        c.gesture(x0 - 3, by - 5, x1 + 3, by + 7, new Canvas.Gesture() {
            @Override
            public void press(float[] p) {
                seekTo = at(p[0]);
            }

            @Override
            public void move(float[] p) {
                seekTo = at(p[0]);
            }

            @Override
            public void release(float[] p) {
                SpotifyBridge.command("seek " + Math.round(at(p[0])));
                seekTo = -1;
            }

            private float at(float px) {
                return (float) (Math.max(0, Math.min(1, (px - bx0) / (bx1 - bx0))) * SpotifyBridge.state.dur());
            }
        });
        String t0 = time(now), t1 = time(s.dur());
        c.text(t0, x0, by + 5, 0xFFB3B3B3);
        c.text(t1, x1 - c.width(t1), by + 5, 0xFFB3B3B3);
        y = Math.round(by + (land ? 18 : 20));
        // shuffle, back, play/pause, forward, repeat
        float cx = Math.round((x0 + x1) / 2), gap = Math.round(Math.min(22, (x1 - x0) / 5));
        icon(c, cx - gap * 2, y, Tex.SP_SHUFFLE, s.shuffle() ? GREEN : 0xFFB3B3B3, s.shuffle(), () -> SpotifyBridge.command("shuffle"));
        icon(c, cx - gap, y, Tex.SP_PREV, 0xFFFFFFFF, false, () -> SpotifyBridge.command("prev"));
        // play / pause: a white circle
        boolean ph = PhoneUI.hover(cx - 8, y - 8, cx + 8, y + 8);
        int grow = ph ? 9 : 8;   // hovering: one pixel bigger on every side
        c.round(cx - grow, y - grow, cx + grow, y + grow, 2, 0xFFFFFFFF, 3);
        c.tinted(s.playing() ? Tex.SP_PAUSE : Tex.SP_PLAY, cx - 4, y - 4, 8, 8, 0xFF121212, 4);
        c.hit(cx - 9, y - 9, cx + 9, y + 9, p -> {
            SpotifyBridge.command("play");
            SpotifyBridge.state = withPlaying(SpotifyBridge.state);   // flip the button straight away
        });
        icon(c, cx + gap, y, Tex.SP_NEXT, 0xFFFFFFFF, false, () -> SpotifyBridge.command("next"));
        icon(c, cx + gap * 2, y, s.repeat() == 2 ? Tex.SP_REPEAT_ONE : Tex.SP_REPEAT, s.repeat() > 0 ? GREEN : 0xFFB3B3B3, s.repeat() > 0,
                () -> SpotifyBridge.command("repeat"));
        // go to the Spotify window
        float oy = land ? Math.min(H - 14, y + 16) : Math.min(H - 14, y + 18);
        pill(c, cx, oy, "Open in Spotify", () -> SpotifyBridge.command("focus"));
    }

    private static final net.minecraft.resources.Identifier NOTE_COVER = net.minecraft.resources.Identifier.fromNamespaceAndPath(Phone.ID, "spotify_note_cover");
    private static Platform.Dyn noteTex;
    private static int noteAccent;

    /** Your sp_note with the note's pixels (sp_note_accent) painted in the accent colour, made into one picture. */
    private static net.minecraft.resources.Identifier noteCover() {
        if (noteTex != null && noteAccent == Theme.accent) return NOTE_COVER;
        try {
            var rm = net.minecraft.client.Minecraft.getInstance().getResourceManager();
            java.awt.image.BufferedImage base, mask;
            try (var in = rm.getResource(Tex.SP_NOTE).orElseThrow().open()) {
                base = javax.imageio.ImageIO.read(in);
            }
            try (var in = rm.getResource(Tex.SP_NOTE_ACCENT).orElseThrow().open()) {
                mask = javax.imageio.ImageIO.read(in);
            }
            int w = base.getWidth(), h = base.getHeight();
            if (noteTex == null || noteTex.getPixels().getWidth() != w) {
                if (noteTex != null) Platform.P.release(NOTE_COVER, noteTex);
                noteTex = Platform.P.dynamic(NOTE_COVER, "p01t3rphone spotify note", new com.mojang.blaze3d.platform.NativeImage(w, h, false), Platform.Filter.DEFAULT);
            }
            var img = noteTex.getPixels();
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++) {
                    int b = base.getRGB(x, y), m = x < mask.getWidth() && y < mask.getHeight() ? mask.getRGB(x, y) : 0;
                    img.setPixel(x, y, (m >>> 24) > 0 ? 0xFF000000 | Theme.accent : b);
                }
            noteTex.upload();
            noteAccent = Theme.accent;
        } catch (Exception e) {
            return Tex.SP_NOTE;
        }
        return NOTE_COVER;
    }

    private static SpotifyBridge.State withPlaying(SpotifyBridge.State s) {
        return new SpotifyBridge.State(s.running(), s.track(), s.title(), s.artist(), s.album(), s.now(), s.dur(), !s.playing(),
                s.shuffle(), s.repeat(), Util.getMillis());
    }

    private static void icon(Canvas c, float x, float y, net.minecraft.resources.Identifier tex, int color, boolean dot, Runnable action) {
        boolean hot = PhoneUI.hover(x - 7, y - 7, x + 7, y + 7);
        c.tinted(tex, x - 4, y - 4, 8, 8, hot && !dot ? 0xFFFFFFFF : color, 3);
        if (dot) c.fill(x - 0.5F, y + 6, x + 0.5F, y + 7, GREEN, 3);   // on: a little dot under it, like Spotify
        c.hit(x - 7, y - 7, x + 7, y + 7, p -> action.run());
    }

    private static void pill(Canvas c, float cx, float y, String label, Runnable action) {
        float w = c.width(label) + 14;
        boolean hot = PhoneUI.hover(cx - w / 2, y, cx + w / 2, y + 12);
        c.round(cx - w / 2, y, cx + w / 2, y + 12, 2, hot ? 0xFF3EE878 : GREEN, 3);
        c.text(label, cx - c.width(label) / 2F, y + 2, 0xFF121212);
        c.hit(cx - w / 2, y, cx + w / 2, y + 12, p -> action.run());
    }

    private static void centre(Canvas c, String s, float y, int color) {
        String t = PhoneUI.fit(c, s, PhoneUI.W - 10);
        c.text(t, (PhoneUI.W - c.width(t)) / 2F, y, color);
    }
}
