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
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/** Notification banners: a pop-up at the top of the game screen for new messages and calls (Settings > Notifications). */
final class Banners {
    private record Banner(UUID face, String title, String text, long channel, long at) {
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
        if (!primed || (prev == null && unread <= 0)) return;   // loading old history, not a new message
        if (!PhoneConfig.banners) return;
        if (Phone.held() && PhoneUI.page == PhoneUI.Page.CHAT && PhoneUI.chatId == channel) return;   // you're looking at it
        String title = sender == null ? "Message" : People.name(sender);
        if (group) {
            for (EssentialBridge.Chat c : EssentialBridge.chats) if (c.id() == channel) title = title + " · " + c.title();
        }
        queue.add(new Banner(sender, title, text, channel, 0));
        while (queue.size() > 5) queue.poll();
    }

    /** After the first full read of the chat list. */
    static void primed() {
        primed = true;
    }

    static void call(String from, UUID face) {
        if (!PhoneConfig.banners || Phone.held()) return;
        queue.add(new Banner(face, from, "Incoming call", -1, 0));
    }

    static void reset() {
        seen.clear();
        primed = false;
        queue.clear();
        showing = null;
    }

    static void draw(GuiGraphicsExtractor g) {
        long now = Util.getMillis();
        if (showing == null || now - showing.at > SHOW_MS + SLIDE_MS) {
            Banner next = queue.poll();
            showing = next == null ? null : new Banner(next.face, next.title, next.text, next.channel, now);
        }
        if (showing == null) return;
        long t = now - showing.at;
        float slide = t < SLIDE_MS ? t / (float) SLIDE_MS : t > SHOW_MS ? 1 - (t - SHOW_MS) / (float) SLIDE_MS : 1;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int w = Math.min(180, g.guiWidth() - 8), h = 24;
        int x = (g.guiWidth() - w) / 2, y = Math.round(-h + slide * (h + 4));
        int bg = 0xE6202024;
        g.fill(x + 2, y, x + w - 2, y + h, bg);   // rounded off by 2 pixels, like the phone's cards
        g.fill(x + 1, y + 1, x + 2, y + h - 1, bg);
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, bg);
        g.fill(x, y + 2, x + 1, y + h - 2, bg);
        g.fill(x + w - 1, y + 2, x + w, y + h - 2, bg);
        int tx = x + 6;
        if (showing.face != null) {
            Identifier skin = People.skin(showing.face);
            g.blit(RenderPipelines.GUI_TEXTURED, skin, x + 4, y + 4, 8f, 8f, 16, 16, 8, 8, 64, 64);
            g.blit(RenderPipelines.GUI_TEXTURED, skin, x + 4, y + 4, 40f, 8f, 16, 16, 8, 8, 64, 64);
            tx = x + 24;
        }
        int room = x + w - 4 - tx;
        g.text(font, fit(font, showing.title, room), tx, y + 3, 0xFFFFFFFF, false);
        g.text(font, fit(font, showing.text, room), tx, y + 13, 0xFFB4B4BA, false);
    }

    private static String fit(Font font, String s, int room) {
        if (font.width(s) <= room) return s;
        int end = s.length();
        while (end > 0 && font.width(s.substring(0, end) + "..") > room) end--;
        return s.substring(0, end) + "..";
    }
}
