package dev.p01t3rearth;

import com.mojang.blaze3d.platform.InputConstants;
import dev.p01t3rearth.Dex.Move;
import dev.p01t3rearth.Dex.Type;
import dev.p01t3rphone.EarthApp;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BeaconScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * The PC: the other side of a beacon's menu, with your party, your boxes, and the moves each mob uses. A button in the
 * bottom left corner goes from one to the other (the beacon's own menu stays open underneath the whole time).
 */
public final class Pc extends Screen {
    private static final int BG = 0xF01B1B21, PANEL = 0xFF26262E, SLOT = 0xFF31313B, HOVER = 0xFF41414E, LINE = 0xFF4A4A58, TXT = 0xFFFFFFFF, MUT = 0xFFA6A6B4, FNT = 0xFF6E6E7C, ON = 0xFF4C8DFF, RED = 0xFFD63A3A, YELLOW = 0xFFE0A81C;
    private static boolean last;          // the PC was on show when you last used one
    private static boolean pending;       // a beacon was just opened, and the PC should be
    private static boolean switching;     // back to the beacon by the button
    private static int box;

    private final Screen beacon;
    private Mon picked;
    private int place = -1;               // which of its four moves is being changed
    private float scroll;
    private long releaseAt;
    private Mon held;
    private double pressX, pressY;
    private boolean dragging;
    private int mx, my;
    // where things are
    private int x0, y0, w, h, cell, boxX, boxY, side, sideW, listY, listH;

    private Pc(Screen beacon) {
        super(Component.literal("PC"));
        this.beacon = beacon;
    }

    static void register() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof BeaconScreen) || !ready()) return;
            Screens.getWidgets(screen).add(Button.builder(Component.literal("PC"), b -> open(mc, screen)).bounds(6, height - 26, 70, 20).build());
            if (last && !switching) pending = true;
            switching = false;
        });
    }

    private static boolean ready() {
        return Earth.on() && Save.get().started && Battle.now == null;
    }

    static void tick(Minecraft mc) {
        if (!pending) return;
        pending = false;
        if (mc.gui.screen() instanceof BeaconScreen b && ready()) open(mc, b);
    }

    private static void open(Minecraft mc, Screen beacon) {
        last = true;
        mc.gui.setScreen(new Pc(beacon));
    }

    private void back() {
        last = false;
        switching = true;
        minecraft.gui.setScreen(beacon);
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 430);
        h = Math.min(height - 38, 224);
        x0 = (width - w) / 2;
        y0 = Math.max(6, (height - 30 - h) / 2);
        cell = Math.max(14, Math.min((h - 30) / 6, (w / 2 - 26) / 7));
        boxX = x0 + 6 + cell + 8;
        boxY = y0 + 24;
        side = boxX + cell * 6 + 8;
        sideW = x0 + w - 6 - side;
        listY = y0 + 114;
        listH = y0 + h - 6 - listY;
        if (picked == null) picked = Player.party().stream().findFirst().orElse(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.player.closeContainer();   // the beacon's menu too
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (minecraft.options.keyInventory.matches(e)) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }

    // ------------------------------------------------------------------ drawing

    /** 26.3. */
    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float t) {
        paint(g);
    }

    /** 26.4 and later. */
    public void extractRenderState(GuiGraphicsExtractor g) {
        paint(g);
    }

    private boolean in(double x, double y, int ax, int ay, int bw, int bh) {
        return x >= ax && x < ax + bw && y >= ay && y < ay + bh;
    }

    private boolean over(int ax, int ay, int bw, int bh) {
        return in(mx, my, ax, ay, bw, bh);
    }

    private static void image(GuiGraphicsExtractor g, Identifier id, int x, int y, int size) {
        g.blit(id, x, y, x + size, y + size, 0, 1, 0, 1);
    }

    private void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.text(font, s, x, y, color, false);
    }

    private String fit(String s, int room) {
        return font.width(s) <= room ? s : font.plainSubstrByWidth(s, Math.max(0, room - font.width("..."))) + "...";
    }

    private void button(GuiGraphicsExtractor g, int x, int y, int bw, int bh, String s, int color) {
        g.fill(x, y, x + bw, y + bh, over(x, y, bw, bh) ? HOVER : color);
        g.outline(x, y, bw, bh, LINE);
        text(g, s, x + (bw - font.width(s)) / 2, y + (bh - 8) / 2, TXT);
    }

    private void paint(GuiGraphicsExtractor g) {
        mx = (int) minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
        my = (int) minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
        Save.Data d = Save.get();
        Player.tidy();
        box = Math.min(box, Player.boxes() - 1);
        if (picked != null && !d.mobs.contains(picked)) pick(null);
        g.fill(x0, y0, x0 + w, y0 + h, BG);
        g.outline(x0, y0, w, h, LINE);
        button(g, 6, height - 26, 70, 20, "Beacon", PANEL);
        List<Move> tip = new ArrayList<>();

        text(g, "Party", x0 + 6 + Math.max(0, (cell - font.width("Party")) / 2), y0 + 9, MUT);
        for (int i = 0; i < Player.PARTY; i++) slot(g, x0 + 6, boxY + i * cell, i < d.party.size() ? Player.mon(d.party.get(i)) : null, PANEL);
        List<Type> all = new ArrayList<>(Dex.TYPES.values());
        int tint = all.get(box % all.size()).color(), wall = mix(PANEL, tint, 0.3F), hole = mix(BG | 0xFF000000, tint, 0.16F);
        g.fill(boxX - 2, y0 + 5, boxX + cell * 6 + 2, boxY + cell * 5 + 2, wall);
        String name = fit(EarthApp.boxName(box), cell * 6 - 36);
        text(g, name, boxX + (cell * 6 - font.width(name)) / 2, y0 + 10, TXT);
        text(g, "<", boxX + 6, y0 + 10, over(boxX, y0 + 5, 16, 18) ? ON : TXT);
        text(g, ">", boxX + cell * 6 - 11, y0 + 10, over(boxX + cell * 6 - 16, y0 + 5, 16, 18) ? ON : TXT);
        Mon[] here = new Mon[Player.BOX];
        for (Mon m : d.mobs) if (m.box == box && m.slot >= 0 && m.slot < here.length) here[m.slot] = m;
        for (int i = 0; i < here.length; i++) slot(g, boxX + i % 6 * cell, boxY + i / 6 * cell, here[i], hole);
        String hint = fit("Drag to move", cell * 6);
        if (boxY + cell * 5 + 14 < y0 + h) text(g, hint, boxX + (cell * 6 - font.width(hint)) / 2, boxY + cell * 5 + 7, FNT);

        if (picked == null) text(g, fit("Pick a mob", sideW), side, y0 + 10, FNT);
        else mob(g, picked, tip);

        if (held != null && dragging) {
            g.nextStratum();
            image(g, Model.icon(held), mx - cell / 2, my - cell / 2, cell);
        } else if (!tip.isEmpty()) {
            Move v = tip.get(0);
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(v.name()).withColor(v.type().color() & 0xFFFFFF));
            lines.add(Component.literal(v.type().name() + (v.power() > 0 ? ", power " + v.power() : ", status") + ", accuracy " + v.accuracy() + "%").withColor(0xA6A6B4));
            if (v.fx().length > 0) lines.add(Component.literal(v.effect()));
            g.setComponentTooltipForNextFrame(font, lines, mx, my);
        }
    }

    private void slot(GuiGraphicsExtractor g, int x, int y, Mon m, int color) {
        boolean hot = over(x, y, cell, cell);
        g.fill(x + 1, y + 1, x + cell - 1, y + cell - 1, hot && (m != null || dragging) ? HOVER : color);
        if (m == null) return;
        if (m == picked) g.outline(x + 1, y + 1, cell - 2, cell - 2, ON);
        if (!(dragging && held == m)) image(g, Model.icon(m), x + 3, y + 3, cell - 6);
    }

    private void mob(GuiGraphicsExtractor g, Mon m, List<Move> tip) {
        int y = y0 + 6;
        image(g, Model.icon(m), side, y, 26);
        boolean can = canRelease(m), sure = Util.getMillis() - releaseAt < 3000;
        String r = sure ? "Sure?" : "Release";
        int rw = font.width("Release") + 8;
        if (can) button(g, side + sideW - rw, y, rw, 14, r, sure ? RED : PANEL);
        text(g, fit(m.name(), sideW - 34 - rw), side + 31, y + 2, TXT);
        int x = side + 31;
        text(g, m.lv(), x, y + 14, MUT);
        x += font.width(m.lv()) + 5;
        for (Type t : m.dex().types()) {
            image(g, t.icon(), x, y + 13, 10);
            x += 12;
        }
        String mark = Player.trading(m) ? "In a trade" : (m.shiny ? "Shiny " : "") + (m.modified ? "Modified" : m.local ? "Local" : "");
        text(g, fit(mark, side + sideW - x), x + 2, y + 14, YELLOW);
        if (m.egg()) {
            text(g, fit("Hatch it on the phone: " + Player.essence(m.dex()) + "/" + Player.evolveCost(m) + " Essence", sideW), side, y + 31, MUT);
            return;
        }
        text(g, fit("HP " + m.maxHp() + "  Atk " + m.stat(1) + "  Def " + m.stat(2) + "  Spd " + m.stat(3), sideW), side, y + 31, MUT);
        List<Move> now = m.moves();
        y = y0 + 50;
        for (int i = 0; i < Mon.MOVES; i++) {
            int bw = (sideW - 3) / 2, bx = side + i % 2 * (bw + 3), by = y + i / 2 * 23;
            Move v = i < now.size() ? now.get(i) : null;
            boolean hot = over(bx, by, bw, 20);
            g.fill(bx, by, bx + bw, by + 20, v == null ? hot ? HOVER : PANEL : hot ? mix(v.type().color(), 0xFF000000, 0.2F) : v.type().color());
            if (place == i) {
                g.outline(bx, by, bw, 20, TXT);
                g.outline(bx - 1, by - 1, bw + 2, 22, TXT);
            }
            if (v == null) text(g, "Empty", bx + 6, by + 6, FNT);
            else {
                image(g, v.type().icon(), bx + 4, by + 5, 10);
                text(g, fit(v.name(), bw - 20), bx + 17, by + 6, TXT);
                if (hot) tip.add(v);
            }
        }
        List<Move> known = m.known();
        String say = place < 0 ? "Pick a move to change" : place < now.size() ? "Now pick its replacement" : "Pick a move to add";
        text(g, fit(say, sideW - (place >= 0 && place < now.size() ? 46 : 0)), side, listY - 14, MUT);
        if (place >= 0 && place < now.size()) button(g, side + sideW - 44, listY - 17, 44, 13, "Remove", PANEL);
        g.fill(side, listY, side + sideW, listY + listH, PANEL);
        g.enableScissor(side, listY, side + sideW, listY + listH);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, known.size() * 14 - listH)));
        for (int i = 0; i < known.size(); i++) {
            Move v = known.get(i);
            int ry = listY + i * 14 - Math.round(scroll);
            if (ry + 14 < listY || ry > listY + listH) continue;
            boolean used = now.contains(v), hot = over(side, ry, sideW, 14) && over(side, listY, sideW, listH);
            if (hot) {
                g.fill(side, ry, side + sideW, ry + 14, HOVER);
                tip.add(v);
            }
            image(g, v.type().icon(), side + 4, ry + 2, 10);
            String p = v.power() > 0 ? v.power() + "" : "Status";
            text(g, fit(v.name(), sideW - 30 - font.width(p)), side + 18, ry + 3, used ? FNT : TXT);
            text(g, p, side + sideW - 6 - font.width(p), ry + 3, used ? FNT : MUT);
        }
        g.disableScissor();
        int most = known.size() * 14 - listH;
        if (most > 0) {
            int bar = Math.max(8, listH * listH / (known.size() * 14)), at = Math.round((listH - bar) * scroll / most);
            g.fill(side + sideW - 2, listY + at, side + sideW, listY + at + bar, LINE);
        }
    }

    private static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int s = 16; s >= 0; s -= 8) out = out << 8 | Math.round((a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * t);
        return out;
    }

    private static boolean canRelease(Mon m) {
        Save.Data d = Save.get();
        return d.mobs.size() > 1 && !Player.trading(m) && !(d.party.size() <= 1 && d.party.contains(m.id));
    }

    // ------------------------------------------------------------------ the mouse

    private void pick(Mon m) {
        picked = m;
        place = -1;
        scroll = 0;
        releaseAt = 0;
    }

    private void flip(int by) {
        box = Math.floorMod(box + by, Player.boxes());
        click();
    }

    private void click() {
        EarthApp.click();
    }

    /** Which place is there: 0 to 5 in the party, 100 and up in the box, or -1. */
    private int at(double x, double y) {
        if (in(x, y, x0 + 6, boxY, cell, cell * Player.PARTY)) return (int) (y - boxY) / cell;
        if (in(x, y, boxX, boxY, cell * 6, cell * 5)) return 100 + (int) (y - boxY) / cell * 6 + (int) (x - boxX) / cell;
        return -1;
    }

    private Mon on(int at) {
        List<Integer> party = Save.get().party;
        return at < 0 ? null : at >= 100 ? Player.at(box, at - 100) : at < party.size() ? Player.mon(party.get(at)) : null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
        double x = e.x(), y = e.y();
        boolean right = e.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        if (!right && e.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(e, twice);
        if (in(x, y, 6, height - 26, 70, 20)) {
            click();
            back();
            return true;
        }
        if (in(x, y, boxX, y0 + 5, 16, 18)) flip(-1);
        else if (in(x, y, boxX + cell * 6 - 16, y0 + 5, 16, 18)) flip(1);
        Mon m = on(at(x, y));
        if (m != null) {
            held = m;
            pressX = x;
            pressY = y;
            dragging = false;
            return true;
        }
        if (picked == null) return true;
        List<Move> now = picked.moves();
        int rw = font.width("Release") + 8;
        if (canRelease(picked) && in(x, y, side + sideW - rw, y0 + 6, rw, 14)) {
            click();
            if (Util.getMillis() - releaseAt < 3000) {
                String name = picked.name();
                if (Player.release(picked)) Earth.tell(name + " was released");
                pick(null);
            } else releaseAt = Util.getMillis();
            return true;
        }
        if (picked.egg()) return true;
        for (int i = 0; i < Mon.MOVES; i++) {
            int bw = (sideW - 3) / 2, bx = side + i % 2 * (bw + 3), by = y0 + 50 + i / 2 * 23;
            if (!in(x, y, bx, by, bw, 20)) continue;
            click();
            int to = Math.min(i, now.size());   // an empty place: the first one
            if (right) {   // right click: takes it out
                if (i < now.size()) picked.drop(i);
                place = -1;
            } else if (place >= 0 && place < now.size() && i < now.size() && place != i) {   // one, then another: they change places
                picked.use(now.get(place), i);
                place = -1;
            } else place = place == to ? -1 : to;
            return true;
        }
        if (place >= 0 && place < now.size() && in(x, y, side + sideW - 44, listY - 17, 44, 13)) {
            click();
            picked.drop(place);
            place = -1;
            return true;
        }
        if (in(x, y, side, listY, sideW, listH)) {
            int i = (int) Math.floor((y - listY + Math.round(scroll)) / 14);
            List<Move> known = picked.known();
            if (i < 0 || i >= known.size()) return true;
            Move v = known.get(i);
            if (place < 0 && now.size() >= Mon.MOVES || place < 0 && now.contains(v)) return true;   // full: pick which one goes first
            click();
            picked.use(v, place < 0 ? now.size() : place);
            place = -1;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (held != null && Math.hypot(e.x() - pressX, e.y() - pressY) > 4) dragging = true;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        Mon m = held;
        held = null;
        if (m == null) return super.mouseReleased(e);
        boolean moved = dragging;
        dragging = false;
        if (!moved) {
            click();
            pick(m);
            return true;
        }
        int to = at(e.x(), e.y());
        if (to < 0) return true;
        if (to >= 100 ? Player.move(m, box, to - 100) : Player.move(m, -1, to)) click();
        else Earth.tell(Player.stuck(m));
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        if (x < side) flip(sy > 0 ? -1 : 1);
        else scroll -= (float) sy * 14;
        return true;
    }
}
