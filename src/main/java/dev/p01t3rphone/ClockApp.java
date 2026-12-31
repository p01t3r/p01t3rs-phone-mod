package dev.p01t3rphone;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Clock: the real time, the game's day and time (and how long until night or morning), a timer that rings even
 * with the phone put away, and a stopwatch with laps. Tabs at the bottom.
 */
final class ClockApp {
    private static int tab;   // 0 clock, 1 timer, 2 stopwatch
    // the stopwatch: time banked before the last start, when it started (running), and the laps (newest last)
    private static long swBanked, swStartAt;
    private static boolean swRunning;
    private static final java.util.List<Long> laps = new java.util.ArrayList<>();
    private static float lapScroll, lapMax;
    // the timer: how long it's set for, when it ends (running) or what's left (paused)
    private static long setMs = 5 * 60000, endAt, leftMs = -1;
    private static boolean running;
    private static long ringAt = -1;   // when it went off (rings a few times)
    private static int rings;

    private ClockApp() {
    }

    static void reset() {
    }

    private static long left() {
        if (running) return Math.max(0, endAt - Util.getMillis());
        return leftMs >= 0 ? leftMs : setMs;
    }

    /** Each tick (Clock installed): the timer going off. */
    static void tick(Minecraft mc) {
        long now = Util.getMillis();
        if (running && now >= endAt) {
            running = false;
            leftMs = -1;
            ringAt = now;
            rings = 0;
            Banners.alert(PhoneUI.Page.CLOCK, null, "Timer", "Time's up");
        }
        // ring: a bell every 0.6 s, eight times (or until stopped)
        if (ringAt >= 0 && rings < 8 && now - ringAt >= rings * 600L) {
            rings++;
            Sfx.play("block.note_block.bell", rings % 2 == 0 ? 1.0F : 1.26F, 1.0F);
        }
        if (rings >= 8) ringAt = -1;
    }

    private static String mmss(long ms) {
        long s = (ms + 999) / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold(new String[]{"Clock", "Timer", "Stopwatch"}[tab]), 6, 17, Theme.txt, 1);
        c.fill(0, 30, W, 31, Theme.line, 1);
        float tabs = H - 16;
        if (tab == 1) timer(c, W, tabs);
        else if (tab == 2) stopwatch(c, W, tabs);
        else clock(c, W, tabs);
        // the tabs
        c.fill(0, tabs, W, tabs + 1, Theme.line, 1);
        String[] names = {"Clock", "Timer", "Stopwatch"};
        if (c.width("ClockTimerStopwatch") + 12 > W) names[2] = "Watch";   // a narrow phone
        for (int i = 0; i < 3; i++) {
            float x0 = i * W / 3F, x1 = (i + 1) * W / 3F;
            boolean on = i == tab, hot = PhoneUI.hover(x0, tabs, x1, H);
            int col = on ? Theme.accent : hot ? Theme.txt : Theme.mut;
            c.text(names[i], Math.round((x0 + x1) / 2F - c.width(names[i]) / 2F), tabs + 4, col);
            final int t = i;
            c.hit(x0, tabs, x1, H, p -> tab = t);
        }
    }

    private static void big(Canvas c, String s, float y, int color, float k) {
        big(c, s, 0, PhoneUI.W, y, color, k);
    }

    /** Text k times the size, centred between x0 and x1. */
    private static void big(Canvas c, String s, float x0, float x1, float y, int color, float k) {
        c.text(Component.literal(s).getVisualOrderText(), Math.round((x0 + x1 - c.width(s) * k) / 2F), y, color, k);
    }

    private static void clock(Canvas c, int W, float bottom) {
        LocalDateTime now = LocalDateTime.now();
        boolean wide = W > PhoneUI.H;
        float half = wide ? W / 2F : W;   // sideways: the time on the left, the game's on the right
        String time = now.format(DateTimeFormatter.ofPattern(PhoneConfig.clock24 ? "HH:mm" : "h:mm", Locale.ROOT));
        float y = wide ? 42 : 40;
        big(c, time, 0, half, y, Theme.txt, 3);
        y += 28;
        String date = PhoneUI.fit(c, now.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)), half - 10);
        c.text(date, Math.round((half - c.width(date)) / 2F), y, Theme.mut);
        y = wide ? 38 : y + 16;
        float x0 = wide ? half + 2 : 4, x1 = W - 4;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || y + 34 > bottom) return;
        long t = mc.level.getOverworldClockTime();
        long day = t / 24000 + 1, tod = Math.floorMod(t, 24000L);
        int h = (int) ((tod / 1000 + 6) % 24), m = (int) (tod % 1000 * 60 / 1000);
        String game = PhoneConfig.clock24 ? String.format(Locale.ROOT, "%02d:%02d", h, m)
                : String.format(Locale.ROOT, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "am" : "pm");
        float room = x1 - x0 - 10;
        c.round(x0, y, x1, y + 34, 2, Theme.card, 1);
        c.text(PhoneUI.fit(c, "In game · Day " + day, room), x0 + 5, y + 4, Theme.mut);
        c.text(PhoneUI.bold(game), x0 + 5, y + 14, Theme.txt, 1);
        // night falls at 13000, morning at 23000 (20 ticks a second)
        boolean night = tod >= 13000 && tod < 23000;
        long until = night ? 23000 - tod : Math.floorMod(13000 - tod, 24000L);
        long secs = until / 20;
        String next = (night ? "Morning in " : "Night in ") + (secs >= 60 ? secs / 60 + "m" : secs + "s");
        c.text(PhoneUI.fit(c, next, room), x0 + 5, y + 24, night ? 0xFF8FA8FF : 0xFFFFB13D);
    }

    private static void timer(Canvas c, int W, float bottom) {
        long left = left();
        boolean ringing = ringAt >= 0;
        float y = 38;
        // the ring: how much is left
        float cx = W / 2F, r = Math.min(W - 24, bottom - y - 60) / 2F, cy = y + r;
        if (r > 10) {
            float frac = setMs <= 0 ? 0 : Math.min(1, left / (float) setMs);
            int n = Math.max(60, (int) (r * 6.3F));
            for (int i = 0; i < n; i++) {
                double a = i * Math.PI * 2 / n;
                float x = Math.round(cx + Math.sin(a) * r), yy = Math.round(cy - Math.cos(a) * r);
                boolean lit = i / (float) n < frac || (!running && leftMs < 0);
                c.fill(x - 0.5F, yy - 0.5F, x + 1, yy + 1, lit ? Theme.accent : Theme.line, 2);
            }
            String s = ringing && (Util.getMillis() / 300) % 2 == 0 ? "" : mmss(ringing ? 0 : left);
            float k = c.width("00:00") * 2 < r * 1.6F ? 2 : 1;
            if (!s.isEmpty()) big(c, s, cy - 4 * k, ringing ? Theme.accent : Theme.txt, k);
            y = cy + r + 6;
        } else {
            String s = ringing && (Util.getMillis() / 300) % 2 == 0 ? "" : mmss(ringing ? 0 : left);
            if (!s.isEmpty()) big(c, s, y, ringing ? Theme.accent : Theme.txt, 2);
            y += 18;
        }
        // set it (when it's not going): -1m +1m -10s +10s, and some quick choices
        boolean idle = !running && leftMs < 0 && !ringing;
        if (idle && y + 14 < bottom) {
            String[] adj = {"-1m", "+1m", "-10s", "+10s"};
            long[] by = {-60000, 60000, -10000, 10000};
            float bw = (W - 8 - 3 * 3) / 4F;
            for (int i = 0; i < 4; i++) {
                float x0 = Math.round(4 + i * (bw + 3)), x1 = Math.round(x0 + bw);
                boolean hot = PhoneUI.hover(x0, y, x1, y + 12);
                c.round(x0, y, x1, y + 12, 2, hot ? Theme.hover : Theme.card, 1);
                c.text(adj[i], Math.round((x0 + x1) / 2F - c.width(adj[i]) / 2F), y + 2, Theme.txt);
                final long d = by[i];
                c.hit(x0, y, x1, y + 12, p -> setMs = Math.max(10000, Math.min(24 * 3600000L, setMs + d)));
            }
            y += 15;
            int[] quick = {1, 3, 5, 10, 15, 30};
            float qw = (W - 8 - 5 * 2) / 6F;
            if (y + 12 < bottom - 16) {
                for (int i = 0; i < 6; i++) {
                    float x0 = Math.round(4 + i * (qw + 2)), x1 = Math.round(x0 + qw);
                    String q = quick[i] + "m";
                    boolean on = setMs == quick[i] * 60000L, hot = PhoneUI.hover(x0, y, x1, y + 12);
                    c.round(x0, y, x1, y + 12, 2, on ? Canvas.lerp(Theme.card, Theme.accent, 0.35F) : hot ? Theme.hover : Theme.card, 1);
                    c.text(q, Math.round((x0 + x1) / 2F - c.width(q) / 2F), y + 2, Theme.txt);
                    final long ms = quick[i] * 60000L;
                    c.hit(x0, y, x1, y + 12, p -> setMs = ms);
                }
                y += 15;
            }
        }
        // start / pause / resume, and cancel (or stop when it's ringing)
        float by0 = Math.max(y, bottom - 16), by1 = by0 + 13;
        if (by1 > bottom) return;
        if (ringing) {
            button(c, 4, by0, W - 4, by1, "Stop", Theme.accent, () -> ringAt = -1);
            return;
        }
        float mid = W / 2F;
        boolean started = running || leftMs >= 0;
        button(c, 4, by0, mid - 2, by1, "Cancel", started ? Theme.card : Theme.line, () -> {
            running = false;
            leftMs = -1;
        });
        String go = running ? "Pause" : leftMs >= 0 ? "Resume" : "Start";
        button(c, mid + 2, by0, W - 4, by1, go, running ? 0xFFFFB13D : 0xFF5BD46A, () -> {
            long now = Util.getMillis();
            if (running) {
                leftMs = Math.max(0, endAt - now);
                running = false;
            } else {
                endAt = now + (leftMs >= 0 ? leftMs : setMs);
                leftMs = -1;
                running = true;
            }
        });
    }

    // ------------------------------------------------------------------ stopwatch

    private static long swNow() {
        return swBanked + (swRunning ? Util.getMillis() - swStartAt : 0);
    }

    /** 01:23.45 (and hours when it gets that far). */
    private static String hund(long ms) {
        long cs = ms / 10, s = cs / 100;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d.%02d", s / 3600, s / 60 % 60, s % 60, cs % 100)
                : String.format(Locale.ROOT, "%02d:%02d.%02d", s / 60, s % 60, cs % 100);
    }

    static void scroll(double amount) {
        if (tab == 2) lapScroll = Math.max(0, Math.min(lapMax, lapScroll - (float) amount * 11));
    }

    private static void stopwatch(Canvas c, int W, float bottom) {
        long t = swNow();
        String s = hund(t);
        boolean wide = W > PhoneUI.H;   // sideways: the time and buttons on the left, the laps on the right
        float ax1 = wide ? Math.round(W / 2F) : W, k = 2;
        big(c, s, 0, ax1, wide ? 44 : 40, Theme.txt, k);
        float by0 = (wide ? 44 : 40) + 8 * k + 8, by1 = by0 + 13, mid = Math.round(ax1 / 2F);
        // left: Lap while running, Reset when stopped; right: Start / Stop
        boolean started = swRunning || swBanked > 0;
        if (swRunning) button(c, 4, by0, mid - 2, by1, "Lap", Theme.card, () -> laps.add(swNow()));
        else button(c, 4, by0, mid - 2, by1, "Reset", started ? Theme.card : Theme.line, started ? () -> {
            swBanked = 0;
            laps.clear();
            lapScroll = 0;
        } : null);
        button(c, mid + 2, by0, ax1 - 4, by1, swRunning ? "Stop" : started ? "Resume" : "Start", swRunning ? 0xFFE0333F : 0xFF5BD46A, () -> {
            long now = Util.getMillis();
            if (swRunning) swBanked += now - swStartAt;
            else swStartAt = now;
            swRunning = !swRunning;
        });
        // the laps, newest first (the one running now on top); fastest green, slowest red
        float top = wide ? 34 : by1 + 6, row = 11, lx0 = wide ? ax1 + 4 : 6, lx1 = W - 6;
        int n = laps.size();
        if (n == 0 && !swRunning) return;
        long[] split = new long[n];
        long fast = Long.MAX_VALUE, slow = -1;
        for (int i = 0; i < n; i++) {
            split[i] = laps.get(i) - (i == 0 ? 0 : laps.get(i - 1));
            fast = Math.min(fast, split[i]);
            slow = Math.max(slow, split[i]);
        }
        int rows = n + (started ? 1 : 0);
        lapMax = Math.max(0, rows * row - (bottom - top));
        lapScroll = Math.min(lapScroll, lapMax);
        c.clip(top, bottom);
        float y = top - Math.round(lapScroll);
        for (int r = 0; r < rows; r++, y += row) {
            if (y + row < top || y > bottom) continue;
            int i = n - r;   // r = 0 is the lap in progress
            long len = i == n ? t - (n == 0 ? 0 : laps.get(n - 1)) : split[i];
            int col = i == n || n < 2 ? Theme.txt : split[i] == fast ? 0xFF5BD46A : split[i] == slow ? 0xFFE0333F : Theme.txt;
            String name = "Lap " + (i + 1), v = hund(len);
            c.text(name, lx0, y + 1, col);
            c.text(v, lx1 - c.width(v), y + 1, col);
            c.fill(lx0, y + row - 1, lx1, y + row, Theme.line, 2);
        }
        c.noClip();
    }

    private static void button(Canvas c, float x0, float y0, float x1, float y1, String label, int bg, Runnable action) {
        x0 = Math.round(x0);
        x1 = Math.round(x1);
        boolean hot = action != null && PhoneUI.hover(x0, y0, x1, y1);
        c.round(x0, y0, x1, y1, 2, hot ? Theme.dark(bg) : bg, 1);
        int ink = action == null ? Theme.fnt : bg == Theme.card || bg == Theme.line ? Theme.txt : 0xFFFFFFFF;
        c.text(label, Math.round((x0 + x1) / 2F - c.width(label) / 2F), Math.round(y0 + (y1 - y0) / 2F - 4), ink);
        if (action != null) c.hit(x0, y0, x1, y1, p -> action.run());
    }
}
