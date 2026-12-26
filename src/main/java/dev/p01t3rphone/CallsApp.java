package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.util.Util;

/** Phone app: calls over Simple Voice Chat (see {@link VoiceBridge}). */
final class CallsApp {
    private static float scroll, maxScroll;
    private static boolean picking;   // choosing someone to invite into the call
    static final TextField search = new TextField(false, 16);   // filters the list by name

    private CallsApp() {
    }

    static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    static void draw(Canvas c) {
        if (VoiceBridge.incoming != null) {
            incoming(c);
            return;
        }
        if (VoiceBridge.state == VoiceBridge.CallState.IDLE) picking = false;
        if (picking) {
            people(c, "Invite", true);
            return;
        }
        if (VoiceBridge.state != VoiceBridge.CallState.IDLE) {
            inCall(c);
            return;
        }
        people(c, "Phone", false);
    }

    /** Everyone with voice chat; tap to call them (or, while picking, to invite them into the call). */
    private static void people(Canvas c, String title, boolean invite) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold(title), 6, 17, Theme.txt, 1);   // an app: the home button leaves it
        if (invite) {
            String cancel = "Cancel";
            float cx = W - 5 - c.width(cancel);
            boolean hot = PhoneUI.hover(cx - 2, 13, W, 30);
            c.text(cancel, cx, 18, hot ? Theme.dark(Theme.accent) : Theme.accent);
            c.hit(cx - 3, 12, W, 31, p -> {
                picking = false;
                search.set("");
            });
        }
        c.fill(0, 30, W, 31, Theme.line, 1);
        String problem = !VoiceBridge.installed() ? "Needs Simple Voice Chat" : !VoiceBridge.connected() ? "Voice chat isn't connected" : null;
        List<VoiceBridge.Player> players = new ArrayList<>(), everyone = new ArrayList<>();
        List<VoiceBridge.VGroup> groups = new ArrayList<>();
        if (problem == null) {
            UUID mine = VoiceBridge.myGroup();
            String q = search.get().trim().toLowerCase(java.util.Locale.ROOT);
            everyone = VoiceBridge.players();
            boolean any = false;
            for (VoiceBridge.Player p : everyone) {
                if (invite && mine != null && mine.equals(p.group())) continue;
                any = true;
                if (q.isEmpty() || p.name().toLowerCase(java.util.Locale.ROOT).contains(q)) players.add(p);
            }
            if (!invite) {   // open voice groups at the top
                for (VoiceBridge.VGroup g : VoiceBridge.groups()) {
                    any = true;
                    if (q.isEmpty() || g.name().toLowerCase(java.util.Locale.ROOT).contains(q)) groups.add(g);
                }
            }
            if (!any) problem = invite ? "Everyone's already here" : "Nobody else has voice chat here";
            else if (players.isEmpty() && groups.isEmpty()) problem = "No results";
        }
        if (VoiceBridge.installed() && VoiceBridge.connected()) PhoneUI.searchBar(c, search, 33);
        if (problem != null) {
            List<String> lines = PhoneUI.wrap(problem, W - 12);
            for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), Math.round((W - c.width(lines.get(i))) / 2F), H / 2 - 4 + i * 10, Theme.mut);
            return;
        }
        int row = 22, top = 49, head = 12;
        float total = (groups.isEmpty() ? 0 : head + groups.size() * row + (pwFor != null ? 18 : 0))
                + (players.isEmpty() ? 0 : (groups.isEmpty() ? 0 : head) + players.size() * row);
        maxScroll = Math.max(0, total - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        float y = top - Math.round(scroll);
        if (!groups.isEmpty()) {
            y = section(c, "GROUPS", y);
            for (VoiceBridge.VGroup g : groups) {
                y = groupRow(c, g, everyone, y, row, top);
                if (g.equals(pwFor)) y = passwordRow(c, g, y);
            }
            if (!players.isEmpty()) y = section(c, "PLAYERS", y);
        }
        for (VoiceBridge.Player p : players) {
            if (y + row >= top && y <= H) {
                if (PhoneUI.my >= top && PhoneUI.hover(0, y, W, y + row)) c.fill(0, y, W, y + row - 1, Theme.hover, 1);
                c.face(People.skin(p.uuid()), 4, y + 3, 16, 2);
                c.text(PhoneUI.fit(c, p.name(), W - 46), 24, y + 3, Theme.txt);
                c.text(p.group() != null ? "In a group" : "Voice chat", 24, y + 12, Theme.mut);
                c.image(invite ? Tex.VC_ADD : Tex.VC_CALL, W - 4 - 16, y + 3, 16, 16, 2);   // 1:1 with the phone's pixels, 3px clear of each row line
                c.fill(24, y + row - 1, W, y + row, Theme.line, 1);
                c.hit(0, y, W, y + row, q -> {
                    PhoneUI.unfocus();
                    search.set("");
                    if (invite) {
                        VoiceBridge.invite(p);
                        picking = false;
                    } else {
                        VoiceBridge.call(p);
                    }
                });
            }
            y += row;
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    private static VoiceBridge.VGroup pwFor;   // group whose password is being typed
    static final TextField pwField = new TextField(false, 32);

    static {
        pwField.onEnter = CallsApp::joinWithPassword;
    }

    static void reset() {
        search.set("");
        pwFor = null;
        pwField.set("");
        scroll = 0;
    }

    private static void joinWithPassword() {
        if (pwFor == null || pwField.get().isBlank()) return;
        VoiceBridge.joinGroup(pwFor, pwField.get().trim());
        pwFor = null;
        pwField.set("");
        PhoneUI.unfocus();
    }

    private static float section(Canvas c, String title, float y) {
        c.text(title, 6, y + 2, Theme.mut);
        return y + 12;
    }

    /** One open group: its members' heads (up to three), name, member count; tap to join (asks for a password if it has one). */
    private static float groupRow(Canvas c, VoiceBridge.VGroup g, List<VoiceBridge.Player> everyone, float y, int row, int top) {
        int W = PhoneUI.W;
        List<VoiceBridge.Player> members = new ArrayList<>();
        for (VoiceBridge.Player p : everyone) if (g.id().equals(p.group())) members.add(p);
        boolean mine = g.id().equals(VoiceBridge.myGroup());
        if (y + row >= top && y <= PhoneUI.H) {
            if (PhoneUI.my >= top && PhoneUI.hover(0, y, W, y + row)) c.fill(0, y, W, y + row - 1, Theme.hover, 1);
            if (members.isEmpty()) {
                c.round(4, y + 3, 20, y + 19, 2, Theme.card, 2);
            } else if (members.size() == 1) {
                c.face(People.skin(members.get(0).uuid()), 4, y + 3, 16, 2);
            } else {   // up to four small heads in a square
                for (int i = 0; i < Math.min(4, members.size()); i++) {
                    c.face(People.skin(members.get(i).uuid()), 4 + (i % 2) * 8, y + 3 + (i / 2) * 8, 8, 2);
                }
            }
            c.text(PhoneUI.fit(c, g.name(), W - 46), 24, y + 3, Theme.txt);
            String sub = (members.size() == 1 ? "1 member" : members.size() + " members") + (g.password() ? " · Password" : "");
            c.text(PhoneUI.fit(c, mine ? "Joined" : sub, W - 46), 24, y + 12, mine ? 0xFF4FC22A : Theme.mut);
            if (!mine) c.image(Tex.VC_CALL, W - 4 - 16, y + 3, 16, 16, 2);
            c.fill(24, y + row - 1, W, y + row, Theme.line, 1);
            if (!mine) c.hit(0, y, W, y + row, q -> {
                PhoneUI.unfocus();
                if (g.password()) {
                    // a PIN we know, or ask the caller's phone to invite us; only if neither works, type it
                    if (!g.equals(pwFor) && VoiceBridge.tapLockedGroup(g)) {
                        pwFor = null;
                        return;
                    }
                    pwFor = g.equals(pwFor) ? null : g;
                    pwField.set("");
                } else {
                    search.set("");
                    VoiceBridge.joinGroup(g, null);
                }
            });
        }
        return y + row;
    }

    /** Password box under a group: type it, then Enter or Join. */
    private static float passwordRow(Canvas c, VoiceBridge.VGroup g, float y) {
        int W = PhoneUI.W;
        String join = "Join";
        float jx = W - 5 - c.width(join);
        float x0 = 24, x1 = jx - 4, y0 = y + 1, y1 = y + 15;
        boolean typing = PhoneUI.field == pwField;
        c.round(x0, y0, x1, y1, 2, Theme.field, 1);
        c.outline(x0, y0, x1, y1, typing ? Theme.accent : Theme.line, 2);
        pwField.drawLine(c, x0 + 4, y0 + 3, (int) (x1 - x0 - 8), typing, "Password", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        c.tap(x0, y0, x1, y1, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(pwField);
            pwField.clickLine(p[0] - x0 - 4);
        });
        boolean hot = PhoneUI.hover(jx - 2, y0, W, y1);
        c.text(join, jx, y0 + 3, hot ? Theme.dark(Theme.accent) : Theme.accent);
        c.hit(jx - 3, y0, W, y1, p -> joinWithPassword());
        return y + 18;
    }

    private static void caller(Canvas c, String name, UUID uuid, String status) {
        int W = PhoneUI.W;
        Theme.Wallpaper wp = Theme.wallpaper();
        c.gradient(0, 0, W, PhoneUI.H, Theme.dark(wp.top()), wp.bottom(), 0);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        if (uuid != null) c.face(People.skin(uuid), Math.round(W / 2F - 16), 30, 32, 2);
        String n = PhoneUI.fit(c, name, W - 8);
        c.text(n, Math.round((W - c.width(n)) / 2F), 68, 0xFFFFFFFF);
        status = PhoneUI.fit(c, status, W - 6);
        c.text(status, Math.round((W - c.width(status)) / 2F), 79, 0xFFD8D8DE);
    }

    /** A round call button (the 16px pictures at exactly 2 phone pixels each), label underneath. */
    private static void button(Canvas c, float cx, net.minecraft.resources.Identifier tex, String label, Runnable action) {
        int H = PhoneUI.H, d = 32;
        float x0 = Math.round(cx - d / 2F), y0 = H - 20 - d;
        boolean hot = PhoneUI.hover(x0, y0, x0 + d, y0 + d + 10);
        c.image(tex, x0, y0, d, d, 2);
        c.text(label, Math.round(cx - c.width(label) / 2F), y0 + d + 3, hot ? 0xFFD8D8DE : 0xFFFFFFFF);
        c.hit(x0, y0, x0 + d, y0 + d + 12, p -> action.run());
    }

    private static void incoming(Canvas c) {
        int W = PhoneUI.W;
        VoiceBridge.Invite in = VoiceBridge.incoming;
        UUID uuid = null;
        for (VoiceBridge.Player p : VoiceBridge.players()) if (p.name().equals(in.from())) uuid = p.uuid();
        caller(c, in.from(), uuid, VoiceBridge.pinReady() ? "Incoming call · PIN ready" : "Incoming call");
        button(c, W * 0.25F, Tex.VC_HANGUP, "Decline", VoiceBridge::decline);
        button(c, W * 0.75F, Tex.VC_CALL, "Accept", () -> {
            VoiceBridge.answer();   // joins the group, entering the PIN for you
            LockScreen.locked = false;
            PhoneUI.open(PhoneUI.Page.CALLS);
        });
    }

    private static void inCall(Canvas c) {
        int W = PhoneUI.W;
        String status = switch (VoiceBridge.state) {
            case STARTING -> "Starting...";
            case RINGING -> "Calling...";
            default -> {
                long s = (Util.getMillis() - VoiceBridge.since) / 1000;
                yield String.format("%d:%02d", s / 60, s % 60);
            }
        };
        // everyone else in our voice group (while it's still ringing, the person being called)
        List<VoiceBridge.Player> members = new ArrayList<>();
        UUID group = VoiceBridge.myGroup();
        if (group != null) for (VoiceBridge.Player p : VoiceBridge.players()) if (group.equals(p.group())) members.add(p);
        if (members.isEmpty() && VoiceBridge.callee != null) members.add(VoiceBridge.callee);

        Theme.Wallpaper wp = Theme.wallpaper();
        c.gradient(0, 0, W, PhoneUI.H, Theme.dark(wp.top()), wp.bottom(), 0);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        float y = heads(c, members, 28);
        List<String> names = new ArrayList<>();
        for (VoiceBridge.Player p : members) names.add(p.name());
        marquee(c, names.isEmpty() ? "Call" : String.join(", ", names), y + 5, 0xFFFFFFFF);
        c.text(status, Math.round((W - c.width(status)) / 2F), y + 16, 0xFFD8D8DE);
        if (VoiceBridge.joinRequest != null) {   // someone (not a friend) asked to join
            float by = y + 30;
            c.round(4, by, W - 4, by + 26, 2, 0xCC15151A, 2);
            String who = PhoneUI.fit(c, VoiceBridge.joinRequest + " wants to join", W - 12);
            c.text(who, Math.round((W - c.width(who)) / 2F), by + 3, 0xFFFFFFFF);
            String allow = "Allow", deny = "Deny";
            float ax = Math.round(W * 0.7F - c.width(allow) / 2F), dx = Math.round(W * 0.3F - c.width(deny) / 2F);
            boolean ah = PhoneUI.hover(W / 2F, by + 12, W - 4, by + 26), dh = PhoneUI.hover(4, by + 12, W / 2F, by + 26);
            c.text(allow, ax, by + 14, ah ? 0xFF2E9E4A : 0xFF4FC22A);
            c.text(deny, dx, by + 14, dh ? 0xFFB82733 : 0xFFE0333F);
            c.hit(W / 2F, by + 12, W - 4, by + 26, p -> VoiceBridge.allowJoin());
            c.hit(4, by + 12, W / 2F, by + 26, p -> VoiceBridge.denyJoin());
        }

        boolean muted = VoiceBridge.muted();
        button(c, W * 0.18F, muted ? Tex.VC_MUTED : Tex.VC_MUTE, "Mute", () -> VoiceBridge.setMuted(!VoiceBridge.muted()));
        button(c, W * 0.5F, Tex.VC_ADD, "Invite", () -> {
            picking = true;
            scroll = 0;
            search.set("");
        });
        button(c, W * 0.82F, Tex.VC_HANGUP, "End", VoiceBridge::hangUp);
    }

    /** Player heads, centred: one big head for a single person, rows of small ones for a group. Returns the y under them. */
    private static float heads(Canvas c, List<VoiceBridge.Player> members, float top) {
        int W = PhoneUI.W;
        if (members.size() <= 1) {
            if (!members.isEmpty() && members.get(0).uuid() != null) c.face(People.skin(members.get(0).uuid()), Math.round(W / 2F - 16), top, 32, 2);
            return top + 32;
        }
        int size = 16, gap = 2, perRow = Math.max(1, (W - 8 + gap) / (size + gap));
        int rows = Math.min(2, (members.size() + perRow - 1) / perRow);
        int shown = Math.min(members.size(), rows * perRow);
        for (int r = 0; r < rows; r++) {
            int n = Math.min(perRow, shown - r * perRow);
            float x = Math.round((W - (n * size + (n - 1) * gap)) / 2F), y = top + r * (size + gap);
            for (int i = 0; i < n; i++) {
                VoiceBridge.Player p = members.get(r * perRow + i);
                if (p.uuid() != null) c.face(People.skin(p.uuid()), x + i * (size + gap), y, size, 2);
            }
        }
        return top + rows * size + (rows - 1) * gap;
    }

    /** One line of text, centred if it fits; otherwise it scrolls sideways (characters appear and leave at the edges). */
    private static void marquee(Canvas c, String text, float y, int color) {
        int W = PhoneUI.W, x0 = 6, x1 = W - 6, room = x1 - x0;
        int tw = c.width(text);
        if (tw <= room) {
            c.text(text, Math.round((W - tw) / 2F), y, color);
            return;
        }
        String loop = text + "     ";
        int lw = c.width(loop);
        int offset = (int) ((Util.getMillis() / 40) % lw);   // 25 pixels a second
        String twice = loop + loop;
        float x = x0 - offset;
        for (int i = 0; i < twice.length(); ) {
            int next = twice.offsetByCodePoints(i, 1);
            String ch = twice.substring(i, next);
            int cw = c.width(ch);
            if (x >= x0 && x + cw <= x1 && !ch.equals(" ")) c.text(ch, x, y, color);
            x += cw;
            if (x > x1) break;
            i = next;
        }
    }
}
