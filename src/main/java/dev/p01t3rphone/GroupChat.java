package dev.p01t3rphone;

import dev.p01t3rphone.EssentialBridge.Chat;
import java.util.List;
import java.util.UUID;
import net.minecraft.util.Util;

/**
 * A group chat's info page (tap the group's name at the top of the chat): rename it, mute it, see who's in it,
 * add friends, remove someone, or leave.
 */
final class GroupChat {
    private static long id = -1;
    private static float scroll, maxScroll;
    private static String confirm;          // "leave", or a member's id: tap again to do it
    private static long confirmAt;
    static final TextField name = new TextField(false, 64);
    private static boolean renaming;

    static {
        name.onEnter = GroupChat::saveName;
    }

    private GroupChat() {
    }

    /** Opens the info page for group chat {@code chatId}. */
    static void open(long chatId) {
        PhoneUI.open(PhoneUI.Page.GROUP);
        id = chatId;
        scroll = 0;
        confirm = null;
        renaming = false;
    }

    static long id() {
        return id;
    }

    private static Chat chat() {
        for (Chat c : EssentialBridge.chats) if (c.id() == id) return c;
        return null;
    }

    private static void backToChat() {
        Chat c = chat();
        if (c != null) PhoneUI.openChat(c);
        else PhoneUI.open(PhoneUI.Page.LIST);
    }

    private static void saveName() {
        String n = name.get().trim();
        renaming = false;
        PhoneUI.unfocus();
        Chat c = chat();
        if (c != null && !n.isEmpty() && !n.equals(c.title())) EssentialBridge.renameGroup(id, n);
    }

    static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 16;
        c.fill(0, 0, W, H, Theme.grouped, 0);
        c.fill(0, 0, W, 31, Theme.bg, 1);
        PhoneUI.statusBar(c, Theme.txt);
        PhoneUI.backButton(c, "Chat", GroupChat::backToChat);
        c.fill(0, 30, W, 31, Theme.line, 2);
        Chat ch = chat();
        if (ch == null) {   // left, or removed
            String s = "Not in this group";
            c.text(s, Math.round((W - c.width(s)) / 2F), H / 2F - 4, Theme.mut);
            return;
        }
        UUID me = EssentialBridge.me;
        List<UUID> members = ch.members();
        c.clip(31, H);
        float y = 36 - Math.round(scroll);

        // who: a face, the name, how many
        c.face(People.skin(ch.face()), Math.round(W / 2F - 12), y, 24, 2);
        y += 28;
        String t = PhoneUI.fit(c, ch.title(), W - 8);
        c.text(PhoneUI.bold(t), Math.round((W - c.width(t)) / 2F), y, Theme.txt, 1);
        y += 10;
        String n = members.size() + (members.size() == 1 ? " member" : " members");
        c.text(n, Math.round((W - c.width(n)) / 2F), y, Theme.mut);
        y += 14;

        // rename and mute
        c.round(4, y, W - 4, y + row * 2, 2, Theme.section, 1);
        if (renaming) {
            boolean typing = PhoneUI.field == name;
            name.drawLine(c, 9, y + 4, W - 40, typing, "Group name", Theme.txt, Theme.fnt, Canvas.lerp(Theme.section, Theme.accent, 0.55F));
            float fy = y;
            c.tap(4, fy, W - 32, fy + row, p -> {
                PhoneUI.keepFocus();
                PhoneUI.focus(name);
                name.clickLine(p[0] - 9);
            });
            String ok = "Save";
            float ox = W - 8 - c.width(ok);
            boolean oh = PhoneUI.hover(ox - 3, fy, W - 4, fy + row);
            c.text(ok, ox, fy + 4, oh ? Theme.dark(Theme.accent) : Theme.accent);
            c.hit(ox - 3, fy, W - 4, fy + row, p -> saveName());
        } else {
            boolean hot = PhoneUI.my >= 31 && PhoneUI.hover(4, y, W - 4, y + row);
            if (hot) c.fill(5, y + 1, W - 5, y + row, Theme.hover, 2);
            c.text("Rename", 9, y + 4, Theme.accent);
            c.hit(4, y, W - 4, y + row, p -> {
                renaming = true;
                name.set(ch.title());
                PhoneUI.keepFocus();
                PhoneUI.focus(name);
            });
        }
        c.fill(9, y + row - 1, W - 4, y + row, Theme.line, 2);
        y += row;
        boolean muted = EssentialBridge.muted(id);
        c.text("Mute", 9, y + 4, Theme.txt);
        c.image(muted ? Tex.TOGGLE_ON : Tex.TOGGLE_OFF, W - 7 - 24, y, 24, 16, 3);
        c.hit(4, y, W - 4, y + row, p -> EssentialBridge.setMuted(id, !muted));
        y += row + 8;

        // members
        c.text("MEMBERS", 9, y, Theme.mut);
        y += 10;
        int mrow = 20;
        float cardH = mrow * members.size() + row;
        c.round(4, y, W - 4, y + cardH, 2, Theme.section, 1);
        boolean ah = PhoneUI.my >= 31 && PhoneUI.hover(4, y, W - 4, y + row);
        if (ah) c.fill(5, y + 1, W - 5, y + row, Theme.hover, 2);
        c.tinted(Tex.NEW_NOTE, 9, y + 4, 8, 8, Theme.accent, 3);
        c.text("Add People", 21, y + 4, Theme.accent);
        c.hit(4, y, W - 4, y + row, p -> {
            PhoneUI.open(PhoneUI.Page.CONTACTS);
            ContactsApp.startPicker(id, ch.members());
        });
        c.fill(9, y + row - 1, W - 4, y + row, Theme.line, 2);
        y += row;
        for (int i = 0; i < members.size(); i++) {
            UUID u = members.get(i);
            boolean self = u.equals(me), asking = u.toString().equals(confirm) && Util.getMillis() - confirmAt < 3000;
            float ry = y;
            c.face(People.skin(u), 9, ry + 2, 16, 3);
            Boolean on = self ? null : EssentialBridge.online(u);
            if (on != null) c.image(on ? Tex.ONLINE : Tex.OFFLINE, 20, ry - 1, 8, 8, 4);
            String right = self ? "You" : asking ? "Confirm" : "Remove";
            float rx = W - 8 - c.width(right);
            c.text(PhoneUI.fit(c, People.name(u), rx - 33), 29, ry + 6, Theme.txt);
            if (self) c.text(right, rx, ry + 6, Theme.mut);
            else {   // only the word removes: tap it, then tap again to confirm
                boolean rh = PhoneUI.my >= 31 && PhoneUI.hover(rx - 3, ry, W - 4, ry + mrow);
                int red = asking ? 0xFFE0333F : 0xFFB0474F;
                c.text(right, rx, ry + 6, rh ? Theme.dark(red) : red);
                c.hit(rx - 3, ry, W - 4, ry + mrow, p -> {
                    if (!u.toString().equals(confirm) || Util.getMillis() - confirmAt >= 3000) {
                        confirm = u.toString();
                        confirmAt = Util.getMillis();
                        return;
                    }
                    confirm = null;
                    EssentialBridge.removeFromGroup(id, u);
                });
            }
            if (i < members.size() - 1) c.fill(29, ry + mrow - 1, W - 4, ry + mrow, Theme.line, 2);
            y += mrow;
        }
        y += 8;

        // leave
        boolean leaving = "leave".equals(confirm) && Util.getMillis() - confirmAt < 3000;
        c.round(4, y, W - 4, y + row, 2, Theme.section, 1);
        boolean lh = PhoneUI.my >= 31 && PhoneUI.hover(4, y, W - 4, y + row);
        if (lh) c.fill(5, y + 1, W - 5, y + row - 1, Theme.hover, 2);
        String l = leaving ? "Tap again to leave" : "Leave Group";
        c.text(PhoneUI.fit(c, l, W - 16), Math.round((W - c.width(PhoneUI.fit(c, l, W - 16))) / 2F), y + 4, 0xFFE0333F);
        c.hit(4, y, W - 4, y + row, p -> {
            if (!leaving) {
                confirm = "leave";
                confirmAt = Util.getMillis();
                return;
            }
            confirm = null;
            if (me != null) EssentialBridge.removeFromGroup(id, me);
            PhoneUI.open(PhoneUI.Page.LIST);
        });
        y += row + 6;
        c.noClip();
        maxScroll = Math.max(0, y + Math.round(scroll) - H);
        scroll = Math.min(scroll, maxScroll);
        PhoneUI.scrollbar(c, 31, H, scroll, maxScroll, v -> scroll = v);
    }
}
