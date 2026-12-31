package dev.p01t3rphone;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Util;

/**
 * Phone calls through Simple Voice Chat groups, by reflection (no hard dependency):
 * calling someone makes a password-protected voice chat group and sends them Simple Voice Chat's own invite;
 * their phone rings from that invite, and answering runs the invite's join command. Hanging up leaves the group.
 */
public final class VoiceBridge {
    record Player(UUID uuid, String name, UUID group) {
    }

    record Invite(String from, String joinCommand, long at) {
    }

    /** A voice chat group on this server that anyone can see (Simple Voice Chat's "join group" list). */
    record VGroup(UUID id, String name, boolean password) {
    }

    enum CallState { IDLE, STARTING, RINGING, CONNECTED }

    static CallState state = CallState.IDLE;
    static Player callee;                 // who we're calling / talking to
    static long since;                    // when the current state began
    static Invite incoming;               // someone calling us
    private static String inviteTo;       // waiting for our group to exist before inviting this player
    static String password;               // the call's group password (ours, or the one we joined with)
    private static String heardPassword;   // last PIN/password someone sent us by /msg
    private static String heardFrom;       // who sent it (null if we couldn't tell)
    private static long heardAt;
    private static final java.util.regex.Pattern KEYWORD = java.util.regex.Pattern.compile("(?i)\\b(?:pin|password|pass|pw|code)\\b(?:\\s*(?:is|=|:|-)\\s*|\\s+)(\\S+)");
    private static final java.util.regex.Pattern DIGITS = java.util.regex.Pattern.compile("(?<!\\d)(\\d{4,8})(?!\\d)");
    private static final java.util.regex.Pattern PLUGIN_WHISPER = java.util.regex.Pattern.compile("(?i)^\\[?(\\w{1,16}) (?:whispers to you|-> (?:me|you))\\]?:? ?(.*)$");
    private static boolean adopted;      // a group joined from Simple Voice Chat's own menu (not started by the phone)
    private static long leftAt;          // when we last left a group: don't mistake the old group for a new one
    private static final java.util.regex.Pattern PASSWORD = java.util.regex.Pattern.compile("(?i)call (?:password|pin): ?(\\S+)");
    private static long nextErrorLog;

    private VoiceBridge() {
    }

    static boolean installed() {
        return FabricLoader.getInstance().isModLoaded("voicechat");
    }

    static void init() {
        if (!installed()) return;
        // system messages (the invite itself) come through ChatListenerMixin / ChatComponentMixin
        // /msg to us (PINs, join requests) comes through ChatListenerMixin too
    }

    private static java.lang.reflect.Method mouseEvent;
    private static boolean mouseBroken;

    /**
     * A mouse button the phone took (with the cursor free): voice chat still hears it, so push to talk on a side
     * button works with the phone out. It listens at the very start of the game's click handling, which the phone may
     * have cut short before it got there.
     */
    public static void mouse(Object buttonInfo, int action) {
        if (mouseBroken || !installed()) return;
        try {
            Object ev = cls("de.maxhenkel.voicechat.events.InputEvents").getField("MOUSE_KEY").get(null);
            Object invoker = ((net.fabricmc.fabric.api.event.Event<?>) ev).invoker();
            if (mouseEvent == null) mouseEvent = cls("de.maxhenkel.voicechat.intercompatibility.ClientCompatibilityManager$MouseEvent")
                    .getMethod("onMouseEvent", buttonInfo.getClass(), int.class);
            mouseEvent.invoke(invoker, buttonInfo, action);
        } catch (Throwable t) {
            mouseBroken = true;
        }
    }

    private static Class<?> cls(String name) throws ClassNotFoundException {
        return Class.forName(name, true, VoiceBridge.class.getClassLoader());
    }

    private static Object states() throws Exception {
        return cls("de.maxhenkel.voicechat.voice.client.ClientManager").getMethod("getPlayerStateManager").invoke(null);
    }

    private static Object call(Object target, String name, Object... args) throws Exception {
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length) return m.invoke(target, args);
        }
        throw new NoSuchMethodException(name);
    }

    private static void log(String what, Throwable t) {
        long now = Util.getMillis();
        if (now < nextErrorLog) return;
        nextErrorLog = now + 60_000;
        Phone.LOG.warn("{}: {}", what, t.toString());
    }

    /** Is voice chat connected right now? */
    static boolean connected() {
        if (!installed()) return false;
        try {
            Object s = states();
            return s != null && !(Boolean) call(s, "isDisconnected");
        } catch (Throwable t) {
            return false;
        }
    }

    /** Other players on this server who have voice chat. */
    static List<Player> players() {
        List<Player> out = new ArrayList<>();
        if (!installed()) return out;
        try {
            Object list = call(states(), "getPlayerStates", false);
            if (list instanceof Collection<?> c) {
                for (Object ps : c) {
                    if ((Boolean) call(ps, "isDisconnected")) continue;
                    Object g = call(ps, "getGroup");
                    out.add(new Player((UUID) call(ps, "getUuid"), String.valueOf(call(ps, "getName")), g instanceof UUID u ? u : null));
                }
            }
        } catch (Throwable t) {
            log("Couldn't read voice chat players", t);
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** Every group the server lists (hidden ones left out), by name. */
    static List<VGroup> groups() {
        List<VGroup> out = new ArrayList<>();
        if (!installed()) return out;
        try {
            Object gm = cls("de.maxhenkel.voicechat.voice.client.ClientManager").getMethod("getGroupManager").invoke(null);
            if (call(gm, "getGroups") instanceof Collection<?> c) {
                for (Object g : c) {
                    if ((Boolean) call(g, "isHidden")) continue;
                    out.add(new VGroup((UUID) call(g, "getId"), String.valueOf(call(g, "getName")), (Boolean) call(g, "hasPassword")));
                }
            }
        } catch (Throwable t) {
            log("Couldn't read voice chat groups", t);
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    private static java.util.regex.Pattern inviteText;

    /** "X invited you to the group Y. [ACCEPT]" in whatever language the game is set to (from voice chat's own text). */
    private static java.util.regex.Pattern inviteText() {
        if (inviteText != null) return inviteText;
        String tpl = net.minecraft.locale.Language.getInstance().getOrDefault("message.voicechat.invite", "%s invited you to the group %s. %s");
        String[] parts = tpl.split("%(?:\\d+\\$)?s", -1);
        StringBuilder re = new StringBuilder("(?i)");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) re.append(i < 3 ? "(.+?)" : ".*");
            String part = parts[i].trim();
            re.append("\\s*");
            if (!part.isEmpty()) re.append(java.util.regex.Pattern.quote(part)).append("\\s*");
        }
        inviteText = java.util.regex.Pattern.compile(re.toString());
        return inviteText;
    }

    /** Every group the client knows about, hidden ones too. */
    static List<VGroup> groupsIncludingHidden() {
        List<VGroup> out = new ArrayList<>();
        try {
            Object gm = cls("de.maxhenkel.voicechat.voice.client.ClientManager").getMethod("getGroupManager").invoke(null);
            if (call(gm, "getGroups") instanceof Collection<?> c) {
                for (Object g : c) out.add(new VGroup((UUID) call(g, "getId"), String.valueOf(call(g, "getName")), (Boolean) call(g, "hasPassword")));
            }
        } catch (Throwable t) {
            log("Couldn't read voice chat groups", t);
        }
        return out;
    }

    /** Joins a listed group (password null if it has none). It then shows as a call, like any group you're in. */
    static void joinGroup(VGroup g, String pw) {
        try {
            send(cls("de.maxhenkel.voicechat.net.JoinGroupPacket").getConstructor(UUID.class, String.class).newInstance(g.id(), pw));
            password = pw;
            if (pw != null) groupPins.put(g.id(), pw);
        } catch (Throwable t) {
            log("Couldn't join a voice chat group", t);
            PhoneUI.toast("Couldn't join");
        }
    }

    static UUID myGroup() {
        try {
            Object g = call(states(), "getGroupID");
            return g instanceof UUID u ? u : null;
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean muted() {
        try {
            return (Boolean) call(states(), "isMuted");
        } catch (Throwable t) {
            return false;
        }
    }

    static void setMuted(boolean m) {
        try {
            call(states(), "setMuted", m);
        } catch (Throwable t) {
            log("Couldn't mute voice chat", t);
        }
    }

    private static void send(Object packet) throws Exception {
        Class<?> net = cls("de.maxhenkel.voicechat.net.ClientServerNetManager");
        for (Method m : net.getMethods()) {
            if (m.getName().equals("sendToServer") && m.getParameterCount() == 1) {
                m.invoke(null, packet);
                return;
            }
        }
        throw new NoSuchMethodException("sendToServer");
    }

    // ------------------------------------------------------------------ calling

    static void call(Player p) {
        if (state != CallState.IDLE) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (myGroup() != null) send(cls("de.maxhenkel.voicechat.net.LeaveGroupPacket").getConstructor().newInstance());
            Class<?> typeCls = cls("de.maxhenkel.voicechat.api.Group$Type");
            Object normal = typeCls.getField("NORMAL").get(null);
            password = String.format(java.util.Locale.ROOT, "%04d", new java.security.SecureRandom().nextInt(10_000));   // 4-digit PIN
            Object packet = cls("de.maxhenkel.voicechat.net.CreateGroupPacket").getConstructor(String.class, String.class, typeCls)
                    .newInstance("Call " + mc.getUser().getName(), password, normal);
            send(packet);
            callee = p;
            inviteTo = p.name;
            state = CallState.STARTING;
            since = Util.getMillis();
        } catch (Throwable t) {
            log("Couldn't start a voice chat call", t);
            PhoneUI.toast("Couldn't start the call");
        }
    }

    /** Simple Voice Chat's invite, plus the password by /msg (in case their client can't use the invite's button). */
    private static void sendInvite(String name) {
        var conn = Minecraft.getInstance().getConnection();
        if (conn == null) return;
        Phone.LOG.info("Phone: inviting {} to voice group {}", name, myGroup());
        conn.sendCommand("voicechat invite " + name);
        if (password != null) conn.sendCommand("msg " + name + " Call PIN: " + password);
    }

    /** During a call: bring someone else in. */
    static void invite(Player p) {
        if (state == CallState.IDLE || p == null) return;
        sendInvite(p.name);
        PhoneUI.toast("Invited " + p.name);
    }

    static void hangUp() {
        try {
            if (myGroup() != null) send(cls("de.maxhenkel.voicechat.net.LeaveGroupPacket").getConstructor().newInstance());
        } catch (Throwable t) {
            log("Couldn't leave the voice chat group", t);
        }
        state = CallState.IDLE;
        callee = null;
        inviteTo = null;
        password = null;
        adopted = false;
        joinRequest = null;
        leftAt = Util.getMillis();
    }

    static void answer() {
        Invite in = incoming;
        incoming = null;
        if (in == null) return;
        var conn = Minecraft.getInstance().getConnection();
        if (conn == null) return;
        String cmd = in.joinCommand.startsWith("/") ? in.joinCommand.substring(1) : in.joinCommand;
        if (cmd.startsWith("group:")) {   // invite with no join button: find the group by name now
            String name = cmd.substring(6);
            cmd = null;
            for (VGroup g : groupsIncludingHidden()) if (g.name().equalsIgnoreCase(name)) cmd = "voicechat join " + g.id();
            if (cmd == null) {
                PhoneUI.toast("Click ACCEPT in chat");
                return;
            }
        }
        String[] parts = cmd.trim().split(" +");   // voicechat join <group> [password]
        if (parts.length >= 4) {
            password = parts[3];
        } else if (heardPassword != null && Util.getMillis() - heardAt < 120_000 && (heardFrom == null || in.from.toLowerCase(java.util.Locale.ROOT).contains(heardFrom.toLowerCase(java.util.Locale.ROOT)))) {
            password = heardPassword;   // the invite came without one: use the password they sent by /msg
            cmd = cmd.trim() + " " + password;
        }
        if (!JOIN_COMMAND.matcher(cmd).matches()) return;
        conn.sendCommand(cmd);
        rememberPin(parts.length >= 3 ? parts[2] : null, password);
        callee = new Player(null, in.from, null);
        state = CallState.CONNECTED;
        since = Util.getMillis();
    }

    static void decline() {
        incoming = null;
    }

    /** Moves the call along: invite once our group exists, notice when they join or everyone leaves. */
    static void tick() {
        if (!installed()) return;
        if (incoming != null && Util.getMillis() - incoming.at > 45_000) {   // stopped ringing
            Banners.keep(PhoneUI.Page.CALLS, null, incoming.from(), "Missed call");
            incoming = null;
        }
        ring(Util.getMillis());
        UUID group = myGroup();
        long now = Util.getMillis();
        if (state == CallState.IDLE) {
            // joined a group some other way (Simple Voice Chat's menu, a command...): that's a call too
            if (group != null && now - leftAt > 3000) {
                state = CallState.CONNECTED;
                adopted = true;
                callee = null;
                incoming = null;   // e.g. they took the call with the invite's chat button instead
                since = now;
            }
            return;
        }
        switch (state) {
            case STARTING -> {
                if (group != null && inviteTo != null) {
                    sendInvite(inviteTo);
                    inviteTo = null;
                    state = CallState.RINGING;
                    since = now;
                } else if (now - since > 8000) {
                    PhoneUI.toast("Couldn't start the call");
                    hangUp();
                }
            }
            case RINGING -> {
                if (group == null) {
                    hangUp();
                } else if (callee != null && players().stream().anyMatch(p -> p.uuid.equals(callee.uuid) && group.equals(p.group))) {
                    state = CallState.CONNECTED;
                    since = now;
                } else if (now - since > 45_000) {
                    PhoneUI.toast("No answer");
                    hangUp();
                }
            }
            case CONNECTED -> {
                if (group == null) {   // we left (or got removed), or the join never went through
                    if (adopted || now - since > 4000) {
                        state = CallState.IDLE;
                        callee = null;
                        adopted = false;
                        leftAt = now;
                    }
                } else if (adopted) {
                    // their own group: stay in it even when alone (only End or their menu leaves)
                } else if (now - since > 3000 && players().stream().noneMatch(p -> group.equals(p.group))) {
                    PhoneUI.toast("Call ended");   // everyone else left
                    hangUp();
                }
            }
            default -> {
            }
        }
    }

    /** A server message: maybe a voice chat invite or a PIN. Called from the chat mixins (possibly twice per message). */
    public static void systemMessage(Component message) {
        if (!installed() || message == null) return;
        try {
            String plain = message.getString();
            if (plain.toLowerCase(java.util.Locale.ROOT).contains("invite")) Phone.LOG.info("Phone: server message: {}", plain);
            onMessage(message);
        } catch (Throwable t) {
            log("Couldn't read a voice chat message", t);
        }
    }

    /** The only command an invite's button may run when you accept: joining a voice chat group, nothing else a server might put there. */
    private static final java.util.regex.Pattern JOIN_COMMAND = java.util.regex.Pattern.compile("/?voicechat join \\S.*");
    private static final java.util.regex.Pattern JOIN_TEXT = java.util.regex.Pattern.compile(
            "/?voicechat join [0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?: \\S+)?");

    // ------------------------------------------------------------------ joining locked groups by tapping them

    private static final String JOIN_REQUEST = "(Request by phone mod)";
    private static final String OLD_JOIN_REQUEST = "(join request)";   // what earlier versions sent
    private static final java.util.Map<UUID, String> groupPins = new java.util.HashMap<>();
    private static final java.util.Map<String, String> pinsFrom = new java.util.HashMap<>();   // player name -> last PIN they sent
    private static UUID awaiting;            // group we asked to join
    private static long awaitingUntil;
    static String joinRequest;               // someone asking to join our call (shown on the call screen)

    private static void rememberPin(String groupId, String pin) {
        if (groupId == null || pin == null) return;
        try {
            groupPins.put(UUID.fromString(groupId), pin);
        } catch (IllegalArgumentException ignored) {
        }
    }

    /** A PIN we already know for this group: used before, or sent by /msg by the player whose call it is. */
    static String knownPin(VGroup g) {
        String pin = groupPins.get(g.id());
        String owner = owner(g);
        if (pin == null && owner != null) pin = pinsFrom.get(owner.toLowerCase(java.util.Locale.ROOT));
        return pin;
    }

    /** Groups made by the phone are called "Call <name>": that player can let us in. */
    static String owner(VGroup g) {
        return g.name().startsWith("Call ") && g.name().length() > 5 ? g.name().substring(5).trim() : null;
    }

    /** Tap a locked group: join with a PIN we know, else ask its owner by /msg (their phone invites us back). */
    static boolean tapLockedGroup(VGroup g) {
        String pin = knownPin(g);
        if (pin != null) {
            joinGroup(g, pin);
            return true;
        }
        String owner = owner(g);
        var conn = Minecraft.getInstance().getConnection();
        if (owner == null || conn == null) return false;
        conn.sendCommand("msg " + owner + " Can I join your call? " + JOIN_REQUEST);   // "Can I join your call? (Request by phone mod)"
        awaiting = g.id();
        awaitingUntil = Util.getMillis() + 45_000;
        PhoneUI.toast("Asking " + owner + "...");
        return true;
    }

    /** Someone asked to join our call: friends are let in straight away, anyone else waits for Allow. */
    private static void onJoinRequest(String from, UUID uuid) {
        if (state == CallState.IDLE || from == null) return;
        boolean friend = uuid != null && EssentialBridge.relations(EssentialBridge.Rel.FRIENDS).contains(uuid);
        if (friend) {
            sendInvite(from);
            PhoneUI.toast(from + " is joining");
        } else {
            joinRequest = from;
        }
    }

    static void allowJoin() {
        if (joinRequest != null) sendInvite(joinRequest);
        joinRequest = null;
    }

    static void denyJoin() {
        joinRequest = null;
    }

    public static void whisperReceived(String body, String from, UUID uuid) {
        if (!installed()) return;
        try {
            whisper(body, from, uuid);
        } catch (Throwable t) {
            log("Couldn't read a /msg", t);
        }
    }

    /** A /msg to us: a join request, or a PIN. */
    private static void whisper(String body, String from, UUID uuid) {
        if (body != null && (body.contains(JOIN_REQUEST) || body.contains(OLD_JOIN_REQUEST))) {
            onJoinRequest(from, uuid);
            return;
        }
        hearPin(body, from);
    }

    /** A /msg body: "pin 1234", "password: abc", or just a 4-8 digit number counts as the call's PIN. */
    private static void hearPin(String body, String from) {
        if (body == null) return;
        String pin = null;
        var k = KEYWORD.matcher(body);
        if (k.find()) pin = k.group(1).replaceAll("[.,!?]+$", "");
        else {
            var d = DIGITS.matcher(body);
            if (d.find()) pin = d.group(1);
        }
        if (pin == null || pin.isEmpty() || pin.equals(password)) return;
        heardPassword = pin;
        heardFrom = from;
        heardAt = Util.getMillis();
        if (from != null) pinsFrom.put(from.toLowerCase(java.util.Locale.ROOT), pin);
    }

    /** Is there a PIN waiting for this incoming call? */
    static boolean pinReady() {
        Invite in = incoming;
        if (in == null) return false;
        String[] parts = in.joinCommand.trim().split(" +");
        if (parts.length >= 4) return true;   // the invite carries it already
        return heardPassword != null && Util.getMillis() - heardAt < 120_000 && (heardFrom == null || in.from.toLowerCase(java.util.Locale.ROOT).contains(heardFrom.toLowerCase(java.util.Locale.ROOT)));
    }

    /** Simple Voice Chat's invite message ("X invited you to group Y [Accept]") rings the phone. */
    private static void onMessage(Component message) {
        String plain = message.getString();
        var m = PASSWORD.matcher(plain);
        if (m.find()) {   // "<name> whispers to you: Call password: xyz" (wording depends on the server)
            if (!m.group(1).equals(password)) {   // not the echo of our own /msg
                heardPassword = m.group(1);
                heardFrom = null;
                heardAt = Util.getMillis();
            }
            return;
        }
        var w = PLUGIN_WHISPER.matcher(plain);   // servers whose /msg arrives as a system message
        if (w.find()) {
            whisper(w.group(2), w.group(1), null);
            return;
        }
        String[] command = {null};
        Platform.P.visit(message, (Style style, String text) -> {   // the [ACCEPT] button's command, wherever it sits in the message
            String cmd = style.getClickEvent() instanceof ClickEvent.RunCommand rc ? rc.command()
                    : style.getClickEvent() instanceof ClickEvent.SuggestCommand sc ? sc.command() : null;
            if (cmd != null && JOIN_COMMAND.matcher(cmd).matches()) command[0] = cmd;
        });
        if (command[0] == null) {   // some servers print the join command as text instead
            var j = JOIN_TEXT.matcher(plain);
            if (j.find()) command[0] = j.group();
        }
        String lower = plain.toLowerCase(java.util.Locale.ROOT);
        String textFrom = null;
        java.util.regex.Matcher im = command[0] == null ? inviteText().matcher(plain) : null;
        if (im != null && im.find()) {
            // the [ACCEPT] button got lost on the way (chat plugins often re-send messages as plain text):
            // find the group by its name in Simple Voice Chat's group list instead
            String before = im.group(1).trim();
            textFrom = before.contains(" ") ? before.substring(before.lastIndexOf(' ') + 1) : before;
            String name = im.group(2).replaceAll("\\s*\\[[^\\]]*\\]\\s*$", "").trim();
            if (name.endsWith(".")) name = name.substring(0, name.length() - 1).trim();
            for (VGroup g : groupsIncludingHidden()) if (g.name().equalsIgnoreCase(name)) command[0] = "voicechat join " + g.id();
            Phone.LOG.info("Phone: invite without a join button, group '{}' {}", name, command[0] == null ? "not found yet" : "found");
            if (command[0] == null) command[0] = "group:" + name;   // ring anyway; the group is looked up again on Accept
        }
        if (command[0] == null) {
            if (lower.contains("invited you")) Phone.LOG.info("Phone: an invite-like message had no join button: {}", plain);
            return;
        }
        if (incoming != null && incoming.joinCommand.equals(command[0]) && Util.getMillis() - incoming.at < 5000) return;   // same invite seen twice
        String from;
        if (textFrom != null && !textFrom.isBlank()) {
            from = textFrom.replaceAll("^[<\\[]+|[>\\]:]+$", "");
        } else
        if (message.getContents() instanceof TranslatableContents tc && tc.getKey().contains("voicechat.invite") && tc.getArgs().length > 0) {
            Object a = tc.getArgs()[0];
            from = a instanceof Component c ? c.getString() : String.valueOf(a);
        } else {
            String[] words = message.getString().split(" ", 2);
            from = words.length > 0 && !words[0].isBlank() ? words[0] : "Someone";
        }
        incoming = new Invite(from, command[0], Util.getMillis());
        if (awaiting != null && Util.getMillis() < awaitingUntil && command[0].contains(awaiting.toString())) {
            // the invite we asked for (tapped a locked group): join straight away, no ringing
            awaiting = null;
            answer();
            PhoneUI.open(PhoneUI.Page.CALLS);
            return;
        }
        nextRing = 0;
        Phone.LOG.info("Voice chat call from {}", from);
        try {
            UUID face = null;
            for (Player p : players()) if (p.name().equalsIgnoreCase(from)) face = p.uuid();
            Banners.call(from, face);
        } catch (Throwable t) {
            log("Couldn't show the call banner", t);
        }
    }

    private static long nextRing;
    private static int ringCount;

    /** A bell ring every 1.5 seconds while a call is waiting, whether the phone is out or not. */
    private static void ring(long now) {
        if (incoming == null || now < nextRing) return;
        nextRing = now + 1500;
        float pitch = ringCount++ % 2 == 0 ? 1.0F : 1.26F;
        Sfx.play("block.note_block.bell", pitch, 0.7F);
    }

    static void reset() {
        state = CallState.IDLE;
        callee = null;
        incoming = null;
        inviteTo = null;
        password = null;
        adopted = false;
    }
}
