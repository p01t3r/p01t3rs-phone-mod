package dev.p01t3rphone;

import dev.p01t3rearth.Mon;
import dev.p01t3rearth.Player;
import dev.p01t3rearth.Save;
import dev.p01t3rearth.Trade;
import dev.p01t3rearth.Trade.State;
import dev.p01t3rphone.EssentialBridge.Chat;
import dev.p01t3rphone.EssentialBridge.Msg;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Trades with friends, through Essential DMs like chess (no server needed). Four messages: asking (with your mob), an
 * offer back (with theirs), and then a yes from whoever asked, or a no from either. Both phones read the same messages
 * in the same order, so they always agree on whether it went through: only once the yes is in the chat, with no no before
 * it. An old save put back reads them again and the trade happens again, so a mob can't be kept and given away.
 */
public final class EarthTrades {
    public static final int FREE = 5;
    private static final long DAY = 86_400_000L, GRACE = 600_000L;
    private static final SecureRandom RNG = new SecureRandom();
    private static final Map<Long, Long> scanned = new HashMap<>(), lastIds = new HashMap<>();
    private static final Set<UUID> looked = new HashSet<>();   // friends whose chat has been read since the game started
    private static final Map<UUID, List<String>> queued = new HashMap<>();
    private static final Map<String, Long> sent = new HashMap<>();   // when each of my messages went out, to compare clocks
    private static final Map<String, Long> confirming = new HashMap<>();   // a yes, or a no to an offer, that isn't back from Essential yet
    private static long skew;   // how far Essential's clock is ahead of this computer's
    private static int timer, sweep;
    private static Save.Data of;

    private EarthTrades() {
    }

    // ------------------------------------------------------------------ the day

    static long now() {
        return System.currentTimeMillis() + skew;
    }

    /** Trades you've made since 00:00 UTC, and ones still open with a mob of yours in them. */
    static int used() {
        long today = Math.floorDiv(now(), DAY);
        int n = 0;
        for (Trade t : Save.get().trades.values()) if (t.open() ? t.give > 0 : t.state == State.DONE && Math.floorDiv(t.at, DAY) == today) n++;
        return n;
    }

    static int left() {
        return Math.max(0, FREE - used());
    }

    /** "4h 12m": how long until the next 00:00 UTC. */
    static String reset() {
        long m = (DAY - Math.floorMod(now(), DAY) + 59_999) / 60_000;
        return m >= 60 ? m / 60 + "h " + m % 60 + "m" : m + "m";
    }

    // ------------------------------------------------------------------ what you do

    static List<UUID> friends() {
        return EssentialBridge.relations(EssentialBridge.Rel.FRIENDS);
    }

    static Trade with(UUID friend) {
        for (Trade t : Save.get().trades.values()) if (t.open() && t.other.equals(friend.toString())) return t;
        return null;
    }

    static Trade get(String id) {
        return Save.get().trades.get(id);
    }

    static List<Trade> list() {
        List<Trade> out = new ArrayList<>();
        for (Trade t : Save.get().trades.values()) if (t.open()) out.add(0, t);
        return out;
    }

    static String name(Trade t) {
        return People.name(UUID.fromString(t.other));
    }

    /** Ask a friend, with the mob you'd give. */
    static Trade ask(UUID friend, Mon m) {
        if (left() <= 0 || with(friend) != null || Player.trading(m)) return null;
        Trade t = new Trade();
        t.id = String.valueOf(100_000_000 + RNG.nextInt(900_000_000));
        t.other = friend.toString();
        t.mine = true;
        t.time = now();
        t.give = m.id;
        t.gave = m.caughtAt;
        t.ours = Trade.write(m, Save.get().modified);
        Save.get().trades.put(t.id, t);
        Save.changed();
        send(t, "req", "wants to trade a " + m.species + " (open Minecraft Earth on the phone)", ":" + t.ours);
        return t;
    }

    /** Your side of a trade someone asked for. */
    static void offer(Trade t, Mon m) {
        if (t.mine || t.state != State.ASKED || left() <= 0 || Player.trading(m)) return;
        t.give = m.id;
        t.gave = m.caughtAt;
        t.ours = Trade.write(m, Save.get().modified);
        t.state = State.OFFERED;
        Save.changed();
        send(t, "off", "offered a " + m.species, ":" + t.ours);
    }

    /** The last word, from whoever asked. It goes through when it's back from Essential. */
    static void confirm(Trade t) {
        if (!t.mine || t.state != State.OFFERED || waiting(t)) return;
        confirming.put(t.id, System.currentTimeMillis());
        send(t, "yes", "confirmed the trade", "");
    }

    static boolean waiting(Trade t) {
        Long since = confirming.get(t.id);
        return since != null && System.currentTimeMillis() - since < 15_000;
    }

    static void cancel(Trade t) {
        if (!t.open() || waiting(t)) return;
        boolean both = t.state == State.OFFERED;   // the other one's yes may be on its way: whichever is first in the chat counts
        if (both) confirming.put(t.id, System.currentTimeMillis());
        send(t, "no", "called off the trade", "");
        if (!both) close(t, State.OFF);
    }

    private static void close(Trade t, State how) {
        t.state = how;
        confirming.remove(t.id);
        Save.Data d = Save.get();
        d.closed.add(t.id);
        List<String> over = new ArrayList<>();
        for (Trade x : d.trades.values()) if (!x.open()) over.add(x.id);
        for (int i = 0; i < over.size() - 30; i++) d.trades.remove(over.get(i));   // the oldest ones: more than a day's worth stay
        Save.changed();
    }

    private static void send(Trade t, String kind, String label, String rest) {
        String text = MineFinder.sys("earth", label, kind + ":" + t.id + rest);
        UUID who = UUID.fromString(t.other);
        sent.put(kind + t.id, System.currentTimeMillis());
        for (Chat c : EssentialBridge.chats)
            if (!c.group() && c.id() >= 0 && who.equals(c.with())) {
                if (!EssentialBridge.send(c.id(), text)) {
                    PhoneUI.toast("Couldn't send");
                    confirming.remove(t.id);
                }
                return;
            }
        boolean first = !queued.containsKey(who);
        queued.computeIfAbsent(who, k -> new ArrayList<>()).add(text);
        if (first) EssentialBridge.createDm(who);
    }

    // ------------------------------------------------------------------ reading chats

    /** Client tick. Once a second: new messages in DMs, and ones waiting for a chat to be made. */
    static void tick() {
        if (--timer > 0) return;
        timer = 20;
        Save.Data d = Save.get();
        if (!d.started) return;
        if (of != d) {   // another save: read everything again
            of = d;
            scanned.clear();
            lastIds.clear();
            looked.clear();
            confirming.clear();
        }
        boolean full = ++sweep % 15 == 0;
        for (Chat c : EssentialBridge.chats) {
            if (c.group() || c.id() < 0 || c.with() == null) continue;
            List<String> q = queued.remove(c.with());
            if (q != null) for (String s : q) EssentialBridge.send(c.id(), s);
            Long last = scanned.get(c.id());
            if (!full && last != null && lastIds.getOrDefault(c.id(), Long.MIN_VALUE) == c.lastId()) continue;
            lastIds.put(c.id(), c.lastId());
            List<Msg> msgs = EssentialBridge.messages(c.id());
            boolean all = !msgs.isEmpty();
            Trade open = with(c.with());
            if (open != null && all && msgs.get(0).at() > 0 && time(msgs.get(0)) > open.time) {   // it started further back than what's loaded
                History.wantOlder(c.id(), msgs.get(0).id());
                all = false;
            }
            if (all) looked.add(c.with());
            long key = c.lastId() * 31 + msgs.size();
            if (last != null && last == key) continue;
            scanned.put(c.id(), key);
            for (Msg m : msgs) read(d, c, m);
        }
        for (Trade t : new ArrayList<>(d.trades.values())) {   // a day old: over (once their chat's been read, in case it went through)
            if (!t.open() || now() - t.time < DAY + GRACE || !looked.contains(UUID.fromString(t.other))) continue;
            close(t, State.OFF);
        }
    }

    private static long time(Msg m) {
        return m.at() <= 0 ? now() : m.at() < 100_000_000_000L ? m.at() * 1000 : m.at();
    }

    private static void read(Save.Data d, Chat c, Msg m) {
        if (m.edited()) return;
        MineFinder.Tag tag = MineFinder.parse(m.text());
        if (tag == null || !tag.app().equals("earth") || d.closed.contains(tag.id())) return;
        boolean me = m.mine();
        if (!me && !c.with().equals(m.sender())) return;
        long at = time(m);
        Long out = me ? sent.remove(tag.kind() + tag.id()) : null;
        if (out != null && m.at() > 0) skew = Math.abs(at - out) < 60_000 ? 0 : at - out;
        String[] a = tag.args();
        String mob = a.length == Trade.PARTS + 1 ? String.join(":", java.util.Arrays.copyOfRange(a, 1, a.length)) : null;
        Trade t = d.trades.get(tag.id());
        if (tag.kind().equals("req")) {
            if (t != null) {
                if (me && t.mine) t.time = at;
                if (me && out != null && used() > FREE) cancel(t);   // the clock here was wrong: that's one too many today
                return;
            }
            if (at < d.startedAt || mob == null) return;   // from a save before this one
            t = new Trade();
            t.id = tag.id();
            t.other = c.with().toString();
            t.mine = me;
            t.time = at;
            if (t.mob(mob) == null) return;
            if (me) own(t, mob);
            else t.theirs = mob;
            d.trades.put(t.id, t);
            Save.changed();
            return;
        }
        if (t == null || !t.other.equals(c.with().toString()) || !t.open()) return;
        switch (tag.kind()) {
            case "off" -> {
                if (me == t.mine || t.state != State.ASKED || mob == null || at - t.time > DAY || t.mob(mob) == null) return;
                if (me) own(t, mob);
                else t.theirs = mob;
                t.state = State.OFFERED;
                Save.changed();
                if (!me) alert(t, name(t) + " offered a " + t.show(t.theirs).species);
            }
            case "yes" -> {
                if (me != t.mine || t.state != State.OFFERED || at - t.time > DAY) return;
                t.at = at;
                Mon got = Player.traded(t, name(t));
                close(t, State.DONE);
                if (got != null) alert(t, "You got " + got.species + " from " + name(t) + "!");
            }
            case "no" -> {
                close(t, State.OFF);
                if (!me) alert(t, name(t) + " called off the trade");
            }
            default -> {
            }
        }
    }

    /** My side of a trade this save didn't know about yet (an older one, put back). */
    private static void own(Trade t, String mob) {
        String[] f = mob.split(":");
        t.ours = mob;
        try {
            t.give = Integer.parseInt(f[0]);
            t.gave = Long.parseLong(f[1]);
        } catch (NumberFormatException e) {
            t.give = 0;
        }
    }

    private static void alert(Trade t, String text) {
        if (EarthApp.looking(t)) {
            Sfx.notify(1.2F);
            return;
        }
        Banners.alert(PhoneUI.Page.ADDON, UUID.fromString(t.other), "Minecraft Earth", text);
        Sfx.notify(1.0F);
    }
}
