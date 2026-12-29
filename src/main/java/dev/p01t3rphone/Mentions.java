package dev.p01t3rphone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @mentions in group chats: type @ and pick a member; "@Name" shows highlighted in the bubble, and a message that
 * mentions you says so in its notification. Only members, one at a time: no @everyone or @here.
 */
final class Mentions {
    private static final Pattern AT = Pattern.compile("@([A-Za-z0-9_]{1,16})");

    private Mentions() {
    }

    /** No mass pings. */
    private static boolean everyone(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("everyone") || n.equals("here") || n.equals("all");
    }

    /** What's typed after an @ right before the cursor ("" just after the @), or null if not mentioning. */
    static String typing(TextField f) {
        int end = Math.max(0, Math.min(f.cursor, f.text.length()));
        int i = end - 1;
        while (i >= 0 && (Character.isLetterOrDigit(f.text.charAt(i)) || f.text.charAt(i) == '_')) i--;
        if (i < 0 || f.text.charAt(i) != '@') return null;
        if (i > 0 && !Character.isWhitespace(f.text.charAt(i - 1))) return null;   // an email address, not a mention
        if (end - i - 1 > 16) return null;
        return f.text.substring(i + 1, end);
    }

    /** Group members (not you) whose name starts with, then contains, what's typed. */
    static List<UUID> suggest(EssentialBridge.Chat chat, String typed) {
        List<UUID> starts = new ArrayList<>(), contains = new ArrayList<>();
        if (chat == null || !chat.group() || typed == null) return starts;
        String q = typed.toLowerCase(Locale.ROOT);
        for (UUID u : chat.members()) {
            if (u.equals(EssentialBridge.me)) continue;
            String n = People.name(u);
            if (everyone(n)) continue;
            String l = n.toLowerCase(Locale.ROOT);
            if (l.startsWith(q)) starts.add(u);
            else if (l.contains(q)) contains.add(u);
        }
        starts.sort((a, b) -> People.name(a).compareToIgnoreCase(People.name(b)));
        contains.sort((a, b) -> People.name(a).compareToIgnoreCase(People.name(b)));
        starts.addAll(contains);
        return starts.size() > 4 ? starts.subList(0, 4) : starts;
    }

    /** Swap the half-typed "@na" for "@Name ". */
    static void complete(TextField f, UUID who) {
        String typed = typing(f);
        if (typed == null) return;
        int end = Math.max(0, Math.min(f.cursor, f.text.length()));
        f.anchor = -1;
        f.text.delete(end - typed.length(), end);
        f.cursor = end - typed.length();
        f.insert(People.name(who) + " ");
    }

    /** Where the mentions of members are in {@code text}: {start, end} pairs (with the @). */
    static List<int[]> find(String text, List<UUID> members) {
        List<int[]> out = new ArrayList<>();
        if (text == null || text.indexOf('@') < 0 || members == null) return out;
        Matcher m = AT.matcher(text);
        while (m.find()) {
            if (m.start() > 0 && !Character.isWhitespace(text.charAt(m.start() - 1))) continue;
            String name = m.group(1);
            if (everyone(name)) continue;
            for (UUID u : members)
                if (People.name(u).equalsIgnoreCase(name)) {
                    out.add(new int[]{m.start(), m.end()});
                    break;
                }
        }
        return out;
    }

    /** Does {@code text} mention you by name? */
    static boolean mentionsMe(String text) {
        if (text == null || text.indexOf('@') < 0 || EssentialBridge.me == null) return false;
        String me = People.name(EssentialBridge.me);
        Matcher m = AT.matcher(text);
        while (m.find())
            if (m.group(1).equalsIgnoreCase(me) && (m.start() == 0 || Character.isWhitespace(text.charAt(m.start() - 1)))) return true;
        return false;
    }
}
