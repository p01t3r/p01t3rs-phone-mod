package dev.p01t3rphone;

import net.minecraft.util.Util;

/**
 * Control Centre: tap or pull down the status bar. Silent, rotate, dark mode and lock, then brightness and volume
 * sliders. Tap outside it (or the home button) to put it away. Also the volume level that shows by the side
 * buttons when they're pressed.
 */
final class ControlCentre {
    private static final float MS = 220;
    private static boolean open;
    private static long at;            // when it last started opening or closing
    private static float pull = -1;    // 0..1 while being pulled down by hand
    private static long volumeAt;

    private ControlCentre() {
    }

    static boolean isOpen() {
        return open || pull >= 0;
    }

    static void close() {
        pull = -1;
        if (!open) return;
        open = false;
        at = Util.getMillis();
    }

    private static void show(float from) {
        open = true;
        at = Util.getMillis() - (long) (from * MS);   // carry on from where the pull got to
    }

    private static float ease(float t) {
        return 1 - (float) Math.pow(1 - Math.max(0, Math.min(1, t)), 3);
    }

    /** The side buttons: phone volume up or down a step. */
    static void volumeStep(int dir) {
        PhoneConfig.volume = Math.max(0, Math.min(100, PhoneConfig.volume + dir * 10));
        PhoneUI.settingsChanged();
        PhoneUI.saveIfChanged();
        volumeAt = Util.getMillis();
        BrowserApp.volumeChanged();
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        long now = Util.getMillis();
        c.noClip();
        float t = pull >= 0 ? pull : open ? ease((now - at) / MS) : 1 - ease((now - at) / MS);
        if (t <= 0.001F) {
            volumeLevel(c, W, H, now);
            if (PhoneUI.page == PhoneUI.Page.CRAFTMINE) return;   // the whole screen is the game there
            // the status bar: tap it, or pull it down
            c.gesture(0, 0, W, PhoneUI.STATUS_H, new Canvas.Gesture() {
                float y0;

                @Override
                public void press(float[] p) {
                    y0 = p[1];
                    pull = 0;
                }

                @Override
                public void move(float[] p) {
                    pull = Math.max(0, Math.min(1, (p[1] - y0) / 70F));
                }

                @Override
                public void release(float[] p) {
                    float got = pull;
                    pull = -1;
                    if (got < 0) return;   // put away meanwhile
                    if (got < 0.02F || got > 0.25F) {   // a tap, or pulled far enough
                        PhoneUI.clickSound();
                        show(got);
                    } else {
                        open = false;
                        at = Util.getMillis() - (long) ((1 - got) * MS);
                    }
                }
            });
            return;
        }
        // a solid dark background once open (see-through, the apps behind came out patchy: some drawn under it,
        // some hidden by it), fading in as it comes down
        int alpha = Math.round(0xFF * t);
        c.fill(0, 0, W, H, alpha << 24 | 0x0E0E10, 10);
        // anywhere outside the controls: put it away
        if (pull < 0) c.hit(0, 0, W, H, p -> close());
        float panelH = 110, top = 16 - (1 - t) * panelH;   // slides down from above the screen
        tiles(c, W, top);
        float y = top + tileSize(W) + 14;
        y = slider(c, W, y, true, PhoneConfig.brightness, 30, v -> PhoneConfig.brightness = v) + 6;
        slider(c, W, y, false, PhoneConfig.volume, 0, v -> {
            PhoneConfig.volume = v;
            BrowserApp.volumeChanged();
        });
    }

    private static float tileSize(int W) {
        return Math.min(28, (W - 40) / 4F);
    }

    private static void tiles(Canvas c, int W, float y) {
        float s = tileSize(W), gap = (W - 4 * s) / 5;
        String[] labels = {"Silent", "Rotate", "Dark", "Lock"};
        boolean[] on = {PhoneConfig.silent, PhoneConfig.landscape, PhoneConfig.dark, false};
        for (int i = 0; i < 4; i++) {
            float x = gap + i * (s + gap);
            boolean hot = PhoneUI.hover(x, y, x + s, y + s);
            int bg = on[i] ? Theme.accent : hot ? 0xFF4A4A52 : 0xFF3A3A40;
            c.round(x, y, x + s, y + s, 4, bg, 11);
            int ink = on[i] ? Theme.onAccent : 0xFFFFFFFF;
            float cx = x + s / 2, cy = y + s / 2;
            switch (i) {
                case 0 -> c.tinted(Tex.NOTIFICATION, cx - 4, cy - 4, 8, 8, ink, 12);
                case 1 -> c.tinted(Tex.CC_ROTATE, cx - 4, cy - 4, 8, 8, ink, 12);
                case 2 -> c.image(PhoneConfig.dark ? Tex.CC_DARK : Tex.CC_LIGHT, cx - 4, cy - 4, 8, 8, 12);   // its own colours
                default -> c.tinted(Tex.LOCK, cx - 4, cy - 4, 8, 8, ink, 12);
            }
            c.text(labels[i], cx - c.width(labels[i]) / 2F, y + s + 3, 0xFFDDDDDD);
            int which = i;
            c.hit(x, y, x + s, y + s, p -> {
                PhoneUI.clickSound();
                switch (which) {
                    case 0 -> PhoneConfig.silent = !PhoneConfig.silent;
                    case 1 -> PhoneConfig.landscape = !PhoneConfig.landscape;
                    case 2 -> PhoneConfig.dark = !PhoneConfig.dark;
                    default -> {
                        open = false;
                        at = 0;
                        LockScreen.lock();
                    }
                }
                PhoneUI.settingsChanged();
            });
        }
    }

    /** A wide slider in a rounded box: brightness (sun) or volume (speaker). */
    private static float slider(Canvas c, int W, float y, boolean sun, int value, int min, java.util.function.IntConsumer set) {
        float x0 = 6, x1 = W - 6, h = 20;
        c.round(x0, y, x1, y + h, 4, 0xFF3A3A40, 11);
        float ix = x0 + 5, cy = y + h / 2;
        if (sun) c.tinted(Tex.BRIGHTNESS, ix, cy - 4, 8, 8, 0xFFFFFFFF, 12);
        else c.tinted(Tex.VOLUME, ix, cy - 4, 8, 8, 0xFFFFFFFF, 12);
        float t0 = x0 + 18, t1 = x1 - 6;
        float f = (value - min) / (float) (100 - min);
        c.round(t0, cy - 2, t1, cy + 2, 2, 0xFF5A5A62, 12);
        c.round(t0, cy - 2, Math.max(t0 + 2, t0 + (t1 - t0) * f), cy + 2, 2, 0xFFFFFFFF, 13);
        c.drag(x0, y, x1, y + h, p -> {
            float k = Math.max(0, Math.min(1, (p[0] - t0) / (t1 - t0)));
            set.accept(Math.round(min + k * (100 - min)));
            PhoneUI.settingsChanged();
        });
        return y + h;
    }

    /** The level by the side buttons for a moment after they're pressed. */
    private static void volumeLevel(Canvas c, int W, int H, long now) {
        long t = now - volumeAt;
        if (volumeAt == 0 || t > 1500) return;
        float x0 = 4, x1 = 10, y0 = Math.round(H * 0.25F), y1 = y0 + 50;
        c.round(x0, y0, x1, y1, 3, 0xCC2C2C30, 12);
        float f = PhoneConfig.volume / 100F;
        if (f > 0) c.round(x0, y1 - (y1 - y0) * f, x1, y1, 3, 0xFFFFFFFF, 13);
        c.tinted(Tex.VOLUME, x0 - 1, y1 + 3, 8, 8, 0xFFFFFFFF, 13);
    }
}
