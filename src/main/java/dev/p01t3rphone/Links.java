package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

/** Web links in chat messages: drawn underlined, and a tap opens them in the phone's Browser. */
final class Links {
    private static final Pattern URL = Pattern.compile("(?i)\\b(https?://|www\\.)[^\\s<>\"]+");

    private Links() {
    }

    /** Where the links are in {@code text}: {start, end} pairs. */
    static List<int[]> find(String text) {
        List<int[]> out = new ArrayList<>();
        if (text == null || text.indexOf('.') < 0) return out;
        Matcher m = URL.matcher(text);
        while (m.find()) {
            int end = m.end();
            while (end > m.start() && ".,!?;:)]}'".indexOf(text.charAt(end - 1)) >= 0) end--;   // "see x.com." stops before the dot
            if (end > m.start() + 4) out.add(new int[]{m.start(), end});
        }
        return out;
    }

    /** Where each wrapped line starts in the text (lines are pieces of it, in order). */
    static int[] starts(String text, List<String> lines) {
        int[] at = new int[lines.size()];
        int from = 0;
        for (int i = 0; i < lines.size(); i++) {
            int k = text.indexOf(lines.get(i), from);
            at[i] = k < 0 ? from : k;
            from = at[i] + lines.get(i).length();
        }
        return at;
    }

    /** One wrapped line, with the link parts in {@code link} and underlined. */
    static void line(Canvas c, String line, int start, List<int[]> links, float x, float y, int ink, int link) {
        int pos = 0;
        for (int[] r : links) {
            int a = Math.max(0, r[0] - start), b = Math.min(line.length(), r[1] - start);
            if (b <= a || a < pos) continue;
            if (a > pos) c.text(line.substring(pos, a), x + c.width(line.substring(0, pos)), y, ink);
            float lx = x + c.width(line.substring(0, a));
            String part = line.substring(a, b);
            c.text(part, lx, y, link);
            c.fill(lx, y + 8, lx + c.width(part), y + 9, link, 3);
            pos = b;
        }
        if (pos < line.length()) c.text(line.substring(pos), x + c.width(line.substring(0, pos)), y, ink);
    }

    /** The link at (px, py) inside a bubble whose text starts at (x, y), 9 pixels a line; or null. */
    static String at(String text, List<String> lines, List<int[]> links, float x, float y, float px, float py) {
        if (links.isEmpty()) return null;
        int l = (int) Math.floor((py - y) / 9);
        if (l < 0 || l >= lines.size()) return null;
        int start = starts(text, lines)[l];
        String line = lines.get(l);
        var font = Minecraft.getInstance().font;
        int ch = -1;
        for (int i = 0; i < line.length(); i++) {
            if (font.width(line.substring(0, i + 1)) > px - x) {
                ch = i;
                break;
            }
        }
        if (ch < 0) return null;
        int pos = start + ch;
        for (int[] r : links) {
            if (pos >= r[0] && pos < r[1]) {
                String u = text.substring(r[0], r[1]);
                return u.regionMatches(true, 0, "www.", 0, 4) ? "https://" + u : u;
            }
        }
        return null;
    }
}
