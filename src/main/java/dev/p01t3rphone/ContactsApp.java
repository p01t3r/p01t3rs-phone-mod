package dev.p01t3rphone;

import dev.p01t3rphone.EssentialBridge.Chat;
import dev.p01t3rphone.EssentialBridge.Rel;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

/**
 * Contacts: Essential friends, friend requests and blocked players in three tabs, a contact page for each friend,
 * and New Chat (one friend for a DM, several for a group) which opens the chat in the Chat app.
 */
final class ContactsApp {
    private static final String[] TABS = {"Friends", "Server", "Requests", "Blocked"};
    private static final int FRIENDS = 0, SERVER = 1, REQUESTS = 2, BLOCKED = 3;
    private static int tab;
    private static UUID detail;                       // friend whose contact page is open
    private static boolean picking;                   // New Chat
    private static long addTo = -1;                   // picking people to add to this group instead
    private static boolean fromMessages;              // opened from the Chat app: Cancel goes back there
    private static List<UUID> exclude = List.of();    // already in the group
    private static final Set<UUID> chosen = new LinkedHashSet<>();
    private static String confirm;                    // contact page action waiting for a second tap
    private static float scroll, maxScroll;
    static final TextField search = new TextField(false, 16);
    static final TextField addName = new TextField(false, 16);
    static final TextField groupName = new TextField(false, 24);
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    static {
        addName.onEnter = ContactsApp::addFriend;
    }

    private ContactsApp() {
    }

    /**
     * Opens the friend picker straight away, from the Chat app: a new chat or group ({@code groupId} -1), or
     * people to add to group {@code groupId} (leaving out {@code existing}).
     */
    static void startPicker(long groupId, List<UUID> existing) {
        picking = true;
        chosen.clear();
        search.set("");
        groupName.set("");
        scroll = 0;
        addTo = groupId;
        exclude = existing == null ? List.of() : List.copyOf(existing);
        fromMessages = true;
    }

    static void reset() {
        tab = 0;
        detail = null;
        picking = false;
        addTo = -1;
        fromMessages = false;
        exclude = List.of();
        chosen.clear();
        confirm = null;
        scroll = 0;
        search.set("");
        addName.set("");
        groupName.set("");
    }

    static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        if (EssentialBridge.status != EssentialBridge.Status.READY) {
            c.text(PhoneUI.bold("Contacts"), 6, 17, Theme.txt, 1);
            centred(c, "Essential isn't available", H / 2 - 4);
            return;
        }
        if (detail != null) {
            contact(c);
            return;
        }
        if (picking) {
            newChat(c);
            return;
        }
        c.text(PhoneUI.bold("Contacts"), 6, 17, Theme.txt, 1);   // an app: the home button leaves it
        // new chat
        boolean nh = PhoneUI.hover(W - 16, 13, W - 2, 30);
        c.tinted(Tex.NEW_NOTE, W - 13, 17, 8, 8, nh ? Theme.dark(Theme.accent) : Theme.accent, 3);
        c.hit(W - 17, 12, W, 31, p -> {
            picking = true;
            chosen.clear();
            groupName.set("");
            search.set("");
            scroll = 0;
        });
        PhoneUI.searchBar(c, search, 29);
        tabs(c, 46);
        int top = 60;
        if (tab == SERVER) {
            server(c, top);
            return;
        }
        List<UUID> list = filter(EssentialBridge.relations(switch (tab) {
            case REQUESTS -> Rel.INCOMING;
            case BLOCKED -> Rel.BLOCKED;
            default -> Rel.FRIENDS;
        }));
        if (tab == REQUESTS) {
            requests(c, top, list);
            return;
        }
        if (list.isEmpty()) {
            centred(c, !search.get().isBlank() ? "No results" : tab == FRIENDS ? "No friends yet" : "Nobody blocked", top + 30);
            return;
        }
        int row = 22;
        maxScroll = Math.max(0, list.size() * row - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        for (int i = 0; i < list.size(); i++) {
            UUID u = list.get(i);
            float y = top + i * row - Math.round(scroll);
            if (y + row < top || y > H) continue;
            if (tab == FRIENDS) {
                personRow(c, u, y, row, top, statusText(u), p -> {
                    detail = u;
                    confirm = null;
                });
            } else {
                personRow(c, u, y, row, top, null, null);
                action(c, "Unblock", W - 5, y + 7, Theme.accent, () -> EssentialBridge.relation("unblock", u, "Unblocked"));
            }
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    // ------------------------------------------------------------------ pieces

    private static void centred(Canvas c, String s, float y) {
        List<String> lines = PhoneUI.wrap(s, PhoneUI.W - 12);
        for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), Math.round((PhoneUI.W - c.width(lines.get(i))) / 2F), y + i * 10, Theme.mut);
    }

    private static String statusText(UUID u) {
        Boolean on = EssentialBridge.online(u);
        return on == null ? "" : on ? "Online" : "Offline";
    }

    private static List<UUID> filter(List<UUID> in) {
        String q = search.get().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return in;
        List<UUID> out = new ArrayList<>();
        for (UUID u : in) if (People.name(u).toLowerCase(Locale.ROOT).contains(q)) out.add(u);
        return out;
    }

    /** The three tabs as a pager: arrows either side of the current one's name, dots for where you are. */
    private static void tabs(Canvas c, float y) {
        int W = PhoneUI.W;
        int incoming = EssentialBridge.relations(Rel.INCOMING).size();
        String name = TABS[tab] + (tab == REQUESTS && incoming > 0 ? " (" + incoming + ")" : "");
        c.text(name, Math.round((W - c.width(name)) / 2F), y, Theme.txt);
        boolean lh = PhoneUI.hover(0, y - 2, 20, y + 10), rh = PhoneUI.hover(W - 20, y - 2, W, y + 10);
        c.tinted(Tex.SMALL_ARROW_LEFT, 4, y, 8, 8, lh ? Theme.dark(Theme.accent) : Theme.accent, 3);
        c.tinted(Tex.SMALL_ARROW_RIGHT, W - 12, y, 8, 8, rh ? Theme.dark(Theme.accent) : Theme.accent, 3);
        c.hit(0, y - 3, 20, y + 11, p -> switchTab(tab - 1));   // previous tab (wraps round)
        c.hit(W - 20, y - 3, W, y + 11, p -> switchTab(tab + 1));
        c.hit(20, y - 3, W - 20, y + 11, p -> switchTab(tab + 1));
        for (int i = 0; i < TABS.length; i++) {   // page dots
            float dx = Math.round(W / 2F - 7 + i * 4);
            c.fill(dx, y + 10, dx + 2, y + 12, i == tab ? Theme.accent : Theme.line, 2);
            if (i == REQUESTS && incoming > 0 && tab != REQUESTS) c.fill(dx, y + 10, dx + 2, y + 12, PhoneUI.RED, 3);
        }
    }

    private static void switchTab(int t) {
        tab = Math.floorMod(t, TABS.length);
        scroll = 0;
    }

    /** Head (with online badge), name and a second line. */
    private static void personRow(Canvas c, UUID u, float y, int row, int top, String sub, java.util.function.Consumer<float[]> tap) {
        int W = PhoneUI.W;
        if (tap != null && PhoneUI.my >= top && PhoneUI.hover(0, y, W, y + row)) c.fill(0, y, W, y + row - 1, Theme.hover, 1);
        c.face(People.skin(u), 4, y + 3, 16, 2);
        Boolean on = EssentialBridge.online(u);
        if (on != null) c.image(on ? Tex.ONLINE : Tex.OFFLINE, 15, y, 8, 8, 4);
        c.text(PhoneUI.fit(c, People.name(u), W - 30), 24, y + (sub == null ? 7 : 3), Theme.txt);
        if (sub != null && !sub.isEmpty()) c.text(sub, 24, y + 12, on != null && on ? 0xFF4FC22A : Theme.mut);
        c.fill(24, y + row - 1, W, y + row, Theme.line, 2);
        if (tap != null) c.hit(0, y, W, y + row, tap);
    }

    /** A text button, right-aligned at x. Returns its left edge. */
    private static float action(Canvas c, String label, float right, float y, int color, Runnable run) {
        float x = right - c.width(label);
        boolean hot = PhoneUI.hover(x - 2, y - 2, right + 2, y + 10);
        c.text(label, x, y, hot ? Theme.dark(color) : color);
        c.hit(x - 2, y - 3, right + 2, y + 11, p -> run.run());
        return x;
    }

    // ------------------------------------------------------------------ server tab

    /** Players on this server who have Essential: add them as friends right here. */
    private static void server(Canvas c, int top) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 22;
        Minecraft mc = Minecraft.getInstance();
        var conn = mc.getConnection();
        UUID me = mc.getUser().getProfileId();
        List<UUID> players = new ArrayList<>();
        if (conn != null) {
            for (var info : conn.getOnlinePlayers()) {
                UUID u = info.getProfile().id();
                if (u == null || u.equals(me) || u.version() != 4) continue;   // v2 ids are fake (server NPCs, tab-list tricks)
                if (EssentialBridge.hasEssential(u)) players.add(u);
            }
        }
        players.sort(java.util.Comparator.comparing(u -> People.name(u).toLowerCase(Locale.ROOT)));
        players = filter(players);
        if (players.isEmpty()) {
            centred(c, !search.get().isBlank() ? "No results" : "Nobody else here has Essential", top + 30);
            return;
        }
        List<UUID> friends = EssentialBridge.relations(Rel.FRIENDS), sent = EssentialBridge.relations(Rel.OUTGOING),
                received = EssentialBridge.relations(Rel.INCOMING), blocked = EssentialBridge.relations(Rel.BLOCKED);
        maxScroll = Math.max(0, players.size() * row - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        for (int i = 0; i < players.size(); i++) {
            UUID u = players.get(i);
            float y = top + i * row - Math.round(scroll);
            if (y + row < top || y > H) continue;
            boolean friend = friends.contains(u);
            String sub = friend ? "Friend" : sent.contains(u) ? "Request sent" : blocked.contains(u) ? "Blocked" : "";   // others get a button on this line
            personRow(c, u, y, row, top, sub, friend ? p -> {
                detail = u;
                confirm = null;
            } : null);
            if (received.contains(u)) action(c, "Accept", W - 5, y + 12, Theme.accent, () -> EssentialBridge.relation("acceptFriend", u, "Friend added"));
            else if (!friend && !sent.contains(u) && !blocked.contains(u)) action(c, "Add Friend", W - 5, y + 12, Theme.accent, () -> EssentialBridge.relation("addFriend", u, "Request sent"));
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    // ------------------------------------------------------------------ requests tab

    private static void requests(Canvas c, int top, List<UUID> incoming) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 22;
        List<UUID> outgoing = filter(EssentialBridge.relations(Rel.OUTGOING));
        float total = 18 + 12 + Math.max(1, incoming.size()) * row + 12 + Math.max(1, outgoing.size()) * row;
        maxScroll = Math.max(0, total - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        float y = top - Math.round(scroll);
        // add a friend by name
        float x1 = W - 4 - c.width("Add") - 6;
        boolean typing = PhoneUI.field == addName;
        c.round(4, y, x1, y + 13, 2, Theme.field, 1);
        c.outline(4, y, x1, y + 13, typing ? Theme.accent : Theme.line, 2);
        addName.drawLine(c, 9, y + 3, (int) (x1 - 14), typing, "Add by name", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        c.tap(4, y, x1, y + 13, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(addName);
            addName.clickLine(p[0] - 9);
        });
        action(c, "Add", W - 4, y + 3, Theme.accent, ContactsApp::addFriend);
        y += 18;
        c.text("RECEIVED", 6, y + 2, Theme.mut);
        y += 12;
        if (incoming.isEmpty()) {
            c.text("None", 24, y + 7, Theme.fnt);
            y += row;
        }
        for (UUID u : incoming) {
            personRow(c, u, y, row, top, "", null);
            float ax = action(c, "Accept", W - 5, y + 12, Theme.accent, () -> EssentialBridge.relation("acceptFriend", u, "Friend added"));
            action(c, "Decline", ax - 6, y + 12, 0xFFE0333F, () -> EssentialBridge.relation("denyFriend", u, "Declined"));
            y += row;
        }
        c.text("SENT", 6, y + 2, Theme.mut);
        y += 12;
        if (outgoing.isEmpty()) {
            c.text("None", 24, y + 7, Theme.fnt);
            y += row;
        }
        for (UUID u : outgoing) {
            personRow(c, u, y, row, top, "Pending", null);
            action(c, "Cancel", W - 5, y + 12, 0xFFE0333F, () -> EssentialBridge.relation("cancelFriendRequest", u, "Request cancelled"));
            y += row;
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");

    /** Find the player by name (on this server first, then Mojang) and send them a friend request. */
    private static void addFriend() {
        String name = addName.get().trim();
        if (name.isEmpty()) return;
        addName.set("");
        PhoneUI.unfocus();
        var conn = Minecraft.getInstance().getConnection();
        var info = conn == null ? null : conn.getPlayerInfo(name);
        if (info != null) {
            EssentialBridge.relation("addFriend", info.getProfile().id(), "Request sent");
            return;
        }
        PhoneUI.toast("Looking up " + name + "...");
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/"
                + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8))).header("User-Agent", "p01t3rphone (Minecraft mod)").GET().build();
        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((res, err) -> Minecraft.getInstance().execute(() -> {
            Matcher m = res != null && res.statusCode() == 200 ? ID.matcher(res.body()) : null;
            if (m == null || !m.find()) {
                PhoneUI.toast("No player called " + name);
                return;
            }
            String h = m.group(1);
            UUID u = UUID.fromString(h.substring(0, 8) + "-" + h.substring(8, 12) + "-" + h.substring(12, 16) + "-" + h.substring(16, 20) + "-" + h.substring(20));
            EssentialBridge.relation("addFriend", u, "Request sent");
        }));
    }

    // ------------------------------------------------------------------ contact page

    private static void contact(Canvas c) {
        int W = PhoneUI.W;
        UUID u = detail;
        PhoneUI.backButton(c, "Contacts", () -> {
            detail = null;
            confirm = null;
        });
        c.face(People.skin(u), Math.round(W / 2F - 16), 32, 32, 2);
        Boolean on = EssentialBridge.online(u);
        if (on != null) c.image(on ? Tex.ONLINE : Tex.OFFLINE, Math.round(W / 2F + 12), 28, 8, 8, 4);
        String n = PhoneUI.fit(c, People.name(u), W - 8);
        c.text(n, Math.round((W - c.width(n)) / 2F), 68, Theme.txt);
        String st = statusText(u);
        c.text(st, Math.round((W - c.width(st)) / 2F), 78, on != null && on ? 0xFF4FC22A : Theme.mut);

        float y = 92;
        List<String> actions = new ArrayList<>(List.of("Message"));
        VoiceBridge.Player vp = null;
        for (VoiceBridge.Player p : VoiceBridge.players()) if (p.uuid().equals(u)) vp = p;
        if (vp != null && VoiceBridge.state == VoiceBridge.CallState.IDLE) actions.add("Call");
        actions.add("Remove Friend");
        actions.add("Block");
        int rowH = 14;
        c.round(4, y, W - 4, y + actions.size() * rowH, 2, Theme.card, 1);
        final VoiceBridge.Player callee = vp;
        for (int i = 0; i < actions.size(); i++) {
            String a = actions.get(i);
            float ry = y + i * rowH;
            boolean danger = a.equals("Remove Friend") || a.equals("Block");
            String label = a.equals(confirm) ? "Tap again to " + a.toLowerCase(Locale.ROOT) : a;
            boolean hot = PhoneUI.hover(4, ry, W - 4, ry + rowH);
            if (hot) c.rowFill(4, ry, W - 4, ry + rowH, i == 0, i == actions.size() - 1, Theme.hover, 2);
            c.text(PhoneUI.fit(c, label, W - 16), 9, ry + 3, danger ? 0xFFE0333F : Theme.accent);
            if (i < actions.size() - 1) c.fill(9, ry + rowH - 1, W - 4, ry + rowH, Theme.line, 3);
            c.hit(4, ry, W - 4, ry + rowH, p -> {
                switch (a) {
                    case "Message" -> openDm(u);
                    case "Call" -> {
                        VoiceBridge.call(callee);
                        PhoneUI.open(PhoneUI.Page.CALLS);
                    }
                    default -> {
                        if (!a.equals(confirm)) {
                            confirm = a;
                            return;
                        }
                        confirm = null;
                        if (a.equals("Block")) EssentialBridge.relation("createBlockedRelationship", u, "Blocked");
                        else EssentialBridge.relation("removeFriend", u, "Removed");
                        detail = null;
                    }
                }
            });
        }
    }

    /** Opens the DM with this player in the Chat app (a new one if there isn't one yet). */
    private static void openDm(UUID u) {
        for (Chat ch : EssentialBridge.chats) {
            if (!ch.group() && u.equals(ch.with())) {
                PhoneUI.openChat(ch);
                return;
            }
        }
        // not friends-listed in Chat (shouldn't happen for a friend): start a DM and open it once it exists
        PhoneUI.openChat(new Chat(-1, false, People.name(u), List.of(u), u, u, 0, "", -1));
    }

    // ------------------------------------------------------------------ new chat

    private static void newChat(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        boolean adding = addTo >= 0;
        c.text(PhoneUI.bold(adding ? "Add People" : "New Chat"), 6, 17, Theme.txt, 1);
        action(c, "Cancel", W - 5, 18, Theme.accent, () -> {
            picking = false;
            chosen.clear();
            search.set("");
            PhoneUI.unfocus();
            if (adding) GroupChat.open(addTo);
            else if (fromMessages) PhoneUI.open(PhoneUI.Page.LIST);
        });
        PhoneUI.searchBar(c, search, 29);
        int top = 46, bottomBar = chosen.size() >= 2 && !adding ? 34 : 18, row = 22;
        List<UUID> friends = new ArrayList<>(filter(EssentialBridge.relations(Rel.FRIENDS)));
        friends.removeAll(exclude);
        if (friends.isEmpty()) centred(c, !search.get().isBlank() ? "No results" : adding ? "All your friends are in" : "Add friends in Contacts first", top + 30);
        maxScroll = Math.max(0, friends.size() * row - (H - top - bottomBar));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H - bottomBar);
        for (int i = 0; i < friends.size(); i++) {
            UUID u = friends.get(i);
            float y = top + i * row - Math.round(scroll);
            if (y + row < top || y > H - bottomBar) continue;
            boolean on = chosen.contains(u);
            personRow(c, u, y, row, top, null, p -> {
                if (!chosen.remove(u)) chosen.add(u);
            });
            if (on) {
                c.image(Tex.CHECK_FILL, W - 13, y + 7, 8, 8, 3);
                c.tinted(Tex.CHECK_FILL_ACCENT, W - 13, y + 7, 8, 8, Theme.accent, 4);
            } else {
                c.image(Tex.CHECK_EMPTY, W - 13, y + 7, 8, 8, 3);
            }
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H - bottomBar, scroll, maxScroll, v -> scroll = v);

        // bottom: group name (for 2+ people) and the start button
        float by = H - bottomBar;
        c.fill(0, by, W, by + 1, Theme.line, 1);
        if (chosen.size() >= 2 && !adding) {
            boolean typing = PhoneUI.field == groupName;
            c.round(4, by + 3, W - 4, by + 16, 2, Theme.field, 1);
            c.outline(4, by + 3, W - 4, by + 16, typing ? Theme.accent : Theme.line, 2);
            groupName.drawLine(c, 9, by + 6, W - 18, typing, "Group name", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
            c.tap(4, by + 3, W - 4, by + 16, p -> {
                PhoneUI.keepFocus();
                PhoneUI.focus(groupName);
                groupName.clickLine(p[0] - 9);
            });
        }
        String start = chosen.isEmpty() ? "Pick friends" : adding ? "Add (" + chosen.size() + ")"
                : chosen.size() == 1 ? "Start Chat" : "Start Group (" + chosen.size() + ")";
        int color = chosen.isEmpty() ? Theme.fnt : Theme.accent;
        float sx = Math.round((W - c.width(start)) / 2F), sy = H - 13;
        boolean hot = !chosen.isEmpty() && PhoneUI.hover(0, sy - 3, W, H);
        c.text(start, sx, sy, hot ? Theme.dark(color) : color);
        if (!chosen.isEmpty()) c.hit(0, sy - 3, W, H, p -> startChat());
    }

    private static void startChat() {
        List<UUID> people = new ArrayList<>(chosen);
        String name = groupName.get().trim();
        picking = false;
        chosen.clear();
        search.set("");
        groupName.set("");
        PhoneUI.unfocus();
        if (addTo >= 0) {
            long g = addTo;
            EssentialBridge.addToGroup(g, people);
            GroupChat.open(g);
            return;
        }
        if (people.size() == 1) {
            openDm(people.get(0));
            return;
        }
        PhoneUI.toast("Making the group...");
        EssentialBridge.createGroup(people, name, id -> {
            PhoneUI.openWhenReady = id;
            PhoneUI.open(PhoneUI.Page.LIST);
        });
    }
}
