package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Notifications: new messages, calls, players joining, the timer, and what the phone tells you after you do something
 * ("Copied", "Ping when ... joins"). On the game screen they slide in at the corner picked in Settings > Notifications
 * (top right by default); with the phone out they drop down from the top of its screen instead. Tap one there to
 * open its chat (or put it away).
 */
final class Banners {
    private record Banner(UUID face, Identifier icon, String title, String text, long channel, boolean quick, long at) {
        Banner at(long t) {
            return new Banner(face, icon, title, text, channel, quick, t);
        }

        int showMs() {
            return quick ? 2000 : SHOW_MS;
        }
    }

    /** Where they show on the game screen. */
    enum Corner {
        TOP_RIGHT("Top Right"), TOP_LEFT("Top Left"), TOP_MIDDLE("Top Middle"), BOTTOM_RIGHT("Bottom Right"), BOTTOM_LEFT("Bottom Left");

        final String label;

        Corner(String label) {
            this.label = label;
        }

        static Corner of(String name) {
            for (Corner c : values()) if (c.name().equals(name)) return c;
            return TOP_RIGHT;
        }
    }

    private static final Map<Long, Long> seen = new HashMap<>();   // newest message id per chat
    private static boolean primed;                                 // first chat list read: just remember, no banners
    private static final Deque<Banner> queue = new ArrayDeque<>();
    private static Banner showing;
    private static final int SHOW_MS = 4000, SLIDE_MS = 200;

    private Banners() {
    }

    /** A chat's newest message (called on every chat list refresh). Banners once per new message from someone else. */
    static void newMessage(long channel, long msgId, UUID sender, boolean group, String text, int unread) {
        Long prev = seen.get(channel);
        if (prev != null && msgId <= prev) return;
        seen.put(channel, msgId);
        if (sender != null && sender.equals(EssentialBridge.me)) {   // your own message (typed, or sent by an app): no notification
            waiting.remove(channel);
            return;
        }
        MineFinder.Tag mf = MineFinder.parse(text);
        if (mf != null && !mf.kind().equals("req")) return;   // MineFinder's behind-the-scenes messages: no banner
        if (mf != null) text = MineFinder.clean(text);
        if (!primed || (prev == null && unread <= 0)) return;   // loading old history, not a new message
        waiting.add(channel);
        if (PhoneConfig.silent) return;   // notifications off (the phone's top left button): no pop-up or sound (it's on the lock screen, as an unread chat)
        if (Phone.held() && PhoneUI.page == PhoneUI.Page.CHAT && PhoneUI.chatId == channel) return;   // you're looking at it
        Sfx.notify(1.0F);   // the chosen notification sound
        if (!PhoneConfig.banners) return;
        String title = sender == null ? "Message" : People.name(sender) + (group && Mentions.mentionsMe(text) ? " mentioned you" : "");
        if (group) {
            for (EssentialBridge.Chat c : EssentialBridge.chats) if (c.id() == channel) title = title + " \u00b7 " + c.title();
        }
        add(new Banner(sender, Tex.CHAT_APP, title, text, channel, false, 0));
    }

    /** After the first full read of the chat list. */
    static void primed() {
        primed = true;
    }

    static void call(String from, UUID face) {
        if (PhoneConfig.silent || !PhoneConfig.banners || Phone.held()) return;
        add(new Banner(face, Tex.PHONE_APP, from, "Incoming call", -1, false, 0));
    }

    /** Any other banner (a player joining, a timer going off): the caller checks whether it should show. */
    static void alert(PhoneUI.Page app, UUID face, String title, String text) {
        Banner b = new Banner(face, null, title, text, -1, false, 0);
        keep(app, face, title, text);
        if (!PhoneConfig.silent) add(b);   // notifications off: no pop-up
    }

    /** Joins, the timer...: on the lock screen until their app is opened. */
    private static final Deque<LockItem> lock = new ArrayDeque<>();
    private static final java.util.Set<Long> waiting = new java.util.HashSet<>();   // chats with a message since Chat was last open
    private static final Map<Long, Long> cleared = new HashMap<>();                 // each chat's newest message when Chat was last open

    record LockItem(PhoneUI.Page app, UUID face, String title, String text, long when) {
    }

    /** Puts one on the lock screen (without a pop-up), in place of an older one about the same thing. */
    static void keep(PhoneUI.Page app, UUID face, String title, String text) {
        lock.removeIf(i -> i.app == app && i.title.equals(title) && java.util.Objects.equals(i.face, face));
        lock.addFirst(new LockItem(app, face, title, text, System.currentTimeMillis()));
        while (lock.size() > 30) lock.removeLast();
    }

    static java.util.List<LockItem> lockScreen() {
        return java.util.List.copyOf(lock);
    }

    /** Whether a chat belongs on the lock screen: something new in it since Chat was last open. */
    static boolean onLock(EssentialBridge.Chat c) {
        return (c.unread() > 0 || waiting.contains(c.id())) && c.lastId() > cleared.getOrDefault(c.id(), -1L);
    }

    /** An app is on screen (every tick): its notifications leave the lock screen. */
    static void opened(PhoneUI.Page app) {
        lock.removeIf(i -> i.app == app);
        if (app != PhoneUI.Page.LIST && app != PhoneUI.Page.CHAT) return;
        waiting.clear();
        for (EssentialBridge.Chat c : EssentialBridge.chats) cleared.put(c.id(), c.lastId());
    }

    /** What the phone says after you do something: a short notification from the app you're in. */
    static void feedback(Identifier icon, String app, String text) {
        if (PhoneConfig.silent) return;   // notifications off: no pop-ups at all
        // a newer one takes over from an older one straight away (no waiting in line behind it)
        queue.removeIf(Banner::quick);
        Banner b = new Banner(null, icon, app, text, -1, true, 0);
        long now = Util.getMillis();
        if (showing != null && showing.quick && now - showing.at < showing.showMs()) {
            showing = b.at(now - SLIDE_MS);   // already down: just the new words
            return;
        }
        if (showing != null && !showing.quick && now - showing.at < showing.showMs()) {
            queue.addFirst(showing.at(0));   // a message banner waits until after this (it's about what you just did)
        }
        showing = b.at(now);
    }

    /** The phone itself (the silent switch): shows even with notifications off, as a quick one. */
    static void system(Identifier icon, String title, String text) {
        queue.removeIf(Banner::quick);
        long now = Util.getMillis();
        Banner b = new Banner(null, icon, title, text, -1, true, 0);
        if (showing != null && showing.quick && now - showing.at < showing.showMs()) showing = b.at(now - SLIDE_MS);
        else {
            if (showing != null && !showing.quick && now - showing.at < showing.showMs()) queue.addFirst(showing.at(0));
            showing = b.at(now);
        }
    }

    private static void add(Banner b) {
        queue.add(b);
        while (queue.size() > 5) queue.poll();
    }

    static void reset() {
        seen.clear();
        primed = false;
        queue.clear();
        showing = null;
    }

    /** The one on show now (moving on to the next when its time is up), or null. */
    private static Banner current(long now) {
        if (showing == null || now - showing.at > showing.showMs() + SLIDE_MS) {
            Banner next = queue.poll();
            showing = next == null ? null : next.at(now);
        }
        return showing;
    }

    /** How far out it is: 0 hidden, 1 all the way. */
    private static float slide(Banner b, long now) {
        long t = now - b.at;
        float k = t < SLIDE_MS ? t / (float) SLIDE_MS : t > b.showMs() ? 1 - (t - b.showMs()) / (float) SLIDE_MS : 1;
        k = Math.max(0, Math.min(1, k));
        return 1 - (1 - k) * (1 - k);   // eases in
    }

    /** On the game screen (not while the phone is out: it shows them on its own screen then). */
    static void draw(GuiGraphicsExtractor g) {
        if (Phone.held()) return;
        long now = Util.getMillis();
        Banner b = current(now);
        if (b == null) return;
        float slide = slide(b, now);
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int gw = g.guiWidth(), gh = g.guiHeight();
        int w = Math.min(180, gw - 8), h = 24, m = 4;
        Corner corner = Corner.of(PhoneConfig.bannerCorner);
        boolean top = corner == Corner.TOP_RIGHT || corner == Corner.TOP_LEFT || corner == Corner.TOP_MIDDLE;
        int y = top ? m : gh - h - m;
        int x = switch (corner) {
            case TOP_RIGHT, BOTTOM_RIGHT -> Math.round(gw - slide * (w + m));   // in from the right edge
            case TOP_LEFT, BOTTOM_LEFT -> Math.round(-w + slide * (w + m));     // in from the left edge
            case TOP_MIDDLE -> (gw - w) / 2;
        };
        if (corner == Corner.TOP_MIDDLE) y = Math.round(-h + slide * (h + m));   // down from the top
        int bg = 0xE6202024;
        g.fill(x + 2, y, x + w - 2, y + h, bg);   // rounded off by 2 pixels, like the phone's cards
        g.fill(x + 1, y + 1, x + 2, y + h - 1, bg);
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, bg);
        g.fill(x, y + 2, x + 1, y + h - 2, bg);
        g.fill(x + w - 1, y + 2, x + w, y + h - 2, bg);
        int tx = x + 6;
        if (b.face != null) {
            Identifier skin = People.skin(b.face);
            Platform.P.blit(g, skin, x + 4, y + 4, 8f, 8f, 16, 16, 8, 8, 64, 64);
            Platform.P.blit(g, skin, x + 4, y + 4, 40f, 8f, 16, 16, 8, 8, 64, 64);
            tx = x + 24;
        } else if (b.icon != null) {
            Platform.P.blit(g, b.icon, x + 4, y + 4, 0f, 0f, 16, 16, 16, 16, 16, 16);
            tx = x + 24;
        }
        int room = x + w - 4 - tx;
        g.text(font, fit(font, b.title, room), tx, y + 3, 0xFFFFFFFF, false);
        if (!Emoji.has(b.text)) g.text(font, fit(font, b.text, room), tx, y + 13, 0xFFB4B4BA, false);
        else {   // emojis as pictures
            int ex = tx;
            for (Emoji.Seg seg : Emoji.fit(b.text, font::width, room)) {
                if (seg.text() != null) {
                    g.text(font, seg.text(), ex, y + 13, 0xFFB4B4BA, false);
                    ex += font.width(seg.text());
                } else {
                    Platform.P.blit(g, seg.emoji(), ex, y + 12, 0f, 0f, 9, 9, 32, 32, 32, 32);
                    ex += 10;
                }
            }
        }
    }

    /** With the phone out: drops down from the top of its screen, under the status bar. Tap to open (or dismiss). */
    static void drawOnPhone(Canvas c) {
        long now = Util.getMillis();
        Banner b = current(now);
        if (b == null) return;
        float slide = slide(b, now);
        int W = PhoneUI.W;
        float h = 25, x0 = 4, x1 = W - 4;
        float y0 = Math.round(-h + slide * (h + PhoneUI.STATUS_H + 2)), y1 = y0 + h;
        c.round(x0, y0, x1, y1, 4, 0xF0242428, 1);   // low layers: its text sits in front of them (it's on its own canvas, in front of the app)
        float tx = x0 + 5;
        if (b.face != null) {
            c.face(People.skin(b.face), x0 + 4, y0 + 4, 16, 2);
            tx = x0 + 24;
        } else if (b.icon != null) {
            c.image(b.icon, x0 + 4, y0 + 4, 16, 16, 2);
            tx = x0 + 24;
        }
        float room = x1 - 4 - tx;
        c.text(PhoneUI.fit(c, b.title, room), tx, y0 + 4, 0xFFFFFFFF);
        Emoji.drawFit(c, b.text, tx, y0 + 14, room, 0xFFB4B4BA);
        long channel = b.channel;
        c.hit(x0, y0, x1, y1, p -> {
            showing = b.at(Util.getMillis() - b.showMs());   // slides away
            if (channel >= 0 && !LockScreen.locked) {
                for (EssentialBridge.Chat ch : EssentialBridge.chats) if (ch.id() == channel) PhoneUI.openChat(ch);
            }
        });
    }

    private static String fit(Font font, String s, int room) {
        if (font.width(s) <= room) return s;
        int end = s.length();
        while (end > 0 && font.width(s.substring(0, end) + "..") > room) end--;
        return s.substring(0, end) + "..";
    }
}
