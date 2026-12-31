package dev.p01t3rphone;

import dev.p01t3rphone.EssentialBridge.Chat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Shown each time the phone comes out (if turned on): clock, date and new messages. Click to unlock. */
final class LockScreen {
    static boolean locked;

    private LockScreen() {
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        Theme.Wallpaper wp = Theme.wallpaper();
        int ink = wp.light() ? 0xFF15151A : 0xFFFFFFFF;
        Theme.paintWallpaper(c, W, H, false);
        c.hit(0, 0, W, H, p -> unlock());
        PhoneUI.statusBar(c, ink);
        c.tinted(Tex.LOCK, Math.round(W / 2F - 8), 10, 16, 16, ink, 2);   // padlock
        String d = PhoneUI.fit(c, LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)), W - 6);
        c.text(d, Math.round((W - c.width(d)) / 2F), 28, ink);
        String t = PhoneUI.clock();
        int big = c.width(t) * 3 <= W - 6 ? 3 : 2;
        c.text(Component.literal(t).getVisualOrderText(), Math.round((W - c.width(t) * big) / 2F), 39, ink, big);

        // notifications, each until its app is opened: chats with something new, then the rest, newest first
        float y = 39 + 8 * big + 10;
        int shown = 0, more = 0;
        for (Chat ch : EssentialBridge.chats) {
            if (!Banners.onLock(ch)) continue;
            if (y + 24 > H - 25 || shown >= 4) {
                more++;
                continue;
            }
            c.round(4, y, W - 4, y + 22, 2, 0xFF2C2C32, 2);
            c.face(People.skin(ch.face()), 7, y + 3, 16, 3);
            c.text(PhoneUI.fit(c, ch.title(), W - 34), 27, y + 3, 0xFFFFFFFF);
            Emoji.drawFit(c, ch.preview(), 27, y + 12, W - 34, 0xFFB4B4BA);
            c.hit(4, y, W - 4, y + 22, p -> {
                unlock();
                PhoneUI.openChat(ch);
            });
            y += 25;
            shown++;
        }
        for (Banners.LockItem n : Banners.lockScreen()) {   // other notifications (joins, the timer)
            if (y + 24 > H - 25) {
                more++;
                continue;
            }
            c.round(4, y, W - 4, y + 22, 2, 0xFF2C2C32, 2);
            float tx = 8;
            if (n.face() != null) {
                c.face(People.skin(n.face()), 7, y + 3, 16, 3);
                tx = 27;
            }
            String when = PhoneUI.fit(c, ago(n.when()), 30);
            c.text(when, W - 7 - c.width(when), y + 3, 0xFF8E8E96);
            c.text(PhoneUI.fit(c, n.title(), W - 12 - tx - c.width(when)), tx, y + 3, 0xFFFFFFFF);
            Emoji.drawFit(c, n.text(), tx, y + 12, W - 6 - tx, 0xFFB4B4BA);
            c.hit(4, y, W - 4, y + 22, p -> {
                unlock();
                PhoneUI.open(n.app());
            });
            y += 25;
        }
        if (more > 0) {
            String m = more + " more";
            c.text(m, Math.round((W - c.width(m)) / 2F), y, ink);
        }
        if (VoiceBridge.incoming != null) {
            String s = PhoneUI.fit(c, VoiceBridge.incoming.from() + " is calling", W - 10);
            c.round(4, y, W - 4, y + 14, 2, 0xFF1E7A3A, 2);
            c.text(s, Math.round((W - c.width(s)) / 2F), y + 3, 0xFFFFFFFF);
            c.hit(4, y, W - 4, y + 14, p -> {
                unlock();
                PhoneUI.open(PhoneUI.Page.CALLS);
            });
        }
        String hint = PhoneUI.fit(c, "Click to unlock", W - 6);
        c.text(hint, Math.round((W - c.width(hint)) / 2F), H - 11, ink);
    }

    private static String ago(long when) {
        long m = (System.currentTimeMillis() - when) / 60000;
        return m < 1 ? "now" : m < 60 ? m + "m" : (m / 60) + "h";
    }

    static void lock() {
        if (locked) return;
        locked = true;
        PhoneUI.clickSound();
        PhoneUI.unfocus();
    }

    static void unlock() {
        if (!locked) return;
        locked = false;
        PhoneUI.slideAway(PhoneUI.page, true);   // the lock screen slides up, uncovering the phone
        PhoneUI.clickSound();
    }
}
