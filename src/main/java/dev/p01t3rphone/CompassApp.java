package dev.p01t3rphone;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/** Compass: a dial that turns as you do, your heading, where you are, and the same spot in the Nether / Overworld. */
final class CompassApp {
    private static float shown = Float.NaN;   // the dial's angle, easing after you

    private CompassApp() {
    }

    static void reset() {
        shown = Float.NaN;
    }

    private static String dir(float deg) {
        String[] n = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return n[Math.floorMod(Math.round(deg / 45F), 8)];
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        Minecraft mc = Minecraft.getInstance();
        c.fill(0, 0, W, H, 0xFF0C0C0E, 0);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        c.text(PhoneUI.bold("Compass"), 6, 17, 0xFFFFFFFF, 1);
        if (mc.player == null) return;
        // heading: 0 is north, 90 east (Minecraft's yaw is 0 south, 90 west)
        float heading = (float) Math.floorMod((int) Math.round((mc.player.getYRot() + 180) * 10), 3600) / 10F;
        if (Float.isNaN(shown)) shown = heading;
        float d = ((heading - shown) % 360 + 540) % 360 - 180;
        shown = (shown + d * 0.35F + 360) % 360;

        boolean wide = W > H;
        float cx = wide ? Math.round(H * 0.42F) + 6 : W / 2F;
        float r = wide ? Math.min(H - 40, W / 2F) / 2F - 2 : Math.min(W - 12, H - 110) / 2F;
        float cy = wide ? Math.round(31 + (H - 31) / 2F) : Math.round(36 + r + 4);
        r = Math.round(r);
        int ink = 0xFFFFFFFF, faint = 0xFF55555C;
        // the dial: ticks every 5 degrees, longer every 30, letters at N E S W; it turns so where you face is at the top
        for (int a = 0; a < 360; a += 5) {
            double ang = Math.toRadians(a - shown);
            float sin = (float) Math.sin(ang), cos = (float) -Math.cos(ang);
            int len = a % 30 == 0 ? 4 : 2;
            for (int k = 0; k < len; k++) {
                float x = Math.round(cx + sin * (r - k)), y = Math.round(cy + cos * (r - k));
                c.fill(x, y, x + 1, y + 1, a % 90 == 0 ? ink : a % 30 == 0 ? 0xFFB4B4BA : faint, 2);
            }
        }
        String[] letters = {"N", "E", "S", "W"};
        for (int i = 0; i < 4; i++) {
            double ang = Math.toRadians(i * 90 - shown);
            float x = (float) (cx + Math.sin(ang) * (r - 11)), y = (float) (cy - Math.cos(ang) * (r - 11));
            String l = letters[i];
            c.text(PhoneUI.bold(l), Math.round(x - c.width(l) / 2F), Math.round(y - 4), i == 0 ? 0xFFE0333F : ink, 1);
        }
        // the marker at the top (where you're facing) and a cross in the middle
        c.fill(cx - 0.5F, cy - r - 5, cx + 0.5F, cy - r + 3, 0xFFE0333F, 3);
        c.fill(cx - 4, cy - 0.5F, cx + 4, cy + 0.5F, faint, 2);
        c.fill(cx - 0.5F, cy - 4, cx + 0.5F, cy + 4, faint, 2);

        // the numbers
        float tx = wide ? cx + r + 12 : 6, ty = wide ? 40 : cy + r + 9, tw = wide ? W - tx - 6 : W - 12;
        String head = Math.round(heading) % 360 + "° " + dir(heading);
        float k = 2;
        c.text(Component.literal(head).getVisualOrderText(), Math.round(wide ? tx : (W - c.width(head) * k) / 2F), ty, ink, k);
        ty += 22;
        int x = mc.player.getBlockX(), y = mc.player.getBlockY(), z = mc.player.getBlockZ();
        line(c, "XYZ", x + " " + y + " " + z, tx, ty, tw);
        ty += 11;
        boolean nether = mc.level != null && mc.level.dimension() == Level.NETHER;
        boolean end = mc.level != null && mc.level.dimension() == Level.END;
        if (!end) {
            String other = nether ? (x * 8) + " " + (z * 8) : Math.floorDiv(x, 8) + " " + Math.floorDiv(z, 8);
            String label = nether ? "Overworld" : "XZ (In Nether)";
            if (c.width(label) + c.width(other) + 6 <= tw) line(c, label, other, tx, ty, tw);
            else {   // too long for one line: the label, then the numbers under it
                c.text(PhoneUI.fit(c, label.strip(), tw), tx, ty, 0xFF8E8E96);
                ty += 9;
                line(c, "", other, tx, ty, tw);
            }
            ty += 11;
        }
        String facing = switch (dir(heading)) {
            case "N" -> "-Z";
            case "S" -> "+Z";
            case "E" -> "+X";
            case "W" -> "-X";
            case "NE" -> "+X -Z";
            case "NW" -> "-X -Z";
            case "SE" -> "+X +Z";
            default -> "-X +Z";
        };
        line(c, "Facing", facing, tx, ty, tw);
    }

    private static void line(Canvas c, String label, String value, float x, float y, float w) {
        c.text(label, x, y, 0xFF8E8E96);
        String v = PhoneUI.fit(c, value, w - c.width(label) - 6);
        c.text(v, x + w - c.width(v), y, 0xFFFFFFFF);
    }
}
