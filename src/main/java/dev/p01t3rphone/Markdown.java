package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

/**
 * Notes, formatted as Markdown while you're reading (typing shows the plain text): # headings, **bold**,
 * *italic*, ~~strikethrough~~, `code`, [links](https://...), - bullets, 1. numbers, > quotes, --- lines, ``` code
 * blocks, and checklists ("[ ] " or "- [ ] "), which can be ticked right there.
 */
final class Markdown {
    private static final int LH = 10;

    /** What a tap on the formatted note does. */
    interface Actions {
        void toggle(int charAt);       // the checklist box whose "[" is at this index in the text

        void link(String url);

        void edit(int lineEnd);        // start typing, at the end of this source line
    }

    private record Word(Component text, float w, String url, boolean space) {
    }

    private Markdown() {
    }

    /** Draws {@code text} from (x0, y0) in {@code width}, scrolled up by {@code scroll}. Returns the whole height. */
    static float draw(Canvas c, String text, float x0, float y0, int width, float top, float bottom, float scroll, Actions act) {
        String[] lines = text.split("\n", -1);
        // tapping a line (anywhere that isn't a box or a link, which sit on top of this): type there
        List<float[]> rows = new ArrayList<>();   // {top, bottom, line end}
        int length = text.length();
        c.tap(0, top, PhoneUI.W, bottom, p -> {
            for (float[] r : rows) if (p[1] >= r[0] && p[1] < r[1]) {
                act.edit((int) r[2]);
                return;
            }
            act.edit(length);
        });
        float y = y0 - scroll;
        int at = 0;
        boolean code = false;
        int number = 0;
        for (String raw : lines) {
            int start = at, end = at + raw.length();
            at = end + 1;
            String line = raw.replace("\t", "    ");
            String t = line.strip();
            if (t.startsWith("```")) {   // code block fences: no line of their own
                code = !code;
                continue;
            }
            float rowTop = y;
            if (code) {
                c.fill(x0 - 2, y - 1, x0 + width + 2, y + LH - 1, Theme.card, 1);
                c.text(PhoneUI.fit(c, line, width), x0, y, Theme.mut);
                y += LH;
            } else if (t.isEmpty()) {
                y += LH / 2F;
                number = 0;
            } else if (t.matches("^(-{3,}|\\*{3,}|_{3,})$")) {   // a line across
                c.fill(x0, y + 3, x0 + width, y + 4, Theme.line, 2);
                y += 7;
            } else if (t.matches("^#{1,6} .*")) {
                int level = t.indexOf(' ');
                String h = t.substring(level + 1);
                if (level == 1 && y > y0 - scroll) y += 3;   // a little room above a big heading
                Style st = Style.EMPTY.withBold(true).withColor(TextColor.fromRgb((level >= 3 ? Theme.mut : Theme.txt) & 0xFFFFFF));
                y = paragraph(c, h, st, x0, y, width, top, bottom, act);
                if (level == 1) {
                    c.fill(x0, y, x0 + width, y + 1, Theme.line, 2);
                    y += 3;
                }
            } else if (t.startsWith("> ") || t.equals(">")) {
                float qy = y;
                y = paragraph(c, t.length() > 2 ? t.substring(2) : "", Style.EMPTY.withItalic(true).withColor(TextColor.fromRgb(Theme.mut & 0xFFFFFF)), x0 + 6, y, width - 6, top, bottom, act);
                c.fill(x0, qy - 1, x0 + 2, y - 1, Theme.accent, 2);
            } else {
                int indent = 0;
                while (indent < line.length() && line.charAt(indent) == ' ') indent++;
                float ix = x0 + Math.min(4, indent / 2) * 8;
                String body = line.substring(indent);
                // checklists: "[ ] x" (the phone's own) or "- [ ] x"
                int box = -1;
                if (body.matches("^\\[[ xX]\\] .*")) box = start + indent;
                else if (body.matches("^[-*+] \\[[ xX]\\] .*")) box = start + indent + 2;
                if (box >= 0) {
                    boolean ticked = text.charAt(box + 1) != ' ';
                    float by = y - 1;
                    if (ticked) c.tinted(Tex.NOTE_BOX_FULL, ix, by, 8, 8, Theme.accent, 3);
                    else c.tinted(Tex.NOTE_BOX_EMPTY, ix, by, 8, 8, Theme.fnt, 3);
                    int boxAt = box;
                    if (y + LH > top && y < bottom) c.hit(ix - 3, y - 2, ix + 11, y + LH, p -> act.toggle(boxAt));
                    String rest = text.substring(box + 4, end);
                    Style st = ticked ? Style.EMPTY.withStrikethrough(true).withColor(TextColor.fromRgb(Theme.fnt & 0xFFFFFF)) : Style.EMPTY;
                    y = paragraph(c, rest, st, ix + 12, y, (int) (x0 + width - ix - 12), top, bottom, act);
                } else if (body.matches("^[-*+] .*")) {   // bullet
                    c.text("\u2022", ix + 1, y, Theme.mut);
                    y = paragraph(c, body.substring(2), Style.EMPTY, ix + 9, y, (int) (x0 + width - ix - 9), top, bottom, act);
                } else if (body.matches("^\\d{1,3}[.)] .*")) {   // numbered
                    String n = body.substring(0, body.indexOf(' '));
                    c.text(n, ix, y, Theme.mut);
                    float nx = ix + Math.max(10, c.width(n) + 3);
                    y = paragraph(c, body.substring(n.length() + 1), Style.EMPTY, nx, y, (int) (x0 + width - nx), top, bottom, act);
                } else {
                    y = paragraph(c, body, Style.EMPTY, ix, y, (int) (x0 + width - ix), top, bottom, act);
                }
            }
            rows.add(new float[]{rowTop - 1, y, end});
        }
        return y - (y0 - scroll);
    }

    /** Inline-formatted text, word-wrapped. Returns the y under it. */
    private static float paragraph(Canvas c, String s, Style base, float x0, float y, int width, float top, float bottom, Actions act) {
        List<Word> words = new ArrayList<>();
        inline(s, base, null, words);
        var font = Minecraft.getInstance().font;
        float x = x0;
        for (Word w : words) {
            if (w.space && x == x0) continue;   // no spaces at the start of a row
            if (!w.space && x > x0 && x + w.w > x0 + width) {   // next row
                x = x0;
                y += LH;
            }
            Component piece = w.text;
            float pw = w.w;
            if (!w.space && pw > width) {   // longer than a whole row (a long link): cut to fit
                String str = piece.getString();
                Style st = piece.getStyle();
                int k = str.length();
                while (k > 1 && font.width(Component.literal(str.substring(0, k) + "..").withStyle(st)) > width - (x - x0)) k--;
                piece = Component.literal(str.substring(0, k) + "..").withStyle(st);
                pw = font.width(piece);
            }
            if (y + LH > top && y < bottom) {
                c.text(piece.getVisualOrderText(), x, y, Theme.txt, 1);
                if (w.url != null) {
                    String url = w.url;
                    float wx = x;
                    c.hit(wx, y - 1, wx + pw, y + LH - 1, p -> act.link(url));
                }
            }
            x += pw;
        }
        return y + LH;
    }

    /** Splits one line's inline formatting into styled words (and the spaces between them). */
    private static void inline(String s, Style st, String url, List<Word> out) {
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {   // \* is a plain *
                plain.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            int close;
            if (ch == '`' && (close = s.indexOf('`', i + 1)) > i) {
                flush(plain, st, url, out);
                words(s.substring(i + 1, close), st.withColor(TextColor.fromRgb(0xD9A35B)), url, out);
                i = close + 1;
                continue;
            }
            if ((s.startsWith("**", i) || s.startsWith("__", i)) && (close = s.indexOf(s.substring(i, i + 2), i + 2)) > i + 2) {
                flush(plain, st, url, out);
                inline(s.substring(i + 2, close), st.withBold(true), url, out);
                i = close + 2;
                continue;
            }
            if (s.startsWith("~~", i) && (close = s.indexOf("~~", i + 2)) > i + 2) {
                flush(plain, st, url, out);
                inline(s.substring(i + 2, close), st.withStrikethrough(true), url, out);
                i = close + 2;
                continue;
            }
            if ((ch == '*' || ch == '_') && i + 1 < s.length() && s.charAt(i + 1) != ' '
                    && (ch == '*' || i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1)))   // snake_case isn't italic
                    && (close = s.indexOf(ch, i + 1)) > i + 1 && s.charAt(close - 1) != ' ') {
                flush(plain, st, url, out);
                inline(s.substring(i + 1, close), st.withItalic(true), url, out);
                i = close + 1;
                continue;
            }
            if (ch == '[' && (close = s.indexOf("](", i)) > i) {
                int end = s.indexOf(')', close + 2);
                if (end > close + 2) {
                    flush(plain, st, url, out);
                    String target = s.substring(close + 2, end).strip();
                    inline(s.substring(i + 1, close), st.withUnderlined(true).withColor(TextColor.fromRgb(Theme.accent & 0xFFFFFF)), target, out);
                    i = end + 1;
                    continue;
                }
            }
            plain.append(ch);
            i++;
        }
        flush(plain, st, url, out);
    }

    private static void flush(StringBuilder plain, Style st, String url, List<Word> out) {
        if (plain.length() == 0) return;
        String s = plain.toString();
        plain.setLength(0);
        // bare web links in the text work too
        List<int[]> links = url == null ? Links.find(s) : List.of();
        int pos = 0;
        for (int[] r : links) {
            if (r[0] > pos) words(s.substring(pos, r[0]), st, null, out);
            String u = s.substring(r[0], r[1]);
            words(u, st.withUnderlined(true).withColor(TextColor.fromRgb(Theme.accent & 0xFFFFFF)), u.regionMatches(true, 0, "www.", 0, 4) ? "https://" + u : u, out);
            pos = r[1];
        }
        if (pos < s.length()) words(s.substring(pos), st, url, out);
    }

    private static void words(String s, Style st, String url, List<Word> out) {
        var font = Minecraft.getInstance().font;
        int i = 0;
        while (i < s.length()) {
            int j = i;
            boolean space = s.charAt(i) == ' ';
            while (j < s.length() && (s.charAt(j) == ' ') == space) j++;
            MutableComponent part = Component.literal(s.substring(i, j)).withStyle(st);
            out.add(new Word(part, font.width(part), space ? null : url, space));
            i = j;
        }
    }

    /** A Markdown file made into a note: its "- [ ]" checklists become the phone's own ("[ ] "). */
    static String fromFile(String s) {
        s = s.replace("\r\n", "\n").replace('\r', '\n');
        if (s.startsWith("\uFEFF")) s = s.substring(1);
        return s.replaceAll("(?m)^\\s*[-*+] \\[([ xX])\\] ", "[$1] ");
    }
}
