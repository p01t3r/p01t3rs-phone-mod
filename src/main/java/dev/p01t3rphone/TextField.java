package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.util.StringUtil;
import net.minecraft.util.Util;

/**
 * Editable text on the phone: one line (chat box) or many (notes). Cursor, selection (Ctrl+A, Shift+arrows),
 * copy/cut/paste and word jumps, drawn onto a {@link Canvas}.
 */
final class TextField {
    final StringBuilder text = new StringBuilder();
    final boolean multiline;
    final int maxLength;
    int cursor, anchor = -1;
    private int scrollChars;     // single line: first visible character
    float scrollY;               // multi line: pixels scrolled
    private int lastCursor = -1, lastLength = -1;
    float maxScrollY;
    Runnable onEnter;            // single line: Enter
    boolean checklists;          // multi line: lines starting "[ ] " / "[x] " are drawn as checkboxes
    static final String BOX = "[ ] ", TICKED = "[x] ";

    TextField(boolean multiline, int maxLength) {
        this.multiline = multiline;
        this.maxLength = maxLength;
    }

    String get() {
        return text.toString();
    }

    void set(String s) {
        text.setLength(0);
        if (s != null) text.append(s);
        cursor = text.length();
        anchor = -1;
        scrollChars = 0;
    }

    // ------------------------------------------------------------------ selection

    boolean hasSelection() {
        return anchor >= 0 && anchor != cursor && anchor <= text.length();
    }

    int selMin() {
        return Math.min(anchor, cursor);
    }

    int selMax() {
        return Math.max(anchor, cursor);
    }

    private void deleteSelection() {
        if (!hasSelection()) {
            anchor = -1;
            return;
        }
        int a = selMin(), b = selMax();
        text.delete(a, b);
        cursor = a;
        anchor = -1;
    }

    private void moveTo(int pos, boolean select) {
        if (select) {
            if (anchor < 0) anchor = cursor;
        } else {
            anchor = -1;
        }
        cursor = Math.max(0, Math.min(pos, text.length()));
    }

    private boolean isSpace(char ch) {
        return ch == ' ' || ch == '\n';
    }

    private int wordStart(int from) {
        int i = from;
        while (i > 0 && isSpace(text.charAt(i - 1))) i--;
        while (i > 0 && !isSpace(text.charAt(i - 1))) i--;
        return i;
    }

    private int wordEnd(int from) {
        int i = from;
        while (i < text.length() && isSpace(text.charAt(i))) i++;
        while (i < text.length() && !isSpace(text.charAt(i))) i++;
        return i;
    }

    private int lineStart(int from) {
        int i = from;
        while (i > 0 && text.charAt(i - 1) != '\n') i--;
        return i;
    }

    private int lineEnd(int from) {
        int i = from;
        while (i < text.length() && text.charAt(i) != '\n') i++;
        return i;
    }

    // ------------------------------------------------------------------ input

    void key(KeyEvent e) {
        int k = e.key();
        boolean shift = e.hasShiftDown(), ctrl = e.hasControlDown();
        var kb = Minecraft.getInstance().keyboardHandler;
        if (k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) {
            if (multiline && !ctrl && checklists && !hasSelection() && marker(lineStart(cursor)) > 0) {
                int ls = lineStart(cursor);
                if (lineEnd(cursor) == ls + 4 && cursor == ls + 4) {   // Enter on an empty item: the list ends
                    text.delete(ls, ls + 4);
                    cursor = ls;
                } else insert("\n" + BOX);   // the next item
            } else if (multiline && !ctrl) insert("\n");
            else if (onEnter != null) onEnter.run();
        } else if (e.isSelectAll()) {
            anchor = 0;
            cursor = text.length();
        } else if (k == InputConstants.KEY_BACKSPACE) {
            if (hasSelection()) deleteSelection();
            else if (!ctrl && cursor >= 4 && marker(lineStart(cursor)) > 0 && cursor == lineStart(cursor) + 4) {   // the box goes, not just its space
                text.delete(cursor - 4, cursor);
                cursor -= 4;
            }
            else if (cursor > 0) {
                int from = ctrl ? wordStart(cursor) : text.offsetByCodePoints(cursor, -1);
                text.delete(from, cursor);
                cursor = from;
            }
        } else if (k == InputConstants.KEY_DELETE) {
            if (hasSelection()) deleteSelection();
            else if (cursor < text.length()) text.delete(cursor, text.offsetByCodePoints(cursor, 1));
        } else if (k == InputConstants.KEY_LEFT) {
            if (hasSelection() && !shift) moveTo(selMin(), false);
            else if (cursor > 0) moveTo(ctrl ? wordStart(cursor) : text.offsetByCodePoints(cursor, -1), shift);
        } else if (k == InputConstants.KEY_RIGHT) {
            if (hasSelection() && !shift) moveTo(selMax(), false);
            else if (cursor < text.length()) moveTo(ctrl ? wordEnd(cursor) : text.offsetByCodePoints(cursor, 1), shift);
        } else if (k == InputConstants.KEY_UP && multiline) {
            int ls = lineStart(cursor), col = cursor - ls;
            if (ls > 0) {
                int prev = lineStart(ls - 1);
                moveTo(Math.min(prev + col, ls - 1), shift);
            } else moveTo(0, shift);
        } else if (k == InputConstants.KEY_DOWN && multiline) {
            int ls = lineStart(cursor), col = cursor - ls, le = lineEnd(cursor);
            if (le < text.length()) moveTo(Math.min(le + 1 + col, lineEnd(le + 1)), shift);
            else moveTo(text.length(), shift);
        } else if (k == InputConstants.KEY_HOME) {
            moveTo(multiline && !ctrl ? lineStart(cursor) : 0, shift);
        } else if (k == InputConstants.KEY_END) {
            moveTo(multiline && !ctrl ? lineEnd(cursor) : text.length(), shift);
        } else if (e.isPaste()) {
            insert(kb.getClipboard());
        } else if (e.isCopy()) {
            if (hasSelection()) kb.setClipboard(text.substring(selMin(), selMax()));
        } else if (e.isCut()) {
            if (hasSelection()) {
                kb.setClipboard(text.substring(selMin(), selMax()));
                deleteSelection();
            }
        }
    }

    void typed(int codepoint) {
        if (StringUtil.isAllowedChatCharacter(codepoint)) insert(Character.toString(codepoint));
    }

    void insert(String s) {
        if (s == null || s.isEmpty()) return;
        deleteSelection();
        StringBuilder clean = new StringBuilder();
        s.codePoints().forEach(cp -> {
            if (cp == '\n' && multiline) clean.append('\n');
            else if (cp == '\n' || cp == '\r' || cp == '\t') clean.append(' ');
            else if (StringUtil.isAllowedChatCharacter(cp)) clean.appendCodePoint(cp);
        });
        int room = maxLength - text.length();
        if (room <= 0 || clean.length() == 0) return;
        String add = clean.length() > room ? clean.substring(0, room) : clean.toString();
        if (!add.isEmpty() && Character.isHighSurrogate(add.charAt(add.length() - 1))) add = add.substring(0, add.length() - 1);
        cursor = Math.max(0, Math.min(cursor, text.length()));
        text.insert(cursor, add);
        cursor += add.length();
    }

    // ------------------------------------------------------------------ single line

    /** One line of text from x0 to x0 + width at y, with cursor and selection when focused. */
    void drawLine(Canvas c, float x0, float y, int width, boolean focused, String hint, int color, int hintColor, int selColor) {
        if (text.length() == 0 && !focused) {
            c.text(PhoneUI.fit(c, hint, width), x0, y, hintColor);
            return;
        }
        cursor = Math.max(0, Math.min(cursor, text.length()));
        scrollChars = Math.max(0, Math.min(scrollChars, cursor));
        while (scrollChars < cursor && c.width(text.substring(scrollChars, cursor)) > width) scrollChars++;
        if (scrollChars > 0 && scrollChars < text.length() && Character.isLowSurrogate(text.charAt(scrollChars))) scrollChars++;
        String shown = text.substring(scrollChars);
        int end = shown.length();
        while (end > 0 && c.width(shown.substring(0, end)) > width) end--;
        c.text(shown.substring(0, end), x0, y, color);
        if (focused && hasSelection()) {
            int from = Math.max(selMin(), scrollChars), to = Math.min(selMax(), scrollChars + end);
            if (to > from) {
                c.fill(x0 + c.width(text.substring(scrollChars, from)), y - 1, x0 + c.width(text.substring(scrollChars, to)), y + 9, selColor, 11);
            }
        }
        if (focused && !hasSelection() && blink()) c.text("|", x0 + c.width(text.substring(scrollChars, cursor)), y, color);   // the font's own pipe
    }

    /** Cursor position for a click {@code px} pixels from the start of a single line. */
    void clickLine(float px) {
        var font = Minecraft.getInstance().font;
        int i = Math.max(0, Math.min(scrollChars, text.length()));
        float acc = 0;
        while (i < text.length()) {
            int next = text.offsetByCodePoints(i, 1);
            float cw = font.width(text.substring(i, next));
            if (acc + cw / 2 > px) break;
            acc += cw;
            i = next;
        }
        cursor = i;
        anchor = -1;
    }

    // ------------------------------------------------------------------ multi line

    private record Line(int start, int end) {
    }

    /** Wrapped lines, as character ranges into the text. */
    private List<Line> layout(Canvas c, int width) {
        List<Line> out = new ArrayList<>();
        int i = 0, n = text.length();
        while (true) {
            int le = lineEnd(i);
            if (le == i) out.add(new Line(i, i));
            int s = i;
            while (s < le) {
                int e = s, lastSpace = -1;
                while (e < le && c.width(text.substring(s, e + 1)) <= width) {
                    if (text.charAt(e) == ' ' && !(e < s + 4 && marker(s) > 0)) lastSpace = e;   // not inside a checkbox
                    e++;
                }
                if (e < le && lastSpace > s) e = lastSpace + 1;   // break at a space
                if (e == s) e = s + 1;
                out.add(new Line(s, e));
                s = e;
            }
            if (le >= n) break;
            i = le + 1;
        }
        return out;
    }

    // ------------------------------------------------------------------ checklists

    /** At a line's start: 1 for an empty box, 2 for a ticked one, 0 for no box. */
    int marker(int at) {
        if (!checklists || at + 4 > text.length() || (at > 0 && text.charAt(at - 1) != '\n')) return 0;
        String m = text.substring(at, at + 4);
        return m.equals(BOX) ? 1 : m.equalsIgnoreCase(TICKED) ? 2 : 0;
    }

    /** Tick or untick the box starting at {@code at}. */
    void toggleCheck(int at) {
        int m = marker(at);
        if (m == 0) return;
        text.setCharAt(at + 1, m == 1 ? 'x' : ' ');
    }

    /** The line the cursor's on: becomes a checklist item, or stops being one. */
    void toggleChecklistLine() {
        int ls = lineStart(cursor);
        if (marker(ls) > 0) {
            text.delete(ls, ls + 4);
            cursor = Math.max(ls, cursor - 4);
        } else {
            if (text.length() + 4 > maxLength) return;
            text.insert(ls, BOX);
            cursor += 4;
        }
        anchor = -1;
    }

    /** The checkbox (its line's start) under a click in a text area, or -1. */
    int checkboxAt(Canvas c, float px, float py, int width) {
        if (!checklists) return -1;
        List<Line> lines = layout(c, width);
        int i = (int) Math.floor((py + scrollY) / 10);
        if (i < 0 || i >= lines.size()) return -1;
        Line l = lines.get(i);
        return marker(l.start) > 0 && px >= -2 && px < 9 ? l.start : -1;
    }

    /** Many lines in a box, wrapped, scrolled so the cursor stays in view. */
    void drawArea(Canvas c, float x0, float y0, int width, float height, boolean focused, String hint, int color, int hintColor, int selColor) {
        if (text.length() == 0 && !focused) {
            c.text(PhoneUI.fit(c, hint, width), x0, y0, hintColor);
            return;
        }
        List<Line> lines = layout(c, width);
        int lh = 10;
        cursor = Math.max(0, Math.min(cursor, text.length()));
        int cl = 0;
        for (int i = 0; i < lines.size(); i++) if (cursor >= lines.get(i).start) cl = i;
        boolean moved = cursor != lastCursor || text.length() != lastLength;
        lastCursor = cursor;
        lastLength = text.length();
        if (focused && moved) {   // keep the cursor's line visible after typing or moving it (the wheel scrolls freely)
            if (cl * lh < scrollY) scrollY = cl * lh;
            if ((cl + 1) * lh > scrollY + height) scrollY = (cl + 1) * lh - height;
        }
        maxScrollY = Math.max(0, lines.size() * lh - height);
        scrollY = Math.round(Math.max(0, Math.min(scrollY, maxScrollY)));
        c.clip(y0, y0 + height);
        boolean ticked = false;   // the item this line belongs to is ticked (its wrapped lines are crossed out too)
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            float y = y0 + i * lh - Math.round(scrollY);
            int m = marker(l.start);
            if (l.start == 0 || text.charAt(l.start - 1) == '\n') ticked = m == 2;
            if (y + lh < y0 || y > y0 + height) continue;
            String s = text.substring(l.start, l.end).replace("\n", "");
            if (focused && hasSelection()) {
                int from = Math.max(selMin(), l.start), to = Math.min(selMax(), l.end);
                if (to > from) {
                    c.fill(x0 + c.width(text.substring(l.start, from).replace("\n", "")), y - 1,
                            x0 + c.width(text.substring(l.start, to).replace("\n", "")) + (to == l.end && l.end > l.start && text.charAt(l.end - 1) == '\n' ? 2 : 0),
                            y + 9, selColor, 11);
                }
            }
            if (m > 0 && l.end >= l.start + 4) {   // the box instead of "[ ] "; the rest where it would be anyway (so clicks and the cursor line up)
                float bx = x0, by = y - 1;
                if (m == 2) c.tinted(Tex.NOTE_BOX_FULL, bx, by, 8, 8, Theme.accent, 3);
                else c.tinted(Tex.NOTE_BOX_EMPTY, bx, by, 8, 8, hintColor, 3);
                String rest = text.substring(l.start + 4, l.end).replace("\n", "");
                float rx = x0 + c.width(text.substring(l.start, l.start + 4));
                if (ticked) c.text(Component.literal(rest).withStyle(ChatFormatting.STRIKETHROUGH).getVisualOrderText(), rx, y, hintColor, 1);
                else c.text(rest, rx, y, color);
            } else if (ticked) c.text(Component.literal(s).withStyle(ChatFormatting.STRIKETHROUGH).getVisualOrderText(), x0, y, hintColor, 1);
            else c.text(s, x0, y, color);
            if (focused && !hasSelection() && i == cl && blink()) {
                c.text("|", x0 + c.width(text.substring(l.start, Math.min(cursor, l.end)).replace("\n", "")), y, color);
            }
        }
        c.noClip();
        PhoneUI.scrollbar(c, y0, y0 + height, scrollY, maxScrollY, v -> scrollY = v);
    }

    /** Cursor position for a click at (px, py) inside a text area drawn with {@link #drawArea}. */
    void clickArea(Canvas c, float px, float py, int width) {
        List<Line> lines = layout(c, width);
        int i = Math.max(0, Math.min(lines.size() - 1, (int) Math.floor((py + scrollY) / 10)));
        Line l = lines.get(i);
        var font = Minecraft.getInstance().font;
        int pos = l.start;
        float acc = 0;
        while (pos < l.end && text.charAt(pos) != '\n') {
            int next = text.offsetByCodePoints(pos, 1);
            float cw = font.width(text.substring(pos, next));
            if (acc + cw / 2 > px) break;
            acc += cw;
            pos = next;
        }
        cursor = pos;
        anchor = -1;
    }

    private static boolean blink() {
        return (Util.getMillis() / 500) % 2 == 0;
    }
}
