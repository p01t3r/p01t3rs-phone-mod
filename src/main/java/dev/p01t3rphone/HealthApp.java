package dev.p01t3rphone;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.stats.Stats;
import net.minecraft.stats.StatsCounter;
import net.minecraft.util.Util;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/**
 * Health: distance walked, blocks mined, blocks placed and mobs killed, from the game's own statistics (asked from the
 * server now and then). Today's numbers count from the first look each day; a week of them is kept per world in
 * config/p01t3rphone_health.json.
 */
final class HealthApp {
    private static final String[] NAMES = {"Walked", "Mined", "Placed", "Killed"};
    private static final int[] COLORS = {0xFFFF5B4F, 0xFF4FA8FF, 0xFF5BD46A, 0xFFFFB13D};
    private static final Gson GSON = new Gson();

    /** One world's record: the totals at the start of today, and each day's numbers. */
    private static final class World {
        String date = "";
        long[] base;
        TreeMap<String, long[]> days = new TreeMap<>();
    }

    private static Map<String, World> worlds;
    private static long[] totals = new long[4];
    private static boolean valid;
    private static long askedAt, firstAsk, readAt, savedAt;
    private static int pick;   // the stat the week chart shows
    private static String world = "";

    private HealthApp() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_health.json");
    }

    private static Map<String, World> worlds() {
        if (worlds == null) {
            worlds = new HashMap<>();
            try {
                if (Files.exists(file())) {
                    Map<String, World> m = GSON.fromJson(Files.readString(file()), new TypeToken<Map<String, World>>() {
                    }.getType());
                    if (m != null) worlds.putAll(m);
                }
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't read phone health: {}", e.toString());
            }
        }
        return worlds;
    }

    private static void save() {
        try {
            SaveFile.write(file(), GSON.toJson(worlds()));
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save phone health: {}", e.toString());
        }
    }

    static void reset() {
        ask();
    }

    /** Left the world: the next one starts fresh. */
    static void leave() {
        if (valid) save();
        valid = false;
        firstAsk = askedAt = 0;
        totals = new long[4];
        world = "";
    }

    private static void ask() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return;
        mc.getConnection().send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS));
        askedAt = Util.getMillis();
        if (firstAsk == 0) firstAsk = askedAt;
    }

    /** Each tick (Health installed): ask for the numbers now and then, and keep today's record. */
    static void tick(Minecraft mc) {
        if (mc.player == null || mc.getConnection() == null) return;
        long now = Util.getMillis();
        boolean open = Phone.held() && PhoneUI.page == PhoneUI.Page.HEALTH;
        if (firstAsk == 0 || now - askedAt > (open ? 5000 : 600000)) ask();
        if (now - firstAsk < 2000 || now - readAt < 1000) return;   // give the answer time to arrive
        readAt = now;
        read(mc.player.getStats());
        if (!valid) {   // all zero might just mean no answer yet (a brand new player has zeros too: believe it after a while)
            if (totals[0] + totals[1] + totals[2] + totals[3] == 0 && now - firstAsk < 15000) return;
            valid = true;
        }
        String place = MapData.placeNow(mc);
        String w = place.contains("/") ? place.substring(0, place.indexOf('/')) : place;
        if (!w.equals(world)) world = w;
        World rec = worlds().computeIfAbsent(world, k -> new World());
        String today = LocalDate.now(java.time.ZoneOffset.UTC).toString();
        if (!today.equals(rec.date) || rec.base == null || rec.base.length != 4) {
            rec.date = today;
            rec.base = totals.clone();
        }
        long[] t = today();
        rec.days.put(today, t);
        while (rec.days.size() > 7) rec.days.pollFirstEntry();
        if (now - savedAt > 60000) {
            savedAt = now;
            save();
        }
    }

    private static void read(StatsCounter s) {
        long walk = (long) s.getValue(Stats.CUSTOM, Stats.WALK_ONE_CM) + s.getValue(Stats.CUSTOM, Stats.SPRINT_ONE_CM) + s.getValue(Stats.CUSTOM, Stats.CROUCH_ONE_CM);
        long mined = 0, placed = 0;
        for (Block b : BuiltInRegistries.BLOCK) mined += s.getValue(Stats.BLOCK_MINED, b);
        for (Item i : BuiltInRegistries.ITEM) if (i instanceof BlockItem) placed += s.getValue(Stats.ITEM_USED, i);
        totals = new long[]{walk, mined, placed, s.getValue(Stats.CUSTOM, Stats.MOB_KILLS)};
    }

    private static long[] today() {
        World rec = worlds().get(world);
        long[] out = new long[4];
        if (rec == null || rec.base == null) return out;
        for (int i = 0; i < 4; i++) out[i] = Math.max(0, totals[i] - rec.base[i]);
        return out;
    }

    private static String value(int stat, long v) {
        if (stat == 0) {   // centimetres
            long m = v / 100;
            return m < 1000 ? m + " m" : String.format(java.util.Locale.ROOT, m < 100000 ? "%.1f km" : "%.0f km", m / 1000.0);
        }
        return v < 10000 ? Long.toString(v) : String.format(java.util.Locale.ROOT, v < 1000000 ? "%.1fk" : "%.1fM", v < 1000000 ? v / 1000.0 : v / 1000000.0);
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        c.text(PhoneUI.bold("Health"), 6, 17, Theme.txt, 1);
        String sub = "Today";
        c.text(sub, W - 6 - c.width(sub), 18, Theme.mut);
        c.fill(0, 30, W, 31, Theme.line, 1);
        if (!valid) {
            String s = "Loading...";
            c.text(s, (W - c.width(s)) / 2F, H / 2F - 4, Theme.mut);
            return;
        }
        long[] t = today();
        boolean wide = W > H;
        int cols = wide ? 4 : 2;
        float gap = 4, cw = (W - 8 - gap * (cols - 1)) / cols, ch = 34, y0 = 35;
        for (int i = 0; i < 4; i++) {
            float x = Math.round(4 + (i % cols) * (cw + gap)), y = Math.round(y0 + (i / cols) * (ch + gap));
            float x1 = Math.round(x + cw);
            boolean hot = PhoneUI.hover(x, y, x1, y + ch);
            c.round(x, y, x1, y + ch, 2, hot || pick == i ? Theme.hover : Theme.card, 1);
            c.fill(x + 4, y + 5, x + 7, y + 8, COLORS[i], 2);
            c.text(PhoneUI.fit(c, NAMES[i], cw - 12), x + 10, y + 3, Theme.mut);
            String v = value(i, t[i]);
            c.text(PhoneUI.bold(PhoneUI.fit(c, v, cw - 8)), x + 4, y + 13, Theme.txt, 1);
            String all = PhoneUI.fit(c, "All " + value(i, totals[i]), cw - 8);
            c.text(all, x + 4, y + 23, Theme.fnt);
            final int idx = i;
            c.hit(x, y, x1, y + ch, p -> pick = idx);
        }
        // the week, for the picked stat
        float top = y0 + ((4 + cols - 1) / cols) * (ch + gap) + 4, bottom = H - 12;
        if (bottom - top < 24) return;
        World rec = worlds().get(world);
        c.text(PhoneUI.fit(c, NAMES[pick] + " this week", W - 8), 4, top, Theme.mut);
        top += 12;
        LocalDate d0 = LocalDate.now(java.time.ZoneOffset.UTC).minusDays(6);
        long max = 1;
        long[] week = new long[7];
        for (int i = 0; i < 7; i++) {
            long[] v = rec == null ? null : rec.days.get(d0.plusDays(i).toString());
            week[i] = v == null || v.length != 4 ? 0 : v[pick];
            max = Math.max(max, week[i]);
        }
        float bw = (W - 8) / 7F;
        for (int i = 0; i < 7; i++) {
            float bx = Math.round(4 + i * bw + 1), bx1 = Math.round(4 + (i + 1) * bw - 1);
            float h = (bottom - top) * week[i] / (float) max;
            c.fill(bx, bottom - (bottom - top), bx1, bottom, Theme.card, 1);
            if (h >= 1) c.fill(bx, Math.round(bottom - h), bx1, bottom, i == 6 ? COLORS[pick] : Canvas.lerp(Theme.card, COLORS[pick], 0.55F), 2);
            String day = d0.plusDays(i).getDayOfWeek().toString().substring(0, 1);
            c.text(day, Math.round((bx + bx1) / 2F - c.width(day) / 2F), bottom + 2, i == 6 ? Theme.txt : Theme.fnt);
        }
    }
}
