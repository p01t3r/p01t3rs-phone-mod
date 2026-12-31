package dev.p01t3rphone;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * Reads and sends Essential chat messages. Essential has no public API for this, so everything goes through
 * reflection on its own chat manager (gg.essential.network.connectionmanager.chat.ChatManager). Any failure
 * just leaves the phone showing "unavailable"; nothing here may throw into the game.
 */
public final class EssentialBridge {
    public enum Status { MISSING, READY }

    /**
     * One row of the chat list. {@code id} is Essential's channel id, or -1 for a friend you've never messaged
     * (no channel yet; one gets made when you send the first message). {@code with} is the other person in a DM.
     */
    public record Chat(long id, boolean group, String title, List<UUID> members, UUID face, UUID with, int unread, String preview, long lastId) {
    }

    /** One message. {@code media} holds the ids of any pictures in it; {@code at} is when Essential got it (ms, by its own clock). */
    public record Msg(long id, UUID sender, String text, boolean mine, List<String> media, long replyTo, boolean edited, boolean plain, long at) {
    }

    private static Object chatManager, connectionManager;
    private static long nextLookup;
    private static long nextErrorLog;
    private static final Map<String, Method> METHODS = new java.util.concurrent.ConcurrentHashMap<>();

    public static Status status = Status.MISSING;
    public static List<Chat> chats = List.of();
    public static int unreadTotal;
    /** The chat open on the phone's screen right now (-1: none): what arrives in it is read straight away. */
    static volatile long viewing = -1;
    /** Chats you've opened, read up to which message: shown as read straight away, even before Essential catches up. */
    private static final Map<Long, Long> readHere = new java.util.concurrent.ConcurrentHashMap<>();
    public static UUID me;
    /** Friend requests waiting for you (a dot on Contacts). */
    static int incomingRequests;

    private EssentialBridge() {
    }

    // ------------------------------------------------------------------ lookup

    private static Class<?> find(String name) {
        try {
            return Class.forName(name, false, EssentialBridge.class.getClassLoader());
        } catch (Throwable ignored) {
        }
        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            if (cl != null) return Class.forName(name, false, cl);
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Essential loads late and may log in later still, so keep retrying every few seconds until it's there. */
    private static Object chat() {
        if (chatManager != null) return chatManager;
        long now = Util.getMillis();
        if (now < nextLookup) return null;
        nextLookup = now + 3000;
        try {
            Class<?> c = find("gg.essential.Essential");
            if (c == null) return null;
            Object essential = c.getMethod("getInstance").invoke(null);
            Object connection = call(essential, "getConnectionManager");
            Object chat = connection == null ? null : call(connection, "getChatManager");
            if (chat != null) {
                chatManager = chat;
                connectionManager = connection;
            }
            return chat;
        } catch (Throwable t) {
            logOnce("Essential chat isn't reachable", t);
            return null;
        }
    }

    /** Calls a public method by name, picking the overload whose parameter types fit the arguments. */
    static Object call(Object target, String name, Object... args) throws Exception {
        if (target == null) return null;
        Class<?> cls = target.getClass();
        String key = cls.getName() + "#" + name + "/" + args.length + sig(args);
        Method m = METHODS.get(key);
        if (m == null) {
            for (Method c : cls.getMethods()) {
                if (c.getName().equals(name) && c.getParameterCount() == args.length && fits(c.getParameterTypes(), args)) {
                    m = c;
                    break;
                }
            }
            if (m == null) throw new NoSuchMethodException(cls.getName() + "." + name);
            try {
                m.setAccessible(true);
            } catch (Throwable ignored) {
            }
            METHODS.put(key, m);
        }
        return m.invoke(target, args);
    }

    private static String sig(Object[] args) {
        StringBuilder b = new StringBuilder();
        for (Object a : args) b.append(',').append(a == null ? "null" : a.getClass().getSimpleName());
        return b.toString();
    }

    private static boolean fits(Class<?>[] types, Object[] args) {
        for (int i = 0; i < types.length; i++) {
            Class<?> t = types[i];
            Object a = args[i];
            if (t.isPrimitive()) {
                if (a == null) return false;
                if (t == long.class && !(a instanceof Long)) return false;
                if (t == int.class && !(a instanceof Integer)) return false;
                if (t == boolean.class && !(a instanceof Boolean)) return false;
            } else if (a != null && !t.isInstance(a)) {
                return false;
            }
        }
        return true;
    }

    private static void logOnce(String what, Throwable t) {
        long now = Util.getMillis();
        if (now < nextErrorLog) return;
        nextErrorLog = now + 60_000;
        Phone.LOG.warn("{}: {}", what, t.toString());
    }

    private static long num(Object o, long def) {
        return o instanceof Number n ? n.longValue() : def;
    }

    // ------------------------------------------------------------------ reading

    private static UUID clientUuid() {
        try {
            Class<?> u = find("gg.essential.util.UUIDUtil");
            if (u != null) {
                Object id = u.getMethod("getClientUUID").invoke(null);
                if (id instanceof UUID uuid) return uuid;
            }
        } catch (Throwable ignored) {
        }
        return Minecraft.getInstance().getUser().getProfileId();
    }

    /** Rebuilds the chat list. Called from the client tick. */
    public static void refresh() {
        Object chat = chat();
        if (chat == null) {
            status = Status.MISSING;
            chats = List.of();
            unreadTotal = 0;
            return;
        }
        try {
            me = clientUuid();
            Object map = call(chat, "getChannels");
            if (!(map instanceof Map<?, ?> channels)) return;
            List<Chat> out = new ArrayList<>();
            int unread = 0;
            for (Object ch : new ArrayList<>(channels.values())) {
                String type = String.valueOf(call(ch, "getType"));
                boolean group = type.equals("GROUP_DIRECT_MESSAGE");
                if (!group && !type.equals("DIRECT_MESSAGE")) continue;   // skip Essential's announcements
                long id = num(call(ch, "getId"), -1);
                if (id < 0) continue;
                List<UUID> members = new ArrayList<>();
                if (call(ch, "getMembers") instanceof Collection<?> c) {
                    for (Object o : c) if (o instanceof UUID u) members.add(u);
                }
                UUID other = null;
                for (UUID u : members) {
                    if (!u.equals(me)) {
                        other = u;
                        break;
                    }
                }
                int n = (int) Math.max(0, num(call(ch, "getUnreadMessages"), 0));
                // newest loaded message, for the preview line and sort order
                long lastId = -1;
                Object last = null;
                if (call(chat, "getMessages", id) instanceof Map<?, ?> msgs) {
                    for (Map.Entry<?, ?> e : msgs.entrySet()) {
                        long mid = num(e.getKey(), -1);
                        if (mid > lastId) {
                            lastId = mid;
                            last = e.getValue();
                        }
                    }
                }
                String preview = "";
                if (last != null) {
                    String raw = text(last), text = MineFinder.clean(raw);
                    Object sender = call(last, "getSender");
                    if (me != null && me.equals(sender)) n = 0;   // you wrote the newest message: nothing unread (Essential can lag)
                    if (id == viewing && lastId > readHere.getOrDefault(id, -1L)) markRead(id, lastId);   // on screen: read, no pop-up
                    Long r = readHere.get(id);
                    if (r != null && lastId <= r) n = 0;   // opened on the phone: read
                    else if (lastId > 0) Banners.newMessage(id, lastId, sender instanceof UUID s ? s : null, group, raw, n);
                    if (me != null && me.equals(sender)) preview = "You: " + text;
                    else if (group && sender instanceof UUID s) preview = People.name(s) + ": " + text;
                    else preview = text;
                } else {
                    History.wantRecent(id);
                }
                unread += n;
                String title;
                if (group) {
                    Object name = call(ch, "getName");
                    title = name == null || String.valueOf(name).isBlank() ? "Group" : String.valueOf(name);
                } else {
                    title = other == null ? "Chat" : People.name(other);
                }
                out.add(new Chat(id, group, title, List.copyOf(members), other != null ? other : me, group ? null : other, n, preview, lastId));
            }
            // friends you haven't messaged yet have no channel; list them too
            java.util.Set<UUID> haveDm = new java.util.HashSet<>();
            for (Chat c : out) if (c.with() != null) haveDm.add(c.with());
            for (UUID f : friends()) {
                if (haveDm.contains(f) || f.equals(me)) continue;
                out.add(new Chat(-1, false, People.name(f), me == null ? List.of(f) : List.of(me, f), f, f, 0, "", -1));
            }
            out.sort(Comparator.comparingLong(Chat::lastId).reversed().thenComparing(c -> c.title().toLowerCase(Locale.ROOT)));
            chats = List.copyOf(out);
            unreadTotal = unread;
            incomingRequests = relations(Rel.INCOMING).size();
            Banners.primed();
            status = Status.READY;
        } catch (Throwable t) {
            logOnce("Couldn't read Essential chats", t);
        }
    }

    /** Is this player online on Essential? Null if Essential doesn't know. */
    static Boolean online(UUID uuid) {
        if (uuid == null || connectionManager == null) return null;
        try {
            Object st = call(call(connectionManager, "getProfileManager"), "getStatus", uuid);
            return st == null ? null : String.valueOf(st).equals("ONLINE");
        } catch (Throwable t) {
            logOnce("Couldn't read Essential online status", t);
            return null;
        }
    }

    private static long emoteCheckedAt;
    private static boolean emoting;

    /** Is an Essential emote playing (or about to) on our own player? Checked at most every 100 ms. */
    public static boolean emoting() {
        long now = Util.getMillis();
        if (now - emoteCheckedAt < 100) return emoting;
        emoteCheckedAt = now;
        boolean e = false;
        try {
            Class<?> wheel = find("gg.essential.gui.emotes.EmoteWheel");
            if (wheel != null && Boolean.TRUE.equals(wheel.getField("emoteComing").get(null))) e = true;
            if (!e && connectionManager != null && call(call(connectionManager, "getCosmeticsManager"), "getEquippedCosmetics") instanceof Map<?, ?> m) {
                for (Map.Entry<?, ?> en : m.entrySet()) {
                    if (en.getValue() != null && String.valueOf(en.getKey()).toUpperCase(Locale.ROOT).contains("EMOTE")) e = true;
                }
            }
        } catch (Throwable t) {
            logOnce("Couldn't check Essential emotes", t);
        }
        emoting = e;
        return e;
    }

    // ------------------------------------------------------------------ friends (Contacts app)

    enum Rel { FRIENDS, INCOMING, OUTGOING, BLOCKED }

    /** Players in one of Essential's relationship lists. */
    static List<UUID> relations(Rel kind) {
        if (connectionManager == null) return List.of();
        try {
            Object rel = call(connectionManager, "getRelationshipManager");
            String getter = switch (kind) {
                case FRIENDS -> "getFriends";
                case INCOMING -> "getIncomingFriendRequests";
                case OUTGOING -> "getOutgoingFriendRequests";
                case BLOCKED -> "getBlockedByMe";
            };
            if (call(rel, getter) instanceof Map<?, ?> m) {
                List<UUID> out = new ArrayList<>();
                for (Object k : new ArrayList<>(m.keySet())) if (k instanceof UUID u) out.add(u);
                out.sort(Comparator.comparing(u -> People.name(u).toLowerCase(Locale.ROOT)));
                return out;
            }
        } catch (Throwable t) {
            logOnce("Couldn't read Essential friends", t);
        }
        return List.of();
    }

    /** acceptFriend, denyFriend, cancelFriendRequest, removeFriend, unblock, createBlockedRelationship. Toast on the outcome. */
    static void relation(String action, UUID who, String done) {
        if (connectionManager == null) return;
        try {
            Object rel = call(connectionManager, "getRelationshipManager");
            Object r = action.equals("addFriend") ? call(rel, action, who, true) : call(rel, action, who);
            if (r instanceof CompletableFuture<?> f) {
                f.whenComplete((res, err) -> Minecraft.getInstance().execute(() -> {
                    String state = res == null ? "" : String.valueOf(safe(() -> call(res, "getFriendRequestState")));
                    boolean ok = err == null && !state.startsWith("ERROR");
                    PhoneUI.toast(ok ? done : "Couldn't do that");
                }));
            } else {
                PhoneUI.toast(done);
            }
        } catch (Throwable t) {
            logOnce("Couldn't change an Essential friend", t);
            PhoneUI.toast("Couldn't do that");
        }
    }

    private interface Risky {
        Object get() throws Exception;
    }

    private static Object safe(Risky r) {
        try {
            return r.get();
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method outfitsGetter;

    /**
     * Does this player on the server have Essential? Essential's servers tell your game about the cosmetics of
     * every Essential user around you (that's how their Essential icon shows in the tab list); others have none.
     */
    static boolean hasEssential(UUID uuid) {
        try {
            Object conn = Minecraft.getInstance().getConnection();
            if (conn == null || uuid == null) return false;
            if (outfitsGetter == null) {
                for (Method m : conn.getClass().getMethods()) {
                    if (m.getParameterCount() == 0 && m.getName().toLowerCase(Locale.ROOT).contains("ingameequippedoutfitsmanager")) outfitsGetter = m;
                }
                if (outfitsGetter == null) return false;
            }
            Object manager = outfitsGetter.invoke(conn);
            Object state = call(manager, "getVisibleCosmeticsState", uuid);
            Object map = safe(() -> call(state, "getUntracked"));
            if (map == null) map = call(state, "get");
            return map instanceof Map<?, ?> m && !m.isEmpty();
        } catch (Throwable t) {
            logOnce("Couldn't check who has Essential", t);
            return false;
        }
    }

    // ------------------------------------------------------------------ Essential's Friends settings

    private static Object config() throws Exception {
        Class<?> c = find("gg.essential.config.EssentialConfig");
        return c == null ? null : c.getField("INSTANCE").get(null);
    }

    /** Toggles kept as (value, sendToServer) pairs: appearOffline, shareProfileLastOnline, chatFilterWithSource. */
    static Boolean pairSetting(String field) {
        try {
            Object state = call(config(), "get" + Character.toUpperCase(field.charAt(0)) + field.substring(1));
            Object pair = safe(() -> call(state, "getUntracked"));
            if (pair == null) pair = call(state, "get");
            Object first = call(pair, "getFirst");
            return first instanceof Boolean b ? b : null;
        } catch (Throwable t) {
            logOnce("Couldn't read Essential setting " + field, t);
            return null;
        }
    }

    /** Sets one of those and tells Essential's server, exactly as Essential's own switch does. */
    static void setPairSetting(String field, boolean value) {
        try {
            Object state = call(config(), "get" + Character.toUpperCase(field.charAt(0)) + field.substring(1));
            Object pair = Class.forName("kotlin.Pair", true, EssentialBridge.class.getClassLoader())
                    .getConstructor(Object.class, Object.class).newInstance(value, true);
            call(state, "set", pair);
        } catch (Throwable t) {
            logOnce("Couldn't change Essential setting " + field, t);
            PhoneUI.toast("Couldn't change that");
        }
    }

    /** Plain settings: sendServerUpdates, discordRichPresence (Boolean), friendRequestPrivacy (an enum). */
    static Object plainSetting(String name) {
        try {
            return call(config(), "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1));
        } catch (Throwable t) {
            logOnce("Couldn't read Essential setting " + name, t);
            return null;
        }
    }

    static void setPlainSetting(String name, Object value) {
        try {
            call(config(), "set" + Character.toUpperCase(name.charAt(0)) + name.substring(1), value);
        } catch (Throwable t) {
            logOnce("Couldn't change Essential setting " + name, t);
            PhoneUI.toast("Couldn't change that");
        }
    }

    private static Object channel(long id) throws Exception {
        Object opt = call(chatManager, "getChannel", (Long) id);
        return opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
    }

    /** Is this chat muted (no notifications)? */
    static boolean muted(long id) {
        try {
            Object ch = channel(id);
            return ch != null && Boolean.TRUE.equals(call(ch, "isMuted"));
        } catch (Throwable t) {
            return false;
        }
    }

    static void setMuted(long id, boolean muted) {
        try {
            Object ch = channel(id);
            if (ch != null) call(chatManager, "updateMutedState", ch, muted);
        } catch (Throwable t) {
            logOnce("Couldn't mute through Essential", t);
            PhoneUI.toast("Couldn't change that");
        }
    }

    /** Renames a group (Essential keeps names to 64 characters). */
    static void renameGroup(long id, String name) {
        try {
            call(chatManager, "updateChannelInformation", id, name, null);
        } catch (Throwable t) {
            logOnce("Couldn't rename through Essential", t);
            PhoneUI.toast("Couldn't rename");
        }
    }

    static void addToGroup(long id, List<UUID> people) {
        try {
            call(chatManager, "addPlayersToChannel", id, people.toArray(new UUID[0]));
        } catch (Throwable t) {
            logOnce("Couldn't add to an Essential group", t);
            PhoneUI.toast("Couldn't add them");
        }
    }

    /** Takes someone out of a group; yourself to leave it. Essential says so itself if it isn't allowed. */
    static void removeFromGroup(long id, UUID who) {
        try {
            call(chatManager, "removePlayerFromChannel", id, who);
        } catch (Throwable t) {
            logOnce("Couldn't remove from an Essential group", t);
            PhoneUI.toast("Couldn't do that");
        }
    }

    /** New group chat; {@code opened} gets its channel id once Essential has made it. */
    static void createGroup(List<UUID> members, String name, java.util.function.LongConsumer opened) {
        Object chat = chatManager;
        if (chat == null) return;
        try {
            java.util.function.Consumer<Object> cb = opt -> Minecraft.getInstance().execute(() -> {
                Object ch = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
                long id = ch == null ? -1 : num(safe(() -> call(ch, "getId")), -1);
                if (id >= 0) opened.accept(id);
                else PhoneUI.toast("Couldn't make the group");
            });
            call(chat, "createGroupDM", members.toArray(new UUID[0]), name == null || name.isBlank() ? null : name, cb);
        } catch (Throwable t) {
            logOnce("Couldn't make an Essential group", t);
            PhoneUI.toast("Couldn't make the group");
        }
    }

    private static List<UUID> friends() {
        try {
            Object rel = call(connectionManager, "getRelationshipManager");
            if (call(rel, "getFriends") instanceof Map<?, ?> m) {
                List<UUID> out = new ArrayList<>();
                for (Object k : new ArrayList<>(m.keySet())) if (k instanceof UUID u) out.add(u);
                return out;
            }
        } catch (Throwable t) {
            logOnce("Couldn't read Essential friends", t);
        }
        return List.of();
    }

    /** Asks Essential to open a DM channel with a friend; it shows up in the chat list once the server answers. */
    static void createDm(UUID friend) {
        Object chat = chatManager;
        if (chat == null) return;
        try {
            String name = People.name(friend);
            call(chat, "createDM", friend, name.equals("...") ? null : name, null);
        } catch (Throwable t) {
            logOnce("Couldn't start an Essential chat", t);
        }
    }

    /** Plain text of one message, or a short stand-in for pictures, skins and the like. */
    static String text(Object message) {
        try {
            Object content = call(message, "getContent");
            if (content instanceof String s) return s;
            if (content == null) return "";
            String type = String.valueOf(call(content, "getType"));
            switch (type) {
                case "PLAIN": {
                    Object t = null;
                    try {
                        t = call(content, "getText");
                    } catch (Throwable ignored) {
                    }
                    if (t == null) t = call(content, "getUnfilteredText");
                    return t == null ? "" : String.valueOf(t);
                }
                case "MEDIA":
                    return "Sent a picture";
                case "SKIN":
                    return "Sent a skin";
                case "SPS_INVITE":
                    return "[World Invite]";
                case "SERVER_INVITE":
                    return "[Server Invite]";
                default: {   // anything else, in title case: SOME_TYPE -> [Some Type]
                    StringBuilder b = new StringBuilder("[");
                    for (String w : type.toLowerCase(Locale.ROOT).split("_")) {
                        if (w.isEmpty()) continue;
                        if (b.length() > 1) b.append(' ');
                        b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
                    }
                    return b.append(']').toString();
                }
            }
        } catch (Throwable t) {
            return "";
        }
    }

    private static List<String> mediaIds(Object message) {
        try {
            Object content = call(message, "getContent");
            if (content != null && "MEDIA".equals(String.valueOf(call(content, "getType")))
                    && call(content, "getMediaIds") instanceof Collection<?> ids) {
                List<String> out = new ArrayList<>();
                for (Object o : ids) if (o != null) out.add(String.valueOf(o));
                return out;
            }
        } catch (Throwable ignored) {
        }
        return List.of();
    }

    private static String mediaBase;

    /** Download address of a picture, the same one Essential's chat uses ({media gateway}/{id}/redirect). */
    static String mediaUrl(String mediaId) {
        try {
            if (mediaBase == null) {
                Object gateway = call(connectionManager, "getGatewayService", "media");
                Object base = gateway == null ? null : callSuspend(gateway, "baseUrl", 15_000);
                if (base == null) return null;
                String b = String.valueOf(base);
                mediaBase = b.endsWith("/") ? b : b + "/";
            }
            return mediaBase + java.net.URLEncoder.encode(mediaId, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20") + "/redirect";
        } catch (Throwable t) {
            logOnce("Couldn't find Essential's picture address", t);
            return null;
        }
    }

    /**
     * Uploads a picture from disk and shares it into a chat, through Essential's own screenshot sharing
     * (it shows its usual upload toast). Must be called on the main thread.
     */
    static boolean sharePicture(long channelId, java.nio.file.Path file) {
        Object chat = chatManager;
        if (chat == null || connectionManager == null) return false;
        try {
            Object opt = call(chat, "getChannel", (Long) channelId);
            Object channel = opt instanceof java.util.Optional<?> o ? o.orElse(null) : null;
            if (channel == null) return false;
            Object shots = call(connectionManager, "getScreenshotManager");
            call(shots, "uploadAndShareLinkToChannels", List.of(channel), file);
            return true;
        } catch (Throwable t) {
            logOnce("Couldn't share the picture through Essential", t);
            return false;
        }
    }

    /**
     * Calls a Kotlin {@code suspend} function (compiled with a trailing Continuation parameter) and waits for its
     * result. Only for background threads: it blocks until the coroutine finishes or the timeout passes.
     */
    static Object callSuspend(Object target, String name, long timeoutMs, Object... args) throws Exception {
        Method m = null;
        for (Method c : target.getClass().getMethods()) {
            Class<?>[] p = c.getParameterTypes();
            if (c.getName().equals(name) && p.length == args.length + 1 && p[p.length - 1].getName().equals("kotlin.coroutines.Continuation")) {
                m = c;
                break;
            }
        }
        if (m == null) throw new NoSuchMethodException(target.getClass().getName() + "." + name + " (suspend)");
        try {
            m.setAccessible(true);
        } catch (Throwable ignored) {
        }
        Class<?> contType = m.getParameterTypes()[args.length];
        ClassLoader cl = contType.getClassLoader();
        Object context = Class.forName("kotlin.coroutines.EmptyCoroutineContext", true, cl).getField("INSTANCE").get(null);
        CompletableFuture<Object> done = new CompletableFuture<>();
        Object continuation = java.lang.reflect.Proxy.newProxyInstance(cl, new Class<?>[]{contType}, (proxy, method, a) -> switch (method.getName()) {
            case "getContext" -> context;
            case "resumeWith" -> {
                Object r = a[0];
                if (r != null && r.getClass().getName().equals("kotlin.Result$Failure")) {
                    java.lang.reflect.Field f = r.getClass().getDeclaredField("exception");
                    f.setAccessible(true);
                    done.completeExceptionally((Throwable) f.get(r));
                } else {
                    done.complete(r);
                }
                yield null;
            }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == a[0];
            case "toString" -> "p01t3rphone continuation";
            default -> null;
        });
        Object[] all = java.util.Arrays.copyOf(args, args.length + 1);
        all[args.length] = continuation;
        Object r = m.invoke(target, all);
        Object suspended = Class.forName("kotlin.coroutines.intrinsics.CoroutineSingletons", true, cl).getField("COROUTINE_SUSPENDED").get(null);
        if (r != suspended) return r;
        return done.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /** Messages of one chat, oldest first. */
    public static List<Msg> messages(long channelId) {
        Object chat = chatManager;
        if (chat == null) return List.of();
        try {
            if (!(call(chat, "getMessages", channelId) instanceof Map<?, ?> msgs)) return List.of();
            List<Msg> out = new ArrayList<>(msgs.size());
            for (Object m : new ArrayList<>(msgs.values())) {
                long id = num(call(m, "getId"), -1);
                Object s = call(m, "getSender");
                UUID sender = s instanceof UUID u ? u : null;
                long reply = num(safe(() -> call(m, "getReplyTargetId")), -1);
                boolean edited = safe(() -> call(m, "getLastEditTime")) != null;
                Object content = safe(() -> call(m, "getContent"));
                boolean plain = content != null && "PLAIN".equals(String.valueOf(safe(() -> call(content, "getType"))));
                out.add(new Msg(id, sender, text(m), sender != null && sender.equals(me), mediaIds(m), reply, edited, plain, num(safe(() -> call(m, "getCreatedAt")), 0)));
            }
            out.sort(Comparator.comparingLong(Msg::id));
            return out;
        } catch (Throwable t) {
            logOnce("Couldn't read Essential messages", t);
            return List.of();
        }
    }

    // ------------------------------------------------------------------ actions

    /** Send as a reply to another message (Essential shows the quote above it). */
    public static boolean sendReply(long channelId, String text, long replyTo) {
        Object chat = chatManager;
        if (chat == null) return false;
        try {
            call(chat, "sendMessage", channelId, text, (Long) replyTo, sent(channelId, text));
            return true;
        } catch (Throwable t) {
            logOnce("Couldn't send a reply through Essential", t);
            return false;
        }
    }

    /** Change the text of one of your messages; Essential marks it as edited. */
    public static void editMessage(long channelId, long messageId, String text) {
        Object chat = chatManager;
        if (chat == null) return;
        try {
            java.util.function.Consumer<Object> cb = ok -> Minecraft.getInstance().execute(() -> {
                if (!Boolean.TRUE.equals(ok)) PhoneUI.toast("Couldn't edit");
            });
            call(chat, "editMessage", channelId, messageId, text, cb);
        } catch (Throwable t) {
            logOnce("Couldn't edit through Essential", t);
            PhoneUI.toast("Couldn't edit");
        }
    }

    public static void deleteMessage(long channelId, long messageId) {
        Object chat = chatManager;
        if (chat == null) return;
        try {
            call(chat, "deleteMessage", channelId, messageId);
        } catch (Throwable t) {
            logOnce("Couldn't delete through Essential", t);
            PhoneUI.toast("Couldn't delete");
        }
    }

    public static boolean send(long channelId, String text) {
        Object chat = chatManager;
        if (chat == null) return false;
        try {
            call(chat, "sendMessage", channelId, text, (Long) null, sent(channelId, text));
            return true;
        } catch (Throwable t) {
            logOnce("Couldn't send through Essential", t);
            return false;
        }
    }

    /** Essential's answer to a sent message: if its server turned it down, say so (it would just vanish). */
    private static java.util.function.Consumer<Object> sent(long channelId, String text) {
        return answer -> {
            Object packet = answer instanceof java.util.Optional<?> o ? o.orElse(null) : answer;
            if (packet != null && !packet.getClass().getSimpleName().equals("ResponseActionPacket")) return;   // the message itself: sent
            if (packet != null && Boolean.TRUE.equals(safe(() -> call(packet, "isSuccessful")))) return;
            Object why = packet == null ? null : safe(() -> call(packet, "getErrorMessage"));
            Minecraft.getInstance().execute(() -> PhoneUI.sendFailed(channelId, text, why instanceof String s && !s.isBlank() ? s : null));
        };
    }

    public static void markRead(long channelId, long lastMessageId) {
        readHere.merge(channelId, lastMessageId, Math::max);
        Object chat = chatManager;
        if (chat == null) return;
        try {
            call(chat, "setLastReadMessage", channelId, (Long) lastMessageId);
        } catch (Throwable t) {
            logOnce("Couldn't mark Essential chat read", t);
        }
    }

    /**
     * Essential skips marking read when it thinks the chat is already read up to that message, even if it still
     * counts it as unread. Clearing and setting the read position again makes it recount (to 0) and tell its server.
     */
    public static void forceRead(long channelId, long lastMessageId) {
        Object chat = chatManager;
        if (chat == null) return;
        try {
            call(chat, "setLastReadMessage", channelId, (Long) null);
            call(chat, "setLastReadMessage", channelId, (Long) lastMessageId);
        } catch (Throwable t) {
            logOnce("Couldn't mark Essential chat read", t);
        }
    }

    static void requestRecent(long channelId) {
        Object chat = chatManager;
        if (chat == null) return;
        try {
            call(chat, "retrieveRecentMessageHistory", channelId, null);
        } catch (Throwable t) {
            logOnce("Couldn't load Essential chat history", t);
        }
    }

    static void requestOlder(long channelId, long beforeId) {
        Object chat = chatManager;
        if (chat == null) return;
        try {
            call(chat, "retrieveMessageHistory", channelId, (Long) beforeId, null, null);
        } catch (Throwable t) {
            logOnce("Couldn't load older Essential messages", t);
        }
    }

    /** Essential's own name lookup (cached by Essential). */
    @SuppressWarnings("unchecked")
    static CompletableFuture<String> lookupName(UUID uuid) {
        try {
            Class<?> u = find("gg.essential.util.UUIDUtil");
            if (u == null) return null;
            Object f = u.getMethod("getName", UUID.class).invoke(null, uuid);
            return f instanceof CompletableFuture<?> cf ? (CompletableFuture<String>) cf : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Forget the chat manager, e.g. after Essential reconnects with a new one. */
    static void reset() {
        chatManager = null;
        connectionManager = null;
        nextLookup = 0;
    }
}
