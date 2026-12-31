package dev.p01t3rphone;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Waypoints for the Maps app, shared with the waypoint mods you have: Xaero's Minimap (whose waypoints Xaero's
 * World Map also shows) and wWaypoints. Their waypoints for this world and dimension show on the phone's map, and
 * a pin made on the phone is added to them (so it shows in their maps and in the world too). Without either mod
 * the phone keeps its own, in config/p01t3rphone_maps.
 * <p>
 * Both mods are reached through their own classes while the game runs (nothing of theirs is bundled), so a
 * change in a future version of theirs just means their waypoints don't show, never a crash.
 */
final class MapWaypoints {
    enum Source { PHONE, XAERO, WWAYPOINTS }

    record Pin(String name, int x, int y, int z, int color, Source source, Object handle) {
    }

    /** Xaero's 16 waypoint colours (the chat colours), also used for the phone's own pins. */
    static final int[] COLORS = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    private static final boolean HAS_XAERO = FabricLoader.getInstance().isModLoaded("xaerominimap") || FabricLoader.getInstance().isModLoaded("xaerominimapfair");
    private static final boolean HAS_WW = FabricLoader.getInstance().isModLoaded("wwaypoints");
    private static boolean xaeroBroken, wwBroken;

    private MapWaypoints() {
    }

    static String sources() {
        List<String> s = new ArrayList<>();
        if (HAS_XAERO && !xaeroBroken) s.add("Xaero's");
        if (HAS_WW && !wwBroken) s.add("wWaypoints");
        return String.join(" + ", s);
    }

    /** Every waypoint for here (this world and dimension), from all the places they live. */
    static List<Pin> all() {
        List<Pin> out = new ArrayList<>();
        if (HAS_XAERO && !xaeroBroken) xaeroList(out);
        if (HAS_WW && !wwBroken) wwList(out);
        phoneList(out);   // the phone's own (made when neither mod was there)
        return out;
    }

    /** A new waypoint: into each waypoint mod you have, or the phone's own list if none. */
    static void add(String name, int x, int y, int z, int colorIndex) {
        boolean done = false;
        if (HAS_XAERO && !xaeroBroken) done |= xaeroAdd(name, x, y, z, colorIndex);
        if (HAS_WW && !wwBroken) done |= wwAdd(name, x, y, z, COLORS[colorIndex]);
        if (!done) phoneAdd(new Pin(name, x, y, z, COLORS[colorIndex], Source.PHONE, null));
        cache = null;
    }

    static void remove(Pin p) {
        switch (p.source) {
            case XAERO -> xaeroRemove(p.handle);
            case WWAYPOINTS -> wwRemove(p.handle);
            case PHONE -> phoneRemove(p);
        }
        cache = null;
    }

    // asked for every frame: keep the list for a moment
    private static List<Pin> cache;
    private static long cacheAt;

    static List<Pin> list() {
        long now = net.minecraft.util.Util.getMillis();
        if (cache == null || now - cacheAt > 1000) {
            cache = all();
            cacheAt = now;
        }
        return cache;
    }

    // ------------------------------------------------------------------ Xaero's Minimap

    private static Object xaeroSession() throws Exception {
        Class<?> modules = Class.forName("xaero.hud.minimap.BuiltInHudModules");
        Object minimap = modules.getField("MINIMAP").get(null);
        return minimap.getClass().getMethod("getCurrentSession").invoke(minimap);
    }

    private static Object xaeroWorld(Object session) throws Exception {
        Object manager = session.getClass().getMethod("getWorldManager").invoke(session);
        return manager.getClass().getMethod("getCurrentWorld").invoke(manager);
    }

    private static Object xaeroSet(Object world) throws Exception {
        return world.getClass().getMethod("getCurrentWaypointSet").invoke(world);
    }

    private static void xaeroList(List<Pin> out) {
        try {
            Object session = xaeroSession();
            if (session == null) return;
            Object world = xaeroWorld(session);
            if (world == null) return;
            Object set = xaeroSet(world);
            if (set == null) return;
            for (Object w : (Iterable<?>) set.getClass().getMethod("getWaypoints").invoke(set)) {
                Class<?> c = w.getClass();
                if ((boolean) c.getMethod("isDisabled").invoke(w)) continue;
                Object col = c.getMethod("getWaypointColor").invoke(w);
                int hex = (int) col.getClass().getMethod("getHex").invoke(col);
                out.add(new Pin((String) c.getMethod("getLocalizedName").invoke(w), (int) c.getMethod("getX").invoke(w), (int) c.getMethod("getY").invoke(w),
                        (int) c.getMethod("getZ").invoke(w), hex & 0xFFFFFF, Source.XAERO, w));
            }
        } catch (Throwable t) {
            broken("Xaero's Minimap", t, true);
        }
    }

    private static boolean xaeroAdd(String name, int x, int y, int z, int color) {
        try {
            Object session = xaeroSession();
            Object world = xaeroWorld(session);
            Object set = xaeroSet(world);
            Class<?> wp = Class.forName("xaero.common.minimap.waypoints.Waypoint");
            String initials = name.isEmpty() ? "W" : name.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            Object w = wp.getConstructor(int.class, int.class, int.class, String.class, String.class, int.class)
                    .newInstance(x, y, z, name.replace(":", "§§"), initials, color);
            set.getClass().getMethod("add", wp).invoke(set, w);
            Object io = session.getClass().getMethod("getWorldManagerIO").invoke(session);
            io.getClass().getMethod("saveWorld", Class.forName("xaero.hud.minimap.world.MinimapWorld")).invoke(io, world);
            return true;
        } catch (Throwable t) {
            broken("Xaero's Minimap", t, true);
            return false;
        }
    }

    private static void xaeroRemove(Object w) {
        try {
            Object session = xaeroSession();
            Object world = xaeroWorld(session);
            Object set = xaeroSet(world);
            Class<?> wp = Class.forName("xaero.common.minimap.waypoints.Waypoint");
            set.getClass().getMethod("remove", wp).invoke(set, w);
            Object io = session.getClass().getMethod("getWorldManagerIO").invoke(session);
            io.getClass().getMethod("saveWorld", Class.forName("xaero.hud.minimap.world.MinimapWorld")).invoke(io, world);
        } catch (Throwable t) {
            broken("Xaero's Minimap", t, false);
        }
    }

    // ------------------------------------------------------------------ wWaypoints

    private static Object wwManager() throws Exception {
        return Class.forName("com.wwaypoints.WaypointsClient").getField("waypointManager").get(null);
    }

    private static void wwSave() throws Exception {
        Class.forName("com.wwaypoints.WaypointsClient").getMethod("saveWaypoints").invoke(null);
    }

    private static void wwList(List<Pin> out) {
        try {
            Object manager = wwManager();
            for (Object w : (List<?>) manager.getClass().getMethod("getWaypoints").invoke(manager)) {
                Class<?> c = w.getClass();
                if (!c.getMethod("getType").invoke(w).toString().equals("NORMAL")) continue;   // not groups or folders
                if ((boolean) c.getMethod("isHidden").invoke(w)) continue;
                BlockPos pos = (BlockPos) c.getMethod("getPosition").invoke(w);
                if (pos == null) continue;
                out.add(new Pin((String) c.getMethod("getName").invoke(w), pos.getX(), pos.getY(), pos.getZ(),
                        (int) c.getMethod("getColor").invoke(w) & 0xFFFFFF, Source.WWAYPOINTS, w));
            }
        } catch (Throwable t) {
            broken("wWaypoints", t, true);
        }
    }

    private static boolean wwAdd(String name, int x, int y, int z, int rgb) {
        try {
            Object manager = wwManager();
            Class<?> type = Class.forName("com.wwaypoints.client.Waypoint$Type");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object normal = Enum.valueOf((Class<? extends Enum>) type, "NORMAL");
            Method create = manager.getClass().getMethod("createWaypoint", BlockPos.class, String.class, int.class, String.class, boolean.class, type);
            create.invoke(manager, new BlockPos(x, y, z), name, rgb, null, false, normal);
            wwSave();
            return true;
        } catch (Throwable t) {
            broken("wWaypoints", t, true);
            return false;
        }
    }

    private static void wwRemove(Object w) {
        try {
            Object manager = wwManager();
            manager.getClass().getMethod("removeWaypoint", w.getClass()).invoke(manager, w);
            wwSave();
        } catch (Throwable t) {
            broken("wWaypoints", t, false);
        }
    }

    private static void broken(String mod, Throwable t, boolean stop) {
        Throwable cause = t instanceof java.lang.reflect.InvocationTargetException i && i.getCause() != null ? i.getCause() : t;
        Phone.LOG.warn("Maps: couldn't use {}'s waypoints: {}", mod, cause.toString());
        if (stop) {
            if (mod.startsWith("Xaero")) xaeroBroken = true;
            else wwBroken = true;
        }
    }

    // ------------------------------------------------------------------ the phone's own

    private static Path phoneFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_maps").resolve(MapData.placeNow(Minecraft.getInstance())).resolve("waypoints.txt");
    }

    private static void phoneList(List<Pin> out) {
        try {
            Path f = phoneFile();
            if (!Files.exists(f)) return;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] a = line.split("\t");
                if (a.length < 5) continue;
                out.add(new Pin(a[0], Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]), Integer.parseInt(a[4], 16), Source.PHONE, null));
            }
        } catch (Exception e) {
            Phone.LOG.warn("Maps: couldn't read waypoints: {}", e.toString());
        }
    }

    private static void phoneWrite(List<Pin> pins) {
        try {
            Path f = phoneFile();
            Files.createDirectories(f.getParent());
            List<String> lines = new ArrayList<>();
            for (Pin p : pins) lines.add(p.name.replace("\t", " ") + "\t" + p.x + "\t" + p.y + "\t" + p.z + "\t" + Integer.toHexString(p.color));
            SaveFile.write(f, lines.isEmpty() ? "" : String.join("\n", lines) + "\n");
        } catch (Exception e) {
            Phone.LOG.warn("Maps: couldn't save waypoints: {}", e.toString());
        }
    }

    private static void phoneAdd(Pin p) {
        List<Pin> pins = new ArrayList<>();
        phoneList(pins);
        pins.add(p);
        phoneWrite(pins);
    }

    private static void phoneRemove(Pin p) {
        List<Pin> pins = new ArrayList<>();
        phoneList(pins);
        pins.removeIf(q -> q.x == p.x && q.y == p.y && q.z == p.z && q.name.equals(p.name));
        phoneWrite(pins);
    }
}
