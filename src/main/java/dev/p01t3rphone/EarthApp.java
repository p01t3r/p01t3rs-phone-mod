package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import dev.p01t3rearth.Battle;
import dev.p01t3rearth.Battle.Fighter;
import dev.p01t3rearth.Dex;
import dev.p01t3rearth.Dex.Move;
import dev.p01t3rearth.Dex.Species;
import dev.p01t3rearth.Dex.Type;
import dev.p01t3rearth.Items;
import dev.p01t3rearth.Model;
import dev.p01t3rearth.Mon;
import dev.p01t3rearth.Player;
import dev.p01t3rearth.Save;
import dev.p01t3rearth.Spawns;
import dev.p01t3rearth.Spawns.Wild;
import dev.p01t3rearth.Trade;
import dev.p01t3rearth.Trade.State;
import dev.p01t3rearth.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Minecraft Earth's screens: the map, your mobs, the Bestiary, the bag, you, and the battle controller. It sits in the
 * phone's package because it draws with the phone's own canvas.
 */
public final class EarthApp extends Addons.AddonApp {
    private static final Identifier ICON = Identifier.fromNamespaceAndPath("p01t3rearth", "textures/app.png");
    private static final EarthApp APP = new EarthApp();
    private static final String[] TABS = {"Map", "Mobs", "Bestiary", "Bag", "You"};
    private static final int GREEN = 0xFF3FA84B, YELLOW = 0xFFE0A81C, RED = 0xFFD63A3A;
    private static final float BAR = 15;   // the tabs along the bottom

    private static int tab;
    private static float scroll, maxScroll;
    private static String picked;          // the wild mob tapped on the map (its key)
    private static Mon open;               // the mob whose page is open
    private static Species entry;          // the Bestiary page that's open
    private static boolean evolving;       // choosing what it evolves into
    private static long releaseArmed, newArmed;
    private static int newStep;
    private static String bag;             // in a battle: "balls", "berries", "party", or null for the moves
    private static final TextField search = new TextField(false, 16);   // on the Mobs tab
    private static final TextField nameField = new TextField(false, 12);
    private static Object naming;          // the mob, or the box (its number), whose name is being typed (kept however the typing ends)
    private static boolean menu;           // the mob page's menu
    private static int boxAt;              // the box on show
    private static Mon held, looked;       // being dragged; and last pointed at
    private static float pressX, pressY, holdX, holdY;
    private static boolean dragging;
    private static long flippedAt;
    private static int cellW, cellH;
    private static float gridX, partyY, gridY, boxTop, boxBottom;
    private static Move about;             // the move being explained
    private static float swipe;            // how far the mob page is being dragged sideways
    private static long turnedAt;          // when it went to another mob, and which way
    private static int turned;
    private static boolean keyWas;
    private static float back, maxBack;    // how far up the battle's history is scrolled

    private static Mon raising;            // asked to level it up: waiting for a yes
    private static Mon spawned;            // just out of a spawner: its animation is on
    private static long spawnedAt;
    private static boolean fromEgg;        // it hatched: no cage, and no essence with it
    private static boolean revealed;
    private static String sub;             // a page off the You tab: "level", "friends", "pick" (a mob to trade) or "trade"
    private static UUID friend;            // who the trade is with
    private static String trade;           // the trade on show, by its id
    private static Mon chosen;             // picked to trade, not sent yet

    private EarthApp() {
        super("earth", "Minecraft Earth", "Find, battle and catch mobs in your world", true, ICON);
    }

    // ------------------------------------------------------------------ for the rest of the mod

    public static void click() {
        PhoneUI.clickSound();
    }

    public static double mouseX() {
        return Phone.mouseX();
    }

    public static double mouseY() {
        return Phone.mouseY();
    }

    public static void register() {
        Addons.register(APP);
    }

    public static boolean installed() {
        return HomeScreen.installed("earth");
    }

    public static void tick(Minecraft mc) {
        if (!HomeScreen.installed("maps")) MapData.tick(mc);
        EarthTrades.tick();
    }

    public static void tell(String text) {
        Banners.feedback(ICON, "Minecraft Earth", text);
    }

    /** Starts a battle and brings the phone up as its controller. */
    public static void battle(Wild w) {
        Battle.pause();   // your buddy steps back for this one
        if (!Battle.start(w)) return;
        bag = null;
        picked = null;
        sub = null;
        open = null;
        entry = null;
        Phone.showAddon(APP);
    }

    public static void dropped() {
        Phone.untuck();
    }

    public static void battleOver(Battle b) {
        if (b.auto) return;
        bag = null;
        about = null;
        scroll = 0;
        tab = 0;
        Phone.untuck();
        if (b.end == Battle.End.FLED && !b.text.isEmpty()) tell(b.text);
    }

    // ------------------------------------------------------------------ the app

    @Override
    protected boolean busy() {
        return Battle.manual() != null;
    }

    @Override
    protected void opened() {
        search.set("");
        held = null;
        menu = false;
        about = null;
        scroll = 0;
        picked = null;
        open = null;
        entry = null;
        sub = null;
        chosen = null;
        newStep = 0;
        evolving = false;
    }

    @Override
    protected void closed() {
        keepName();
    }

    @Override
    protected void scroll(double amount) {
        if (Battle.manual() != null && bag == null) {
            back = Math.max(0, Math.min(maxBack, back + (float) amount * 11));
            return;
        }
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    @Override
    protected List<Addons.Pin> pins() {
        List<Addons.Pin> out = new ArrayList<>();
        var you = Minecraft.getInstance().player;
        for (Wild w : Spawns.around()) {
            boolean what = you != null && w.unknown(you.getX(), you.getY(), you.getZ());
            out.add(new Addons.Pin(w.x, w.z, what ? Model.outline(w.species) : w.species.type.icon(), what ? "???" : w.species.name));
        }
        return out;
    }

    @Override
    protected void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        if (naming != null && PhoneUI.field != nameField) keepName();
        if (Battle.manual() != null) {
            battle(c, W, H, Battle.manual());
            about(c, W, H);
            return;
        }
        if (!Save.get().started) {
            welcome(c, W, H);
            return;
        }
        if (open != null && !Save.get().mobs.contains(open)) open = null;
        if (spawned == null && open == null && entry == null && sub == null && naming == null) {
            spawned = Player.spawn();
            fromEgg = false;
            spawnedAt = Util.getMillis();
            revealed = false;
        }
        if (spawned != null) {
            spawning(c, W, H, spawned);
            return;
        }
        if (open != null) monPage(c, W, H, open);
        else if (entry != null) entryPage(c, W, H, entry);
        else if (sub != null) {
            if (sub.equals("level")) levelPage(c, W, H);
            else if (sub.equals("friends")) friendsPage(c, W, H);
            else if (sub.equals("pick")) pickPage(c, W, H);
            else tradePage(c, W, H);
        }
        else {
            switch (tab) {
                case 0 -> map(c, W, H);
                case 1 -> mobs(c, W, H);
                case 2 -> bestiary(c, W, H);
                case 3 -> bagPage(c, W, H);
                default -> you(c, W, H);
            }
            tabs(c, W, H);
        }
    }

    private static void tabs(Canvas c, int W, int H) {
        float y = H - BAR, used = 0;
        c.fill(0, y, W, H, Theme.bg, 8);
        c.fill(0, y, W, y + 1, Theme.line, 9);
        for (String t : TABS) used += c.width(t);
        float pad = (W - used) / TABS.length, x = 0;
        for (int i = 0; i < TABS.length; i++) {
            float x1 = x + c.width(TABS[i]) + pad;
            boolean hot = PhoneUI.hover(x, y, x1, H);
            Canvas o = c;
            o.text(TABS[i], Math.round(x + pad / 2), y + 4, i == tab ? Theme.accent : hot ? Theme.txt : Theme.mut);
            if (i == 4 && (Player.unclaimed() > 0 || news())) c.circle(x1 - pad / 2, y + 3, 3, RED, 10);   // something to claim or answer
            int t = i;
            c.hit(x, y, x1, H, p -> {
                tab = t;
                scroll = 0;
                picked = null;
                newStep = 0;
            });
            x = x1;
        }
    }

    // ---- pieces

    private static void title(Canvas c, String s, String right) {
        c.text(PhoneUI.bold(s), 6, 17, Theme.txt, 1);
        if (!right.isEmpty()) c.text(right, PhoneUI.W - 6 - c.width(right), 17, Theme.mut);
        c.fill(0, 30, PhoneUI.W, 31, Theme.line, 1);
    }

    private static void mob(Canvas c, Species s, float x, float y, float size) {
        c.image(Model.icon(s), x, y, size, size, 3);
    }

    private static void types(Canvas c, Species s, float x, float y, float size) {
        c.exact(true);
        for (Type t : s.types()) {
            c.image(t.icon(), x, y, size, size, 4);
            x += size + 1;
        }
        c.exact(false);
    }

    private static int hpColor(float f) {
        return f > 0.5F ? GREEN : f > 0.2F ? YELLOW : RED;
    }

    private static void bar(Canvas c, float x, float y, float w, float h, float f, int color) {
        c.fill(x, y, x + w, y + h, Theme.line, 2);
        if (f > 0) c.fill(x, y, x + Math.max(1, w * Math.min(1, f)), y + h, color, 3);
    }

    /** A button; greyed out and dead without {@code go}. */
    private static void button(Canvas c, float x0, float y0, float x1, float y1, String label, int color, Runnable go) {
        boolean hot = go != null && PhoneUI.hover(x0, y0, x1, y1);
        c.round(x0, y0, x1, y1, 2, go == null ? Theme.section : hot ? Theme.dark(color) : color, 2);
        String l = PhoneUI.fit(c, label, x1 - x0 - 4);
        c.text(l, Math.round((x0 + x1 - c.width(l)) / 2), Math.round((y0 + y1) / 2 - 4), go == null ? Theme.fnt : color == Theme.card ? Theme.txt : 0xFFFFFFFF);
        if (go != null) c.hit(x0, y0, x1, y1, p -> {
            PhoneUI.clickSound();
            go.run();
        });
    }

    private static void centre(Canvas c, String s, float y, int color) {
        for (String l : PhoneUI.wrap(s, PhoneUI.W - 16)) {
            c.text(l, Math.round((PhoneUI.W - c.width(l)) / 2F), y, color);
            y += 10;
        }
    }

    private static void endList(Canvas c, float top, float bottom, float end) {
        c.noClip();
        maxScroll = Math.max(0, end + Math.round(scroll) - bottom);
        scroll = Math.min(scroll, maxScroll);
        PhoneUI.scrollbar(c, top, bottom, scroll, maxScroll, v -> scroll = v);
    }

    private static boolean over(float top, float bottom, float x0, float y0, float x1, float y1) {
        return PhoneUI.my >= top && PhoneUI.my < bottom && PhoneUI.hover(x0, y0, x1, y1);
    }

    // ---- first time

    private static void welcome(Canvas c, int W, int H) {
        title(c, "Minecraft Earth", "");
        float y = Math.max(36, H / 2F - 62);
        mob(c, Dex.get("Phaze"), W / 2F - 16, y, 32);
        types(c, Dex.get("Phaze"), W / 2F + 10, y + 26, 10);
        c.text(PhoneUI.bold("Phaze"), Math.round((W - c.width(PhoneUI.bold("Phaze"))) / 2F), y + 40, Theme.txt, 1);
        centre(c, "Wild mobs are all around you. Right click one within 10 blocks to battle it. Phaze will help you out!", y + 53, Theme.mut);
        button(c, W / 2F - 30, H - 22, W / 2F + 30, H - 6, "Start", Theme.accent, Player::begin);
    }

    // ---- the map

    private static void map(Canvas c, int W, int H) {
        Minecraft mc = Minecraft.getInstance();
        title(c, "Minecraft Earth", "Lv " + Save.get().level);
        float top = 31, bottom = H - BAR, midX = W / 2F, midY = (top + bottom) / 2F, z = Math.min(W, bottom - top) / 100F;   // 50 blocks each way
        c.fill(0, top, W, bottom, 0xFF16161A, 1);
        if (mc.player == null) return;
        double px = mc.player.getX(), pz = mc.player.getZ();
        c.clip(top, bottom);
        c.exact(true);
        int[] uploads = {3};
        for (int tz = Math.floorDiv((int) Math.floor(pz - (midY - top) / z), MapData.TILE); tz <= Math.floorDiv((int) Math.floor(pz + (bottom - midY) / z), MapData.TILE); tz++)
            for (int tx = Math.floorDiv((int) Math.floor(px - midX / z), MapData.TILE); tx <= Math.floorDiv((int) Math.floor(px + midX / z), MapData.TILE); tx++) {
                MapData.Tile t = MapData.tile(tx, tz, false);
                Identifier id = t == null ? null : MapData.texture(t, uploads);
                if (id == null) continue;
                float x0 = (float) (midX + (tx * MapData.TILE - px) * z), y0 = (float) (midY + (tz * MapData.TILE - pz) * z), size = MapData.TILE * z;
                float a = Math.max(0, x0), b = Math.min(W, x0 + size);
                if (b > a) c.image(id, a, y0, b, y0 + size, (a - x0) / size, 0, (b - x0) / size, 1, 2);
            }
        for (int i = 0; i < 40; i++) {   // how far you can reach: 10 blocks
            double a = i * Math.PI / 20;
            float x = (float) (midX + Math.cos(a) * World.REACH * z), y = (float) (midY + Math.sin(a) * World.REACH * z);
            c.fill(x - 0.5F, y - 0.5F, x + 0.5F, y + 0.5F, 0xB0FFFFFF, 3);
        }
        c.face(People.skin(mc.player.getUUID()), midX - 5, midY - 5, 10, 4);
        c.tap(0, top, W, bottom, p -> picked = null);
        Wild chosen = null;
        for (Wild w : Spawns.around()) {
            float x = (float) (midX + (w.x - px) * z), y = (float) (midY + (w.z - pz) * z);
            if (x < 3 || x > W - 3 || y < top + 3 || y > bottom - 3) continue;
            boolean on = w.key.equals(picked);
            if (on) chosen = w;
            float r = on ? 7 : 5;
            int layer = on ? 9 : 6;   // the picked one over the rest
            if (on) c.fill(x - r - 1, y - r - 1, x + r + 1, y + r + 1, 0xFFFFFFFF, 8);
            boolean what = w.unknown(px, mc.player.getY(), pz);
            c.nudge = Math.floorMod(w.key.hashCode(), 5) * 0.002F;   // overlapping ones don't flicker
            c.image(what ? Model.outline(w.species) : Model.icon(w.species, w.shiny), x - r, y - r, r * 2, r * 2, layer);
            if (!what) c.image(w.species.type.icon(), x + r - 4, y + r - 4, 6, 6, layer + 1);
            c.nudge = 0;
            c.tap(x - 6, y - 6, x + 6, y + 6, p -> picked = w.key);
        }
        c.exact(false);
        c.noClip();
        Canvas top1 = c.overlay(0.7F);   // over the map
        boolean auto = Save.get().auto;
        String label = auto ? "Auto battle: On" : "Auto battle: Off";
        button(top1, 3, top + 3, 13 + top1.width(label), top + 16, label, auto ? GREEN : Theme.card, Battle::toggleAuto);
        top1.flush();
        if (chosen == null) return;
        Wild w = chosen;
        float y0 = bottom - 38;
        c.round(3, y0, W - 3, bottom - 3, 2, Theme.bg, 10);
        c.outline(3, y0, W - 3, bottom - 3, Theme.line, 11);
        Canvas o = c.overlay(0.9F);   // over the map's marks
        boolean what = w.unknown(px, mc.player.getY(), pz);
        o.image(what ? Model.outline(w.species) : Model.icon(w.species, w.shiny), 7, y0 + 4, 16, 16, 1);
        o.exact(true);
        float tx = 27 + o.width(PhoneUI.bold(w.name(what))) + 4;
        if (!what) for (Type t : w.species.types()) {
            o.image(t.icon(), tx, y0 + 3, 9, 9, 1);
            tx += 10;
        }
        o.exact(false);
        o.text(PhoneUI.bold(w.name(what)), 27, y0 + 4, Theme.txt, 1);
        int up = (int) Math.round(w.y - mc.player.getY());
        int far = (int) Math.round(w.distance(px, mc.player.getY(), pz));
        o.text("Lv " + w.level + (what ? "" : "  " + w.species.rarity.label), 27, y0 + 14, Theme.mut);
        o.text(PhoneUI.fit(o, far + "m" + (up > 2 ? ", " + up + " up" : up < -2 ? ", " + -up + " down" : "") + (w.cluster ? ", cluster" : ""), W - 72), 8, y0 + 25, Theme.mut);
        boolean near = World.inReach(mc, w);
        button(o, W - 60, y0 + 21, W - 7, y0 + 33, near ? "Battle" : "Too far", Theme.accent, near ? () -> battle(w) : null);
        o.flush();
    }

    // ---- your mobs: the party and the boxes

    private static void startName(Object what, String now) {
        naming = what;
        nameField.set(now);
        nameField.onEnter = PhoneUI::unfocus;
        PhoneUI.focus(nameField);
    }

    private static void keepName() {
        if (naming == null) return;
        String s = nameField.get().trim();
        if (naming instanceof Mon m) m.nick = s.isEmpty() || s.equals(m.species) ? null : s;
        else if (naming instanceof Integer i) {
            if (s.isEmpty() || s.equals("Box " + (i + 1))) Save.get().boxNames.remove(i);
            else Save.get().boxNames.put(i, s);
        }
        naming = null;
        Save.changed();
    }

    private static void nameBox(Canvas c, float x0, float y0, float x1) {
        c.round(x0, y0, x1, y0 + 13, 2, Theme.field, 5);
        c.outline(x0, y0, x1, y0 + 13, Theme.accent, 6);
        nameField.drawLine(c, x0 + 4, y0 + 3, (int) (x1 - x0 - 8), true, "", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        c.tap(x0, y0, x1, y0 + 13, p -> {
            PhoneUI.keepFocus();
            nameField.clickLine(p[0] - x0 - 4);
        });
    }

    public static String boxName(int i) {
        return Save.get().boxNames.getOrDefault(i, "Box " + (i + 1));
    }

    private static void mobs(Canvas c, int W, int H) {
        Save.Data d = Save.get();
        String count = d.mobs.size() + "", q = search.get().trim().toLowerCase(java.util.Locale.ROOT);
        c.text(PhoneUI.bold("Mobs"), 6, 17, Theme.txt, 1);
        c.text(count, W - 6 - c.width(count), 17, Theme.mut);
        PhoneUI.searchBar(c, search, 29);
        float top = 45, bottom = H - BAR;
        if (!q.isEmpty()) {
            found(c, W, top, bottom, q);
            return;
        }
        Player.tidy();
        int boxes = Player.boxes();
        boxAt = Math.min(boxAt, boxes - 1);
        // the one you're pointing at, along the bottom
        float info = bottom - 27;
        c.fill(0, info, W, bottom, Theme.section, 5);
        c.fill(0, info, W, info + 1, Theme.line, 6);
        if (looked != null && !d.mobs.contains(looked)) looked = null;
        if (looked != null) {
            Mon m = looked;
            String lv = m.lv();
            c.text(PhoneUI.fit(c, m.name(), W - 20 - c.width(lv)), 6, info + 4, Theme.txt);
            c.text(lv, W - 6 - c.width(lv), info + 4, Theme.mut);
            c.exact(true);
            float tx = 6;
            for (Type t : m.dex().types()) {
                c.image(t.icon(), tx, info + 14, 9, 9, 7);
                tx += 10;
            }
            c.exact(false);
            float f = m.hp / (float) m.maxHp();
            c.fill(tx + 3, info + 17, W - 6, info + 20, Theme.line, 6);
            if (f > 0) c.fill(tx + 3, info + 17, tx + 3 + Math.max(1, (W - 9 - tx) * f), info + 20, hpColor(f), 7);
        } else {
            String s = PhoneUI.fit(c, "Drag mobs to move them", W - 12);
            c.text(s, Math.round((W - c.width(s)) / 2F), info + 10, Theme.fnt);
        }

        cellW = (int) ((W - 8) / 6F);
        cellH = Math.max(16, Math.min(cellW, (int) ((info - top - 29) / 6F)));
        gridX = Math.round((W - cellW * 6) / 2F);
        boxTop = top;
        boxBottom = info;
        float y = top + 2 - Math.round(scroll);
        c.clip(top, info);
        c.text("PARTY", 6, y + 1, Theme.mut);
        y += 10;
        partyY = y;
        for (int i = 0; i < 6; i++) slot(c, gridX + i * cellW, y, i < d.party.size() ? Player.mon(d.party.get(i)) : null, Theme.section);
        y += cellH + 3;
        // the box: its name between the arrows, on a colour of its own
        List<Type> all = new ArrayList<>(Dex.TYPES.values());
        int tint = all.get(boxAt % all.size()).color(), wall = Canvas.lerp(Theme.section, tint, 0.3F);
        c.round(gridX - 2, y, gridX + cellW * 6 + 2, y + 13 + cellH * 5 + 1, 2, wall, 1);
        float ax = gridX - 2, bx = gridX + cellW * 6 + 2;
        for (int side = -1; side <= 1; side += 2) {
            float x0 = side < 0 ? ax : bx - 16;
            boolean hot = PhoneUI.hover(x0, y, x0 + 16, y + 13);
            for (int k = 0; k < 4; k++) c.fill(x0 + (side < 0 ? 6 + k : 9 - k), y + 6 - k, x0 + (side < 0 ? 7 + k : 10 - k), y + 7 + k, hot ? Theme.accent : Theme.txt, 3);
            int s = side;
            c.hit(x0, y, x0 + 16, y + 13, p -> flip(s));
            if (dragging && held != null && holdX >= x0 && holdX < x0 + 16 && holdY >= y && holdY < y + 13 && Util.getMillis() - flippedAt > 600) flip(side);   // hold one over an arrow: the next box
        }
        if (naming instanceof Integer) nameBox(c, ax + 17, y, bx - 17);
        else {
            String n = PhoneUI.fit(c, boxName(boxAt), bx - ax - 36);
            c.text(n, Math.round((W - c.width(n)) / 2F), y + 3, PhoneUI.hover(ax + 17, y, bx - 17, y + 13) ? Theme.accent : Theme.txt);
            c.hit(ax + 17, y, bx - 17, y + 13, p -> startName(boxAt, boxName(boxAt)));
        }
        y += 13;
        gridY = y;
        Mon[] in = new Mon[Player.BOX];
        for (Mon m : d.mobs) if (m.box == boxAt && m.slot >= 0 && m.slot < in.length) in[m.slot] = m;
        for (int i = 0; i < in.length; i++) slot(c, gridX + i % 6 * cellW, y + i / 6 * cellH, in[i], Canvas.lerp(Theme.bg, tint, 0.14F));
        endList(c, top, info, y + cellH * 5 + 4);
        if (dragging && held != null) {
            Canvas o = c.overlay(0.8F);
            float s = Math.min(cellW, cellH) + 1;
            o.image(Model.icon(held), holdX - s / 2, holdY - s / 2, s, s, 3);
            o.flush();
        }
    }

    private static void flip(int by) {
        int n = Player.boxes();
        boxAt = Math.floorMod(boxAt + by, n);
        flippedAt = Util.getMillis();
        PhoneUI.clickSound();
    }

    /** One place, in the party or the box. Click a mob for its page, drag it to move it. */
    private static void slot(Canvas c, float x, float y, Mon m, int color) {
        float x1 = x + cellW, y1 = y + cellH, s = Math.min(cellW, cellH) - 5;
        boolean hot = over(boxTop, boxBottom, x, y, x1, y1), to = dragging && held != null && holdX >= x && holdX < x1 && holdY >= y && holdY < y1;
        c.round(x + 1, y + 1, x1 - 1, y1 - 1, 2, hot && m != null && !dragging ? Theme.hover : color, 2);
        if (to) c.outline(x + 1, y + 1, x1 - 1, y1 - 1, Theme.accent, 5);
        if (hot && !dragging) looked = m;   // nothing there: no preview
        if (m == null) return;
        if (!(dragging && held == m)) {
            c.tinted(Model.icon(m), Math.round(x + (cellW - s) / 2), Math.round(y + (cellH - s) / 2), s, s, m.hp <= 0 ? 0xFF606068 : -1, 3);
            if (Save.get().buddy == m.id) c.fill(x1 - 5, y + 2, x1 - 2, y + 5, Theme.accent, 4);
        }
        c.gesture(x, y, x1, y1, new Canvas.Gesture() {
            @Override
            public void press(float[] p) {
                held = m;
                pressX = holdX = p[0];
                pressY = holdY = p[1];
                dragging = false;
            }

            @Override
            public void move(float[] p) {
                holdX = p[0];
                holdY = p[1];
                if (Math.hypot(holdX - pressX, holdY - pressY) > 3) dragging = true;
            }

            @Override
            public void release(float[] p) {
                boolean moved = dragging;
                Mon was = held;
                held = null;
                dragging = false;
                if (p == null || was == null) return;
                if (!moved) show(was);
                else drop(was, p[0], p[1]);
            }
        });
    }

    private static void show(Mon m) {
        PhoneUI.clickSound();
        open = m;
        about = null;
        swipe = 0;
        turned = 0;
        scroll = 0;
        evolving = menu = false;
        releaseArmed = 0;
    }

    private static void drop(Mon m, float x, float y) {
        int col = (int) Math.floor((x - gridX) / cellW), row = (int) Math.floor((y - gridY) / cellH);
        if (col < 0 || col > 5 || y < boxTop || y >= boxBottom) return;
        boolean ok = true;
        if (y >= partyY && y < partyY + cellH) ok = Player.move(m, -1, col);
        else if (row >= 0 && row < 5) ok = Player.move(m, boxAt, row * 6 + col);
        else return;
        if (ok) PhoneUI.clickSound();
        else tell(Player.stuck(m));
    }

    private static List<Mon> results(String q) {
        List<Integer> party = Save.get().party;
        List<Mon> list = new ArrayList<>(Save.get().mobs);
        list.removeIf(m -> !m.name().toLowerCase(java.util.Locale.ROOT).contains(q) && !m.species.toLowerCase(java.util.Locale.ROOT).contains(q)
                && m.dex().types().stream().noneMatch(t -> t.name().toLowerCase(java.util.Locale.ROOT).startsWith(q)));   // by name or type
        list.sort(Comparator.<Mon>comparingInt(m -> party.contains(m.id) ? party.indexOf(m.id) : 99).thenComparing(m -> -m.caughtAt));
        return list;
    }

    /** From one mob's page to the next one's: the search results in their order, or the party and then the boxes. */
    private static void turn(int by) {
        String q = search.get().trim().toLowerCase(java.util.Locale.ROOT);
        List<Mon> all = q.isEmpty() ? new ArrayList<>(Save.get().mobs) : results(q);
        if (q.isEmpty()) {
            Player.tidy();
            List<Integer> party = Save.get().party;
            all.sort(Comparator.comparingInt(m -> m.box < 0 ? party.indexOf(m.id) - Player.PARTY : m.box * Player.BOX + m.slot));
        }
        if (all.size() < 2) return;
        keepName();
        PhoneUI.unfocus();
        open = all.get(Math.floorMod(all.indexOf(open) + by, all.size()));
        if (open.box >= 0) boxAt = open.box;   // the box it's in is the one you come back to
        menu = false;
        about = null;
        releaseArmed = 0;
        turned = by;
        turnedAt = Util.getMillis();
        PhoneUI.clickSound();
    }

    /** Sure about levelling it up? What it costs, and what it does. */
    private static void raise(Canvas c, int W, int H) {
        Mon m = raising;
        if (m == null) return;
        int cost = Player.levelCost(m), have = Player.essence(m.dex());
        if (m.level >= Player.cap() || have < cost || Player.trading(m)) {
            raising = null;
            return;
        }
        int[] was = {m.maxHp(), m.stat(1), m.stat(2), m.stat(3)}, will = new int[4];
        m.level++;
        for (int i = 0; i < 4; i++) will[i] = i == 0 ? m.maxHp() : m.stat(i);
        m.level--;
        String[] n = {"HP", "Attack", "Defense", "Speed"};
        float h = 105, y = Math.round((H - h) / 2F), x0 = 6, x1 = W - 6;
        Canvas o = c.overlay(1.5F);
        o.fill(0, 0, W, H, 0xB0000000, 0);
        o.hit(0, 0, W, H, p -> raising = null);
        o.round(x0, y, x1, y + h, 2, Theme.bg, 1);
        o.outline(x0, y, x1, y + h, Theme.line, 2);
        o.tap(x0, y, x1, y + h, p -> {
        });
        mid(o, PhoneUI.fit(o, "Level up " + m.name() + "?", W - 20), W / 2F, y + 6, Theme.txt);
        mid(o, "Lv " + m.level + " > " + (m.level + 1), W / 2F, y + 18, Theme.mut);
        for (int i = 0; i < 4; i++) {
            o.text(n[i], x0 + 7, y + 32 + i * 10, Theme.mut);
            String v = was[i] + " > " + will[i];
            o.text(v, x1 - 7 - o.width(v), y + 32 + i * 10, will[i] > was[i] ? GREEN : Theme.txt);
        }
        mid(o, PhoneUI.fit(o, "Costs " + cost + " of " + have + " Essence", W - 20), W / 2F, y + 75, Theme.txt);
        button(o, x0 + 5, y + h - 18, W / 2F - 1, y + h - 4, "Cancel", Theme.card, () -> raising = null);
        button(o, W / 2F + 1, y + h - 18, x1 - 5, y + h - 4, "Level up", GREEN, () -> {
            Player.levelUp(m);
            raising = null;
        });
        o.flush();
    }

    /** What a move does, over everything until you click. */
    private static void about(Canvas c, int W, int H) {
        if (about == null) return;
        Move v = about;
        List<String> lines = new ArrayList<>();
        if (v.power() > 0) lines.addAll(PhoneUI.wrap("Deals " + v.type().name() + " damage.", W - 32));
        if (v.power() > 0 && Battle.manual() != null) lines.addAll(PhoneUI.wrap(Dex.effect(Battle.manual().wild.dex().takes(v.type())) + " here.", W - 32));
        if (v.fx().length > 0) lines.addAll(PhoneUI.wrap(v.effect() + ".", W - 32));
        float h = 45 + lines.size() * 10, y = Math.round((H - h) / 2F);
        Canvas o = c.overlay(1.5F);
        o.fill(0, 0, W, H, 0xB0000000, 0);
        o.round(8, y, W - 8, y + h, 2, Theme.bg, 1);
        o.outline(8, y, W - 8, y + h, Theme.line, 2);
        o.exact(true);
        o.image(v.type().icon(), 14, y + 5, 12, 12, 3);
        o.exact(false);
        o.text(PhoneUI.bold(PhoneUI.fit(o, v.name(), W - 46)), 30, y + 7, Theme.txt, 1);
        o.text(PhoneUI.fit(o, v.power() > 0 ? "Power " + v.power() : "Status move", W - 32), 15, y + 21, Theme.mut);
        o.text("Accuracy " + v.accuracy() + "%", 15, y + 31, Theme.mut);
        for (int i = 0; i < lines.size(); i++) o.text(lines.get(i), 15, y + 43 + i * 10, Theme.txt);
        o.hit(0, 0, W, H, p -> about = null);
        o.rightClick(0, 0, W, H, () -> about = null);
        o.flush();
    }

    /** What the search found: three across, each with its level, picture, name and HP. */
    private static void found(Canvas c, int W, float top, float bottom, String q) {
        List<Mon> list = results(q);
        c.clip(top, bottom);
        float w = (W - 8) / 3F, h = 47, y = top + 3 - Math.round(scroll);
        for (int i = 0; i < list.size(); i++) {
            Mon m = list.get(i);
            float x = 2 + i % 3 * w, yy = y + i / 3 * h, mid = x + w / 2;
            if (yy > bottom || yy + h < top) continue;
            if (over(top, bottom, x, yy, x + w, yy + h)) c.round(x + 1, yy, x + w - 1, yy + h - 1, 2, Theme.hover, 1);
            String lv = m.lv(), n = PhoneUI.fit(c, m.name(), w - 4);
            c.text(lv, Math.round(mid - c.width(lv) / 2F), yy + 2, Theme.mut);
            c.tinted(Model.icon(m), Math.round(mid - 9), yy + 12, 18, 18, m.hp <= 0 ? 0xFF606068 : -1, 3);
            c.text(n, Math.round(mid - c.width(n) / 2F), yy + 32, Theme.txt);
            float f = m.hp / (float) m.maxHp();
            bar(c, x + 6, yy + 42, w - 12, 2, f, hpColor(f));
            c.hit(x, yy, x + w, yy + h, p -> {
                if ("pick".equals(sub)) {
                    PhoneUI.clickSound();
                    PhoneUI.unfocus();
                    chosen = m;
                } else show(m);
            });
        }
        endList(c, top, bottom, y + (list.size() + 2) / 3 * h + 2);
        if (list.isEmpty()) centre(c, "No results", top + 30, Theme.mut);
    }

    // ---- one mob

    private static void mid(Canvas c, String s, float x, float y, int color) {
        c.text(s, Math.round(x - c.width(s) / 2F), y, color);
    }

    private static void monPage(Canvas c, int W, int H, Mon m) {
        if (evolving) {
            PhoneUI.backButton(c, "Back", () -> evolving = false);
            c.fill(0, 30, W, 31, Theme.line, 1);
            evolvePage(c, W, H, m);
            return;
        }
        boolean left = InputConstants.isKeyDown(InputConstants.KEY_LEFT), right = InputConstants.isKeyDown(InputConstants.KEY_RIGHT);
        boolean key = (left || right) && Phone.usable() && Minecraft.getInstance().gui.screen() == null && !PhoneUI.focused;
        if (key && !keyWas) turn(left ? -1 : 1);
        keyWas = key;
        m = open;
        if (raising != m) raising = null;
        page(c, W, H, m);
        about(c, W, H);
        raise(c, W, H);
    }

    private static void page(Canvas c, int W, int H, Mon m) {
        c.gesture(0, 12, W, H, new Canvas.Gesture() {   // a swipe, from anywhere that isn't a button
            private float x, y;

            @Override
            public void press(float[] p) {
                x = p[0];
                y = p[1];
            }

            @Override
            public void move(float[] p) {
                swipe = p[0] - x;
            }

            @Override
            public void release(float[] p) {
                swipe = 0;
                if (p != null && Math.abs(p[0] - x) > 18 && Math.abs(p[0] - x) > Math.abs(p[1] - y)) turn(p[0] < x ? 1 : -1);
            }
        });
        Save.Data d = Save.get();
        Species s = m.dex();
        int col = s.type.color();
        float cx = W / 2F, y = 12 - Math.round(scroll);
        // the top: its colour, its level on an arc up to your own, and the mob
        c.fill(0, 0, W, 12, Canvas.lerp(col, 0xFF000000, 0.45F), 1);
        c.clip(12, H);
        c.gradient(0, y, W, y + 84, Canvas.lerp(col, 0xFF000000, 0.45F), Canvas.lerp(col, 0xFFFFFFFF, 0.25F), 1);
        c.text(PhoneUI.bold(m.lv()), Math.round(cx - c.width(PhoneUI.bold(m.lv())) / 2F), y + 3, 0xFFFFFFFF, 1);
        String mark = m.modified ? "Modified" : m.local ? "Local" : "";
        c.text(mark, W - 6 - c.width(mark), y + 3, YELLOW);
        if (m.shiny) c.text("Shiny", 6, y + 3, YELLOW);
        float rad = Math.min(44, cx - 8), base = y + 66, full = Math.min(1, m.level / (float) Math.max(1, Player.cap()));
        boolean egg = m.egg();
        for (int i = 0; i <= 60 && !egg; i++) {
            double a = Math.PI * (1 - i / 60.0);
            float px = cx + (float) Math.cos(a) * rad, py = base - (float) Math.sin(a) * rad;
            c.fill(px, py, px + 1, py + 1, i / 60F <= full ? 0xFFFFFFFF : 0x60FFFFFF, 2);
        }
        double a = Math.PI * (1 - full);
        if (!egg) c.circle(cx + (float) Math.cos(a) * rad - 2, base - (float) Math.sin(a) * rad - 2, 5, 0xFFFFFFFF, 3);
        float in01 = Math.min(1, (Util.getMillis() - turnedAt) / 180F), off = swipe + (turned == 0 ? 0 : turned * (1 - in01) * (1 - in01) * 40);
        c.image(Model.icon(m), Math.round(Math.max(0, Math.min(W - 38, cx - 19 + off))), y + 30, 38, 38, 3);
        if (d.mobs.size() > 1) for (int side = -1; side <= 1; side += 2) {   // arrows to the mobs before and after
            float ax = side < 0 ? 2 : W - 18, ay = y + 38;
            boolean hot = PhoneUI.hover(ax, ay, ax + 16, ay + 22);
            for (int k = 0; k < 5; k++) c.fill(ax + (side < 0 ? 5 + k : 10 - k), ay + 11 - k, ax + (side < 0 ? 6 + k : 11 - k), ay + 12 + k, hot ? 0xFFFFFFFF : 0xB0FFFFFF, 3);
            int by1 = side;
            c.hit(ax, ay, ax + 16, ay + 22, p -> turn(by1));
        }
        y += 76;
        // the card under it
        c.rowFill(0, y, W, H + 200, true, false, Theme.bg, 4);
        y += 6;
        if (naming == m) nameBox(c, cx - 42, y - 2, cx + 42);
        else {
            var name = PhoneUI.bold(PhoneUI.fit(c, m.name(), W - 40));
            float w = c.width(name), x = Math.round(cx - w / 2);
            boolean hot = PhoneUI.hover(x - 3, y - 2, x + w + 13, y + 11);
            c.text(name, x, y, hot ? Theme.accent : Theme.txt, 1);
            for (int i = 0; i < 5; i++) c.fill(x + w + 4 + i, y + 5 - i, x + w + 6 + i, y + 7 - i, hot ? Theme.accent : Theme.mut, 5);   // a pencil
            c.hit(x - 3, y - 2, x + w + 13, y + 11, p -> startName(m, m.name()));
        }
        y += 13;
        if (!m.name().equals(m.species)) {
            mid(c, m.species, cx, y, Theme.mut);
            y += 11;
        }
        float f = m.hp / (float) m.maxHp(), half = W * 0.3F;
        if (!egg) {
            c.fill(cx - half, y, cx + half, y + 3, Theme.line, 5);
            if (f > 0) c.fill(cx - half, y, cx - half + Math.max(1, half * 2 * f), y + 3, hpColor(f), 6);
            mid(c, m.hp + " / " + m.maxHp() + " HP", cx, y + 6, Theme.txt);
            y += 20;
        } else y += 3;
        List<Type> ts = s.types();
        float tw = -8;
        for (Type t : ts) tw += 12 + c.width(t.name()) + 8;
        float tx = Math.round(cx - tw / 2);
        for (Type t : ts) {
            c.exact(true);
            c.image(t.icon(), tx, y - 1, 10, 10, 5);
            c.exact(false);
            c.text(t.name(), tx + 12, y, Theme.txt);
            tx += 20 + c.width(t.name());
        }
        y += 14;
        String[] n = {"Attack", "Defense", "Speed"};
        for (int i = 0; i < 3 && !egg; i++) {
            float x = W * (i * 2 + 1) / 6F;
            mid(c, m.stat(i + 1) + "", x, y, Theme.txt);
            mid(c, n[i], x, y + 10, Theme.mut);
            if (i > 0) c.fill(W * i / 3F, y, W * i / 3F + 1, y + 18, Theme.line, 5);
        }
        if (!egg) y += 23;
        c.fill(8, y, W - 8, y + 1, Theme.line, 5);
        y += 5;
        int have = Player.essence(s), cost = Player.levelCost(m), evo = Player.evolveCost(m);
        mid(c, have + "", cx, y, Theme.txt);
        mid(c, PhoneUI.fit(c, s.family + " Essence", W - 12), cx, y + 10, Theme.mut);
        y += 23;
        if (d.buddy == m.id) {   // how far it is to the next one: walking, and away from the keyboard
            y = next(c, W, y, "Walk", (int) d.buddyWalked + " / " + Player.WALK + "m", (float) (d.buddyWalked / Player.WALK));
            y = next(c, W, y, "AFK", (int) (d.buddyAfk / 60) + " / 60 min", (float) (d.buddyAfk / Player.AFK)) + 3;
        }
        boolean capped = m.level >= Player.cap(), busy = Player.trading(m);
        if (busy) {
            mid(c, "In a trade", cx, y, YELLOW);
            y += 12;
        }
        if (m.level < Player.MAX_LEVEL && !egg) {
            pill(c, W, y, "LEVEL UP", cost, capped || have < cost || busy ? null : () -> raising = m);
            y += 19;
            if (capped) {
                mid(c, PhoneUI.fit(c, "Raise your own level first", W - 10), cx, y, Theme.fnt);
                y += 12;
            }
        }
        if (!s.evolutions.isEmpty()) {
            pill(c, W, y, egg ? "HATCH" : "EVOLVE", evo, have < evo || busy ? null : egg ? () -> {
                if (!Player.evolve(m, s.evolutions.get(0))) return;
                spawned = m;   // the same animation as a spawner, with the egg in place of the cage
                fromEgg = true;
                spawnedAt = Util.getMillis();
                revealed = false;
                open = null;
            } : () -> {
                evolving = true;
                scroll = 0;
            });
            y += 19;
        }
        y += 3;
        c.fill(8, y, W - 8, y + 1, Theme.line, 5);
        y += 6;
        for (Move v : m.moves()) {
            c.exact(true);
            c.image(v.type().icon(), 8, y - 1, 10, 10, 5);
            c.exact(false);
            c.text(v.name(), 21, y, Theme.txt);
            String r = v.power() > 0 ? v.power() + "" : "Status";
            c.text(r, W - 9 - c.width(r), y, Theme.mut);
            c.rightClick(4, y - 3, W - 5, y + 10, () -> about = v);
            y += 13;
        }
        if (egg) for (String l : PhoneUI.wrap("Defeat the Ender Dragon for 5 Essence each time", W - 16)) {
            mid(c, l, cx, y, Theme.mut);
            y += 10;
        }
        else if (m.moves().isEmpty()) {
            mid(c, "No moves", cx, y, Theme.fnt);
            y += 13;
        }
        y += 3;
        if (m.from != null) {
            mid(c, PhoneUI.fit(c, "From " + m.from, W - 10), cx, y, Theme.fnt);
            y += 11;
        }
        mid(c, PhoneUI.fit(c, "Caught " + date(m.caughtAt), W - 10), cx, y, Theme.fnt);
        y += 32;
        endList(c, 12, H, y);
        // over it: close, and the menu
        Canvas o = c.overlay(1);
        float by = H - 21, mx = W - 22;
        if (menu) {
            o.fill(0, 0, W, H, 0xC0000000, 0);
            o.hit(0, 0, W, H, p -> menu = false);
            boolean in = d.party.contains(m.id), armed = Util.getMillis() - releaseArmed < 3000;
            float my = by - 19;
            my = item(o, W, my, armed ? "Tap again to release" : "Release", armed ? RED : Theme.card, d.mobs.size() <= 1 || in && d.party.size() <= 1 || Player.trading(m) ? null : () -> {
                if (Util.getMillis() - releaseArmed > 3000) {
                    releaseArmed = Util.getMillis();
                    return;
                }
                menu = false;
                Player.release(m);
                tell(m.name() + " was released");
            });
            for (Items b : new Items[]{Items.GLOW_BERRIES, Items.SWEET_BERRIES})
                if (b.count() > 0 && m.hp < m.maxHp() && !egg) my = item(o, W, my, b.label + " x" + b.count(), Theme.card, () -> b.feed(m));
            if (!egg) my = item(o, W, my, d.buddy == m.id ? "Stop being buddy" : "Make buddy", Theme.card, () -> {
                Player.setBuddy(m);
                menu = false;
            });
            if (in && d.party.indexOf(m.id) > 0) my = item(o, W, my, "Goes first", Theme.card, () -> {
                Player.lead(m);
                menu = false;
            });
            if (!egg) item(o, W, my, in ? "Send to box" : d.party.size() < Player.PARTY ? "Add to party" : "Party is full", Theme.card,
                    in ? d.party.size() <= 1 ? null : () -> party(m) : d.party.size() >= Player.PARTY ? null : () -> party(m));
        }
        float x0 = menu ? mx : Math.round(cx - 8);
        roundButton(o, x0, by, true, () -> {
            if (menu) menu = false;
            else {
                open = null;
                scroll = 0;
            }
        });
        if (!menu) roundButton(o, mx, by, false, () -> menu = true);
        o.flush();
    }

    private static void party(Mon m) {
        Player.toggleParty(m);
        menu = false;
    }

    private static float item(Canvas o, int W, float y, String label, int color, Runnable go) {
        String l = PhoneUI.fit(o, label, W - 24);
        button(o, W - 18 - o.width(l), y, W - 6, y + 15, l, color, go);
        return y - 18;
    }

    /** A round floating button: a cross, or the three lines of a menu. */
    private static void roundButton(Canvas o, float x, float y, boolean cross, Runnable go) {
        boolean hot = PhoneUI.hover(x, y, x + 17, y + 17);
        o.circle(x, y, 17, hot ? Theme.dark(Theme.accent) : Theme.accent, 2);
        if (cross) for (int i = 0; i < 7; i++) {
            o.fill(x + 5 + i, y + 5 + i, x + 6 + i, y + 6 + i, 0xFFFFFFFF, 3);
            o.fill(x + 11 - i, y + 5 + i, x + 12 - i, y + 6 + i, 0xFFFFFFFF, 3);
        }
        else for (int i = 0; i < 3; i++) o.fill(x + 5, y + 5 + i * 3, x + 12, y + 6 + i * 3, 0xFFFFFFFF, 3);
        o.hit(x, y, x + 17, y + 17, p -> {
            PhoneUI.clickSound();
            go.run();
        });
    }

    private static float next(Canvas c, int W, float y, String label, String how, float part) {
        c.text(label, 9, y, Theme.mut);
        c.text(how, W - 9 - c.width(how), y, Theme.mut);
        c.fill(9, y + 10, W - 9, y + 12, Theme.line, 5);
        if (part > 0) c.fill(9, y + 10, 9 + Math.max(1, (W - 18) * Math.min(1, part)), y + 12, Theme.accent, 6);
        return y + 16;
    }

    /** A wide button with what it costs (in essence) at its right end. */
    private static void pill(Canvas c, int W, float y, String label, int cost, Runnable go) {
        float x1 = W - 8, split = Math.round(W * 0.62F);
        boolean hot = go != null && PhoneUI.hover(8, y, x1, y + 16);
        c.round(8, y, x1, y + 16, 2, Theme.section, 5);
        c.round(8, y, split, y + 16, 2, go == null ? Theme.card : hot ? Theme.dark(GREEN) : GREEN, 6);
        mid(c, label, (8 + split) / 2, y + 4, go == null ? Theme.fnt : 0xFFFFFFFF);
        mid(c, cost + "", (split + x1) / 2, y + 4, go == null ? Theme.fnt : Theme.txt);
        if (go != null) c.hit(8, y, x1, y + 16, p -> {
            PhoneUI.clickSound();
            go.run();
        });
    }

    private static String date(long at) {
        return java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH));
    }

    private static void evolvePage(Canvas c, int W, int H, Mon m) {
        float top = 31, y = top + 5 - Math.round(scroll);
        c.clip(top, H);
        c.text(PhoneUI.fit(c, "Evolve " + m.name() + " into", W - 12), 6, y, Theme.txt);
        y += 14;
        for (Species s : m.dex().evolutions) {
            boolean hot = over(top, H, 4, y, W - 6, y + 22);
            c.round(4, y, W - 6, y + 22, 2, hot ? Theme.hover : Theme.section, 1);
            mob(c, s, 7, y + 3, 16);
            c.text(s.name, 27, y + 2, Theme.txt);
            types(c, s, 27, y + 12, 8);
            c.hit(4, y, W - 6, y + 22, p -> {
                Player.evolve(m, s);
                evolving = false;
                scroll = 0;
            });
            y += 24;
        }
        button(c, 4, y + 2, W - 6, y + 16, "Cancel", Theme.card, () -> evolving = false);
        endList(c, top, H, y + 20);
    }

    // ---- the Bestiary

    private static void bestiary(Canvas c, int W, int H) {
        Save.Data d = Save.get();
        title(c, "Bestiary", d.caught.size() + "/" + Dex.ALL.size());
        float top = 31, bottom = H - BAR, y = top + 2 - Math.round(scroll);
        c.clip(top, bottom);
        for (Species s : Dex.ALL) {
            if (y + 16 > top && y < bottom) {
                boolean seen = d.seen.containsKey(s.name), got = d.caught.containsKey(s.name);
                if (seen && over(top, bottom, 0, y, W - 5, y + 16)) c.round(2, y, W - 6, y + 15, 2, Theme.hover, 1);
                c.tinted(Model.icon(s), 5, y + 2, 12, 12, seen ? -1 : 0xFF303034, 3);
                c.text(PhoneUI.fit(c, seen ? s.name : "???", W - 60), 21, y + 4, got ? Theme.txt : Theme.mut);
                String n = got ? "x" + d.caught.get(s.name) : "#" + s.number;
                c.text(n, W - 9 - c.width(n), y + 4, got ? Theme.mut : Theme.fnt);
                if (seen) c.hit(0, y, W - 5, y + 16, p -> {
                    entry = s;
                    scroll = 0;
                });
            }
            y += 16;
        }
        endList(c, top, bottom, y + 2);
    }

    private static void entryPage(Canvas c, int W, int H, Species s) {
        Save.Data d = Save.get();
        PhoneUI.backButton(c, "Bestiary", () -> {
            entry = null;
            scroll = 0;
        });
        c.text("#" + s.number, W - 6 - c.width("#" + s.number), 18, Theme.mut);
        c.fill(0, 30, W, 31, Theme.line, 1);
        float top = 31, y = top + 5 - Math.round(scroll);
        c.clip(top, H);
        mob(c, s, 6, y, 28);
        c.text(PhoneUI.bold(PhoneUI.fit(c, s.name, W - 46)), 39, y, Theme.txt, 1);
        c.text(s.rarity.label, 39, y + 10, Theme.mut);
        c.text("Seen " + d.seen.getOrDefault(s.name, 0) + ", caught " + d.caught.getOrDefault(s.name, 0), 39, y + 20, Theme.mut);
        y += 36;
        List<Type> weak = new ArrayList<>(), resist = new ArrayList<>();
        for (Type t : Dex.TYPES.values()) {
            if (s.takes(t) > 1) weak.add(t);
            if (s.takes(t) < 1) resist.add(t);
        }
        y = typeRow(c, W, "Type", s.types(), y);
        y = typeRow(c, W, "Weak to", weak, y);
        y = typeRow(c, W, "Resists", resist, y);
        c.text("FAMILY", 6, y + 2, Theme.mut);
        y += 13;
        for (Species f : Dex.ALL) {
            if (!f.family.equals(s.family)) continue;
            boolean seen = d.seen.containsKey(f.name);
            c.text("Stage " + f.stage, 6, y, Theme.fnt);
            c.text(PhoneUI.fit(c, seen ? f.name : "???", W - 58), 50, y, f == s ? Theme.accent : seen ? Theme.txt : Theme.mut);
            y += 11;
        }
        endList(c, top, H, y + 4);
    }

    private static float typeRow(Canvas c, int W, String label, List<Type> list, float y) {
        c.text(label, 6, y + 2, Theme.mut);
        if (list.isEmpty()) c.text("Nothing", 50, y + 2, Theme.fnt);
        float x = 50;
        c.exact(true);
        for (Type t : list) {
            if (x + 12 > W - 6) {
                x = 50;
                y += 14;
            }
            c.image(t.icon(), x, y, 12, 12, 3);
            x += 14;
        }
        c.exact(false);
        return y + 16;
    }

    // ---- the bag

    private static void bagPage(Canvas c, int W, int H) {
        Save.Data d = Save.get();
        title(c, "Bag", "");
        float top = 31, bottom = H - BAR, y = top + 4 - Math.round(scroll);
        c.clip(top, bottom);
        boolean none = true;
        for (Items i : Items.values()) {
            if (i.count() <= 0) continue;
            none = false;
            c.image(i.icon, 6, y, 16, 16, 3);
            c.text(i.label, 27, y, Theme.txt);
            c.text(i.about, 27, y + 9, Theme.mut);
            String n = "x" + i.count();
            c.text(n, W - 9 - c.width(n), y, Theme.txt);
            y += 21;
        }
        if (none) {
            c.text(PhoneUI.fit(c, "Nothing yet. Ring a bell!", W - 12), 6, y, Theme.fnt);
            y += 14;
        }
        c.text("SPAWNERS", 6, y + 2, Theme.mut);
        y += 13;
        if (d.spawners.isEmpty()) {
            for (String l : PhoneUI.wrap("Ring bells to find some. Press Hatch, then walk.", W - 16)) {
                c.text(l, 6, y, Theme.fnt);
                y += 10;
            }
        }
        for (Save.Hatch h : d.spawners) {
            String n = Math.min(h.metres, (int) h.walked) + "/" + h.metres + "m";
            c.text(Items.distance(h.metres), 6, y, Theme.txt);
            c.text(n, 6, y + 10, Theme.mut);
            bar(c, 6, y + 20, W - 15, 3, (float) (h.walked / h.metres), h.on ? Theme.accent : Theme.fnt);
            if (y + 15 > top && y < bottom) button(c, W - 46, y + 2, W - 9, y + 16, h.on ? "Stop" : "Hatch", h.on ? Theme.card : Theme.accent, () -> {
                h.on = !h.on;
                Save.changed();
            });
            y += 28;
        }
        endList(c, top, bottom, y + 12);
    }

    // ---- you

    private static void you(Canvas c, int W, int H) {
        Save.Data d = Save.get();
        title(c, "You", d.modified ? "Modified" : "");
        float top = 31, bottom = H - BAR, y = top + 6 - Math.round(scroll);
        c.clip(top, bottom);
        Minecraft mc = Minecraft.getInstance();
        c.face(People.skin(mc.player.getUUID()), 6, y, 24, 3);
        c.text(PhoneUI.bold(PhoneUI.fit(c, mc.getUser().getName(), W - 44)), 35, y + 2, Theme.txt, 1);
        c.text("Level " + d.level, 35, y + 13, Theme.mut);
        float up = y;
        y += 30;
        boolean max = d.level >= Player.MAX_LEVEL;
        bar(c, 6, y, W - 14, 4, max ? 1 : d.xp / (float) Player.needed(d.level), Theme.accent);
        c.text(max ? "Max level" : d.xp + "/" + Player.needed(d.level) + " XP", 6, y + 7, Theme.mut);
        c.hit(0, up, W - 6, y + 17, p -> openLevels());
        y += 21;
        int waiting = Player.unclaimed();
        button(c, 6, y, W - 8, y + 14, waiting > 0 ? "Level rewards (" + waiting + ")" : "Level rewards", waiting > 0 ? Theme.accent : Theme.card, EarthApp::openLevels);
        y += 17;
        button(c, 6, y, W - 8, y + 14, "Friends", news() ? Theme.accent : Theme.card, () -> go("friends"));
        y += 17;
        button(c, 6, y, W - 8, y + 14, d.hidden ? "Mobs in world: Off" : "Mobs in world: On", d.hidden ? Theme.card : GREEN, () -> {
            d.hidden = !d.hidden;
            Save.changed();
        });
        y += 20;
        Mon b = Player.buddy();
        String[][] rows = {{"Walked", d.walked < 1000 ? (int) d.walked + "m" : String.format(java.util.Locale.ROOT, "%.1f km", d.walked / 1000)},
                {"Mobs caught", d.caught.values().stream().mapToInt(Integer::intValue).sum() + ""}, {"Bestiary", d.caught.size() + "/" + Dex.ALL.size()},
                {"Bells rung", d.bells + ""}, {"Buddy", b == null ? "None" : b.name()}, {"Started", date(d.startedAt)}};
        for (String[] r : rows) {
            c.text(r[0], 6, y, Theme.mut);
            c.text(r[1], W - 9 - c.width(r[1]), y, Theme.txt);
            y += 12;
        }
        y += 6;
        String say = newStep == 0 ? d.modified ? "This save file was changed outside the game, so it's marked Modified for good." : ""
                : newStep == 1 ? "A new save starts from nothing: your mobs, items and level will be gone." : "Last check: delete this save and start over?";
        if (!say.isEmpty()) for (String l : PhoneUI.wrap(say, W - 14)) {
            c.text(l, 6, y, newStep == 2 ? RED : Theme.mut);
            y += 10;
        }
        y += 3;
        if (newStep == 0) button(c, 6, y, W - 8, y + 14, "Restart account", Theme.card, () -> newStep = 1);
        else {
            button(c, 6, y, W / 2F - 2, y + 14, "Cancel", Theme.card, () -> newStep = 0);
            button(c, W / 2F + 2, y, W - 8, y + 14, newStep == 1 ? "Continue" : "Delete", RED, () -> {
                if (newStep++ == 1) return;
                newStep = 0;
                Save.startNew();
                tab = boxAt = 0;
                looked = null;
            });
        }
        y += 18;
        endList(c, top, bottom, y + 4);
    }

    // ---- a spawner going off

    private static final Identifier CAGE = Identifier.withDefaultNamespace("textures/block/spawner.png"), FLAME = Identifier.withDefaultNamespace("textures/particle/flame.png");
    private static final int SPIN = 2400, FLASH = 350;

    /** The cage rattles with something turning in it, faster and faster; a flash; and there it is. */
    private static void spawning(Canvas c, int W, int H, Mon m) {
        long t = Util.getMillis() - spawnedAt;
        float cx = W / 2F, cy = H * 0.42F;
        if (t < SPIN) {
            float k = t / (float) SPIN, size = 44, shake = k * k * 3;
            c.fill(0, 12, W, H, 0xFF0E0E14, 1);
            float x = cx - size / 2 + (float) Math.sin(t / 17.0) * shake, y = cy - size / 2 + (float) Math.cos(t / 13.0) * shake;
            c.exact(true);
            float wide = 24 * Math.abs((float) Math.cos(t / 1000.0 * (3 + k * 14)));
            c.tinted(Model.icon(m), cx - wide / 2, cy - 12, Math.max(1, wide), 24, 0xFF050508, 2);   // too dark to tell what it is
            c.image(fromEgg ? Model.icon(dev.p01t3rearth.Dex.get("Dragon Egg")) : CAGE, x, y, size, size, 3);
            for (int i = 0; i < 12; i++) {   // flames, more of them as it goes
                if (i > 3 + k * 9) break;
                float life = (t / 700F + i * 0.37F) % 1, s = 7 * (1 - life);
                double a = i * 2.4 + Math.floor(t / 700F + i * 0.37F) * 1.7;
                c.image(FLAME, cx + (float) Math.cos(a) * size * 0.62F - s / 2, cy + (float) Math.sin(a) * size * 0.5F - life * 18 - s / 2, s, s, 4);
            }
            c.exact(false);
            mid(c, "Something's coming...", cx, H - 26, 0xFFA6A6B4);
            c.tap(0, 12, W, H, p -> spawnedAt = Util.getMillis() - SPIN);   // skip ahead
            return;
        }
        if (!revealed) {
            revealed = true;
            Sfx.notify(m.shiny ? 1.6F : 1.2F);
        }
        float in = Math.min(1, (t - SPIN) / 420F), over = 1 + 2.7F * (float) Math.pow(in - 1, 3) + 1.7F * (float) Math.pow(in - 1, 2);   // a little past full size and back
        int col = m.dex().type.color();
        c.gradient(0, 12, W, H, Canvas.lerp(col, 0xFF000000, 0.35F), Canvas.lerp(col, 0xFF000000, 0.75F), 1);
        float size = Math.max(1, 52 * over);
        c.image(Model.icon(m), cx - size / 2, cy - size / 2 - 8, size, size, 3);
        float y = cy + 26;
        var name = PhoneUI.bold((m.shiny ? "Shiny " : "") + m.species);
        c.text(name, Math.round(cx - c.width(name) / 2F), y, m.shiny ? 0xFFFFE27A : 0xFFFFFFFF, 1);
        mid(c, m.dex().rarity.label + "  Lv " + m.level, cx, y + 12, 0xFFE0E0E8);
        float tx = Math.round(cx - m.dex().types().size() * 6);
        types(c, m.dex(), tx, y + 24, 11);
        if (!fromEgg) mid(c, PhoneUI.fit(c, "+" + Player.SPAWN_ESSENCE + " " + m.dex().family + " Essence", W - 10), cx, y + 39, 0xFFE0E0E8);
        float flash = 1 - (t - SPIN) / (float) FLASH;
        if (flash > 0) c.fill(0, 12, W, H, Math.round(flash * 255) << 24 | 0xFFFFFF, 9);
        if (t - SPIN < 700) return;
        mid(c, "Tap to continue", cx, H - 16, 0xFFFFFFFF);
        c.hit(0, 12, W, H, p -> {
            PhoneUI.clickSound();
            spawned = null;
        });
    }

    // ---- levels and what they give

    private static void go(String page) {
        sub = page;
        scroll = 0;
        chosen = null;
    }

    private static final int ROW = 31;

    private static void openLevels() {
        go("level");
        scroll = maxScroll = Math.max(0, (Save.get().level - 3) * ROW);   // near your own
    }

    private static void levelPage(Canvas c, int W, int H) {
        Save.Data d = Save.get();
        PhoneUI.backButton(c, "You", () -> go(null));
        boolean max = d.level >= Player.MAX_LEVEL;
        var big = PhoneUI.bold("Level " + d.level);
        c.text(big, W - 6 - c.width(big), 18, Theme.txt, 1);
        bar(c, 6, 33, W - 12, 4, max ? 1 : d.xp / (float) Player.needed(d.level), Theme.accent);
        String xp = max ? "Max level" : d.xp + "/" + Player.needed(d.level) + " XP";
        mid(c, xp, W / 2F, 40, Theme.mut);
        float top = 51, bottom = H;
        int n = Player.unclaimed();
        if (n > 1) {
            bottom = H - 21;
            button(c, 6, H - 18, W - 6, H - 4, "Claim all (" + n + ")", Theme.accent, () -> {
                for (int i = 2; i <= Save.get().level; i++) Player.claim(i);
            });
        }
        c.fill(0, top - 1, W, top, Theme.line, 1);
        float y = top + 3 - Math.round(scroll);
        c.clip(top, bottom);
        for (int l = 2; l <= Player.MAX_LEVEL; l++, y += ROW) {
            if (y > bottom || y + ROW < top) continue;
            boolean got = d.claimed.contains(l), can = Player.canClaim(l);
            c.round(4, y, W - 7, y + ROW - 3, 2, can ? Canvas.lerp(Theme.section, Theme.accent, 0.25F) : Theme.section, 1);
            c.text("Level " + l, 8, y + 4, l <= d.level ? Theme.txt : Theme.mut);
            if (can) {
                int level = l;
                if (y + 14 > top && y < bottom) button(c, W - 44, y + 2, W - 9, y + 13, "Claim", Theme.accent, () -> Player.claim(level));
            } else {
                String s = got ? "Claimed" : "";
                c.text(s, W - 11 - c.width(s), y + 4, Theme.fnt);
            }
            float x = 7;
            for (var e : Player.rewards(l).entrySet()) {
                c.tinted(e.getKey().icon, x, y + 15, 11, 11, got ? 0xFF707078 : -1, 3);
                String k = e.getValue() + "";
                c.text(k, x + 11, y + 17, got ? Theme.fnt : l <= d.level ? Theme.txt : Theme.mut);
                x += 14 + c.width(k);
            }
        }
        endList(c, top, bottom, y);
    }

    // ---- friends and trades

    /** The trade on the screen right now. */
    static boolean looking(Trade t) {
        return Phone.held() && PhoneUI.page == PhoneUI.Page.ADDON && !LockScreen.locked && "trade".equals(sub) && t.id.equals(trade);
    }

    /** A trade that's waiting for you. */
    private static boolean news() {
        for (Trade t : Save.get().trades.values()) if (yourTurn(t)) return true;
        return false;
    }

    private static boolean yourTurn(Trade t) {
        return t.mine ? t.state == State.OFFERED : t.state == State.ASKED;
    }

    private static void openTrade(Trade t) {
        go("trade");
        trade = t.id;
        friend = UUID.fromString(t.other);
    }

    private static float left(Canvas c, int W, float y) {
        int n = EarthTrades.left();
        c.text(n + " of " + EarthTrades.FREE + " trades left", 6, y, n > 0 ? Theme.txt : RED);
        c.text(PhoneUI.fit(c, "Resets in " + EarthTrades.reset(), W - 12), 6, y + 10, Theme.mut);
        return y + 23;
    }

    private static void friendsPage(Canvas c, int W, int H) {
        PhoneUI.backButton(c, "You", () -> go(null));
        c.text(PhoneUI.bold("Friends"), W - 6 - c.width(PhoneUI.bold("Friends")), 18, Theme.txt, 1);
        c.fill(0, 30, W, 31, Theme.line, 1);
        float top = 31, y = top + 5 - Math.round(scroll);
        c.clip(top, H);
        y = left(c, W, y);
        List<UUID> friends = EarthTrades.friends();
        List<UUID> order = new ArrayList<>();
        for (Trade t : EarthTrades.list()) if (!order.contains(UUID.fromString(t.other))) order.add(UUID.fromString(t.other));   // open trades first
        for (UUID u : friends) if (!order.contains(u)) order.add(u);
        for (UUID u : order) {
            Trade t = EarthTrades.with(u);
            boolean hot = over(top, H, 2, y, W - 6, y + 24);
            c.round(3, y, W - 6, y + 23, 2, hot ? Theme.hover : Theme.section, 1);
            c.face(People.skin(u), 6, y + 3, 16, 3);
            c.text(PhoneUI.fit(c, People.name(u), W - 36), 26, y + 3, Theme.txt);
            String s = t == null ? "Trade" : t.mine ? t.state == State.OFFERED ? "Made an offer" : "Asked to trade" : t.state == State.ASKED ? "Wants to trade" : "Waiting for them";
            c.text(PhoneUI.fit(c, s, W - 36), 26, y + 12, t != null && yourTurn(t) ? Theme.accent : Theme.mut);
            c.hit(2, y, W - 6, y + 24, p -> {
                PhoneUI.clickSound();
                if (t != null) openTrade(t);
                else {
                    go("pick");
                    friend = u;
                    trade = null;
                    search.set("");
                }
            });
            y += 25;
        }
        if (order.isEmpty()) for (String l : PhoneUI.wrap(EssentialBridge.status == EssentialBridge.Status.MISSING ? "Trading needs Essential" : "Add friends in Contacts to trade with them", W - 14)) {
            c.text(l, 6, y, Theme.fnt);
            y += 10;
        }
        endList(c, top, H, y + 4);
    }

    /** Choosing the mob you'd give, and a last look at it. */
    private static void pickPage(Canvas c, int W, int H) {
        Trade t = trade == null ? null : EarthTrades.get(trade);
        if (chosen != null && !Save.get().mobs.contains(chosen)) chosen = null;
        PhoneUI.backButton(c, "Back", () -> {
            if (chosen != null) chosen = null;
            else if (t != null) openTrade(t);
            else go("friends");
        });
        c.face(People.skin(friend), W - 20, 15, 12, 3);
        c.fill(0, 30, W, 31, Theme.line, 1);
        if (chosen != null) {
            float y = card(c, W, 36, "YOU GIVE", chosen, null);
            y = left(c, W, y + 2);
            boolean can = EarthTrades.left() > 0 && !Player.trading(chosen);
            Mon m = chosen;
            button(c, 6, H - 20, W - 6, H - 5, t == null ? "Ask to trade" : "Offer this", GREEN, !can ? null : () -> {
                Trade now = t;
                if (t == null) now = EarthTrades.ask(friend, m);
                else EarthTrades.offer(t, m);
                if (now != null) openTrade(now);
            });
            return;
        }
        PhoneUI.searchBar(c, search, 33);
        found(c, W, 49, H, search.get().trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** One side of a trade: the mob, how strong it is, and anything to know about it. */
    private static float card(Canvas c, int W, float y, String label, Mon m, String none) {
        c.text(label, 6, y, Theme.mut);
        y += 10;
        if (m == null) {
            c.round(4, y, W - 6, y + 20, 2, Theme.section, 1);
            c.text(PhoneUI.fit(c, none, W - 18), 9, y + 6, Theme.fnt);
            return y + 24;
        }
        String marks = (m.shiny ? "Shiny " : "") + (m.modified ? "Modified" : m.local ? "Local" : "");
        float h = marks.isEmpty() ? 48 : 58;
        c.round(4, y, W - 6, y + h, 2, Theme.section, 1);
        c.image(Model.icon(m), 8, y + 4, 20, 20, 3);
        c.text(PhoneUI.fit(c, m.species, W - 44), 32, y + 4, Theme.txt);
        String lv = m.lv();
        c.text(lv, 32, y + 14, Theme.mut);
        types(c, m.dex(), 36 + c.width(lv), y + 14, 8);
        String[] n = {"HP", "Atk", "Def", "Spd"};
        for (int i = 0; i < 4; i++) {
            float x = 5 + (W - 12) * (i * 2 + 1) / 8F;
            if (m.egg()) break;
            mid(c, (i == 0 ? m.maxHp() : m.stat(i)) + "", x, y + 28, Theme.txt);
            mid(c, n[i], x, y + 37, Theme.mut);
        }
        if (h > 48) c.text(marks.trim(), 8, y + 47, YELLOW);
        return y + h + 4;
    }

    private static void tradePage(Canvas c, int W, int H) {
        Trade t = EarthTrades.get(trade);
        if (t == null) {
            go("friends");
            return;
        }
        PhoneUI.backButton(c, "Friends", () -> go("friends"));
        c.face(People.skin(friend), W - 20, 15, 12, 3);
        c.fill(0, 30, W, 31, Theme.line, 1);
        String who = EarthTrades.name(t);
        boolean wait = EarthTrades.waiting(t);
        int buttons = !t.open() || wait ? 0 : yourTurn(t) ? 2 : 1;
        float top = 31, bottom = buttons == 0 ? H : H - 21, y = top + 5 - Math.round(scroll);
        c.clip(top, bottom);
        String say = switch (t.state) {
            case DONE -> "Traded!";
            case OFF -> "Trade called off";
            case OFFERED -> wait ? "Sending..." : t.mine ? "Happy with this?" : "Waiting for " + who;
            default -> t.mine ? "Waiting for " + who : who + " wants to trade";
        };
        for (String l : PhoneUI.wrap(say, W - 14)) {
            c.text(l, 6, y, t.state == State.DONE ? GREEN : Theme.txt);
            y += 10;
        }
        y += 3;
        Mon theirs = t.show(t.theirs), ours = t.show(t.ours);
        y = card(c, W, y, "YOU GET", theirs, "Not picked yet");
        if (theirs != null && t.open() && theirs.level > Player.cap()) for (String l : PhoneUI.wrap("Drops to level " + Player.cap() + ", as high as yours can be", W - 14)) {
            c.text(l, 6, y - 1, Theme.mut);
            y += 10;
        }
        y = card(c, W, y, "YOU GIVE", ours, "Not picked yet");
        endList(c, top, bottom, y + 2);
        if (buttons == 1) button(c, 6, H - 18, W - 6, H - 4, "Call off", Theme.card, () -> EarthTrades.cancel(t));
        if (buttons == 2) {
            button(c, 6, H - 18, W / 2F - 1, H - 4, "Decline", Theme.card, () -> EarthTrades.cancel(t));
            button(c, W / 2F + 1, H - 18, W - 6, H - 4, t.mine ? "Trade" : "Pick", GREEN, () -> {
                if (t.mine) EarthTrades.confirm(t);
                else {
                    go("pick");
                    search.set("");
                }
            });
        }
    }

    // its messages in the Chat app

    @Override
    protected String chatText(String kind) {
        return switch (kind) {
            case "req" -> "wants to trade";
            case "off" -> "Made an offer";
            case "yes" -> "Trade complete";
            default -> "Called off the trade";
        };
    }

    @Override
    protected String chatStatus(String kind, String who) {
        return switch (kind) {
            case "req" -> null;
            case "off" -> who + " made an offer \u00b7 Trade";
            case "yes" -> "Trade complete";
            case "no" -> who + " called it off \u00b7 Trade";
            default -> "";
        };
    }

    @Override
    protected String[] chatButtons(String id) {
        return EarthTrades.get(id) == null ? null : new String[]{"Open"};
    }

    @Override
    protected void chatButton(String id, String which) {
        Trade t = EarthTrades.get(id);
        if (t == null || Battle.manual() != null) return;
        PhoneUI.openAddon(this);
        tab = 4;
        openTrade(t);
    }

    // ---- the battle controller

    private static void battle(Canvas c, int W, int H, Battle b) {
        boolean wide = W > H;
        fighter(c, 4, 13, wide ? W / 2F - 2 : W - 4, b.wild, true);
        fighter(c, wide ? W / 2F + 2 : 4, wide ? 13 : 45, W - 4, b.shown, false);
        List<Move> known = b.shown.mon.moves();
        boolean words = H >= 205;   // room to say how well each move works; else arrows
        int tall = 16;
        if (words) for (Move v : known) tall = Math.max(tall, v.power() > 0 && Dex.effect(b.wild.dex().takes(v.type())).contains(" ") ? 31 : 22);
        float low = H - 19 - 2 * (tall + 1), y = wide ? 45 : 77;
        // what's happening
        c.round(4, y, W - 4, low - 3, 2, Theme.section, 1);
        boolean busy = b.playing();
        if (b.mustSwap()) bag = "party";
        if (busy || bag == null) history(c, W, y, low - 3, b, busy ? "" : b.mustSwap() ? "Who's next?" : "What will " + b.shown.mon.name() + " do?");
        if (busy) {
            c.round(4, low, W - 4, H - 4, 2, Theme.section, 1);
            String dots = ".".repeat(1 + (int) (Util.getMillis() / 300 % 3));
            c.text(dots, Math.round(W / 2F - 3), low + 20, Theme.mut);
            return;
        }
        if (bag != null) {
            picker(c, W, H, b, wide ? 45 : 77);
            return;
        }
        float mid = W / 2F;
        for (int i = 0; i < 4; i++) {
            float x0 = i % 2 == 0 ? 4 : mid + 1, x1 = i % 2 == 0 ? mid - 1 : W - 4, y0 = low + (i / 2) * (tall + 1), y1 = y0 + tall;
            Move m = i < known.size() ? known.get(i) : null;
            if (m == null) {
                c.round(x0, y0, x1, y1, 2, Theme.section, 2);
                continue;
            }
            boolean can = b.canUse(m), hot = can && PhoneUI.hover(x0, y0, x1, y1);
            int col = m.type().color();
            c.round(x0, y0, x1, y1, 2, !can ? Theme.section : hot ? Theme.dark(col) : col, 2);
            c.exact(true);
            c.image(m.type().icon(), x0 + 2, y0 + 3, 10, 10, 3);
            c.exact(false);
            float times = b.wild.dex().takes(m.type());
            boolean hurts = m.power() > 0;
            c.text(PhoneUI.fit(c, m.name(), x1 - x0 - (hurts && !words ? 26 : 16)), x0 + 14, y0 + 4, can ? 0xFFFFFFFF : Theme.fnt);
            int ink = can ? Canvas.lerp(col, 0xFFFFFFFF, 0.78F) : Theme.fnt;
            if (hurts && words) {
                float ty = y0 + 13;
                for (String part : Dex.effect(times).split(" ")) {
                    c.text(PhoneUI.fit(c, part, x1 - x0 - 6), x0 + 4, ty, ink);
                    ty += 8;
                }
            } else if (hurts) arrows(c, x1 - 9, y0 + 5, times, ink);
            if (can) c.hit(x0, y0, x1, y1, p -> {
                PhoneUI.clickSound();
                b.use(m);
            });
            c.rightClick(x0, y0, x1, y1, () -> about = m);
        }
        String[] names = {"Catch", "Bag", "Party", "Flee"};
        String[] to = {"balls", "berries", "party", ""};
        float w = (W - 8 - 6) / 4F;
        for (int i = 0; i < 4; i++) {
            float x0 = 4 + i * (w + 2);
            String t = to[i];
            button(c, x0, H - 18, x0 + w, H - 4, names[i], i == 0 ? Theme.accent : Theme.card, () -> {
                if (t.isEmpty()) b.flee();
                else {
                    bag = t;
                    scroll = 0;
                }
            });
        }
    }

    private static void fighter(Canvas c, float x0, float y, float x1, Fighter f, boolean wild) {
        c.round(x0, y, x1, y + 30, 2, Theme.section, 1);
        c.image(Model.icon(f.mon), x0 + 4, y + 7, 16, 16, 3);
        String lv = "Lv " + f.mon.level;
        c.text(PhoneUI.fit(c, f.mon.name(), x1 - x0 - 32 - c.width(lv)), x0 + 24, y + 3, Theme.txt);
        c.text(lv, x1 - 4 - c.width(lv), y + 3, Theme.mut);
        types(c, f.dex(), x0 + 24, y + 12, 8);
        String right = !f.status.isEmpty() ? f.status : wild ? f.dex().rarity.label : Math.round(f.hp) + "/" + f.mon.maxHp();
        c.text(right, x1 - 4 - c.width(right), y + 13, !f.status.isEmpty() ? RED : Theme.mut);
        float h = f.hp / f.mon.maxHp();
        bar(c, x0 + 24, y + 23, x1 - x0 - 28, 3, h, hpColor(h));
    }

    private static final List<String> lines = new ArrayList<>();
    private static Battle linesOf;
    private static int linesFor, linesWide;

    /** Everything that's happened in this battle, newest at the bottom (scroll up for the start), and what's being asked. */
    private static void history(Canvas c, int W, float y0, float y1, Battle b, String ask) {
        if (linesOf != b || linesFor != b.log.size() || linesWide != W) {
            linesOf = b;
            linesFor = b.log.size();
            linesWide = W;
            back = 0;
            lines.clear();
            for (int i = 0; i < b.log.size(); i++) {
                String s = b.log.get(i);
                if (s.startsWith("#")) lines.add(s);
                else for (String l : PhoneUI.wrap(s, W - 22)) lines.add((i == b.log.size() - 1 ? "!" : " ") + l);
            }
        }
        float bottom = y1 - 3;
        if (!ask.isEmpty()) {
            List<String> q = PhoneUI.wrap(ask, W - 22);
            bottom -= q.size() * 10 + 3;
            for (int i = 0; i < q.size(); i++) c.text(q.get(i), 9, bottom + 5 + i * 10, Theme.txt);
            c.fill(8, bottom + 1, W - 8, bottom + 2, Theme.line, 2);
        }
        float room = bottom - y0 - 3;
        maxBack = Math.max(0, lines.size() * 10 - room);
        back = Math.min(back, maxBack);
        c.clip(y0 + 2, bottom);
        float y = bottom - lines.size() * 10 + Math.round(back);
        if (maxBack == 0) y = y0 + 4;   // from the top until it's full
        for (String l : lines) {
            String s = l.substring(1);
            if (l.charAt(0) == '#') {
                float w = c.width(s), x = Math.round((W - w) / 2);
                c.text(s, x, y, Theme.fnt);
                if (y >= y0 + 2 && y + 8 <= bottom) {
                    c.fill(9, y + 3, x - 4, y + 4, Theme.line, 2);
                    c.fill(x + w + 4, y + 3, W - 9, y + 4, Theme.line, 2);
                }
            } else c.text(s, 9, y, l.charAt(0) == '!' && ask.isEmpty() ? Theme.txt : Theme.mut);
            y += 10;
        }
        c.noClip();
    }

    /** How well a move works, where there's no room for words: one or two arrows up or down, or a dash. */
    private static void arrows(Canvas c, float x, float y, float times, int ink) {
        if (times == 1) {
            c.fill(x, y + 3, x + 5, y + 4, ink, 4);
            return;
        }
        int n = times > 3 || times < 0.4F ? 2 : 1;
        for (int k = 0; k < n; k++) for (int r = 0; r < 3; r++) {
            float at = y + (n == 1 ? 2 : 0) + k * 4 + (times > 1 ? r : 2 - r);
            c.fill(x + 2 - r, at, x + 3 + r, at + 1, ink, 4);
        }
    }

    /** Balls, berries or your party, over the lower part of the screen. */
    private static void picker(Canvas c, int W, int H, Battle b, float top) {
        boolean forced = b.mustSwap();
        c.round(4, top, W - 4, H - 4, 2, Theme.bg, 4);
        c.outline(4, top, W - 4, H - 4, Theme.line, 5);
        Canvas o = c.overlay(0.8F);
        o.text(PhoneUI.bold(forced ? "Who's next?" : bag.equals("balls") ? "Catch" : bag.equals("berries") ? "Bag" : "Party"), 9, top + 4, Theme.txt, 1);
        if (!forced) button(o, W - 40, top + 2, W - 7, top + 14, "Back", Theme.card, () -> bag = null);
        float t0 = top + 16, bottom = H - 6, y = t0 - Math.round(scroll);
        o.clip(t0, bottom);
        if (bag.equals("party")) {
            for (Mon m : Player.party()) {
                boolean can = m.hp > 0 && m != b.shown.mon, hot = can && over(t0, bottom, 5, y, W - 8, y + 22);
                if (hot) o.round(6, y, W - 9, y + 21, 2, Theme.hover, 1);
                o.image(Model.icon(m), 9, y + 3, 16, 16, 3);
                String lv = m.lv();
                o.text(PhoneUI.fit(o, m.name(), W - 46 - o.width(lv)), 29, y + 2, can ? Theme.txt : Theme.mut);
                o.text(lv, W - 12 - o.width(lv), y + 2, Theme.mut);
                float f = m.hp / (float) m.maxHp();
                if (m == b.shown.mon && m.hp > 0) o.text("Fighting", 29, y + 12, Theme.mut);
                else if (m.hp <= 0) o.text("Fainted", 29, y + 12, RED);
                else bar(o, 29, y + 14, W - 41, 3, f, hpColor(f));
                if (can) o.hit(5, y, W - 8, y + 22, p -> {
                    bag = null;
                    b.swap(m);
                });
                y += 22;
            }
        } else for (Items i : Items.values()) {
            boolean ball = bag.equals("balls");
            if (ball != i.ball > 0 || i.count() <= 0) continue;
            boolean can = i.count() > 0 && (ball || b.shown.mon.hp < b.shown.mon.maxHp()), hot = can && over(t0, bottom, 5, y, W - 8, y + 20);
            if (hot) o.round(6, y, W - 9, y + 20, 2, Theme.hover, 1);
            o.image(i.icon, 9, y + 2, 16, 16, 3);
            o.text(i.label, 29, y + 2, can ? Theme.txt : Theme.mut);
            String n = "x" + i.count();
            o.text(n, W - 12 - o.width(n), y + 2, Theme.mut);
            o.text(ball ? Math.round(b.chance(i)) + "% to catch" : i.about, 29, y + 11, Theme.mut);
            if (can) o.hit(5, y, W - 8, y + 20, p -> {
                bag = null;
                if (ball) b.throwBall(i);
                else b.feed(i);
            });
            y += 21;
        }
        if (y == t0 - Math.round(scroll)) o.text(bag.equals("balls") ? "No capsules left" : "No berries left", 9, y + 3, Theme.mut);
        o.noClip();
        maxScroll = Math.max(0, y + Math.round(scroll) - bottom);
        scroll = Math.min(scroll, maxScroll);
        o.flush();
    }
}
