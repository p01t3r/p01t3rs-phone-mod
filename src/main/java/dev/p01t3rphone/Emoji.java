package dev.p01t3rphone;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

/**
 * Custom emojis in Chat: {@code :name:} in a message shows as its picture. The pictures are the files in
 * textures/emojis, used exactly as named: the emoji's name is the file name up to its first "_" (the rest is who drew
 * it), so {@code lol_artist.png} is {@code :lol:}. Names ignore capitals. Sent as plain text, so people without the
 * phone see {@code :lol:}.
 */
final class Emoji {
    private static final Pattern TOKEN = Pattern.compile(":([A-Za-z0-9<]{1,32}):");
    private static final Map<String, String> ALIASES = Map.of("<", "angry");   // :<: is the angry one (no "<" in file names)
    private static Map<String, Identifier> all;   // name -> picture, in file order
    private static final List<String> recent = new ArrayList<>();
    private static boolean recentLoaded;
    static final float SIZE = 9;   // in a line of text
    static final float BUBBLE = 13;   // in a chat bubble (its lines grow to fit)

    private Emoji() {
    }

    /** Every emoji, by name (found once, from the files in the mod). */
    static Map<String, Identifier> all() {
        if (all != null) return all;
        all = new LinkedHashMap<>();
        try {
            Path dir = FabricLoader.getInstance().getModContainer(Phone.ID).flatMap(m -> m.findPath("assets/p01t3rphone/textures/emojis")).orElse(null);
            if (dir != null) {
                List<String> files = new ArrayList<>();
                try (Stream<Path> s = Files.list(dir)) {
                    s.forEach(p -> files.add(p.getFileName().toString()));
                }
                files.sort(String::compareTo);
                for (String f : files) {
                    if (!f.endsWith(".png") || !f.matches("[a-z0-9_.-]+")) continue;   // Minecraft only loads these names
                    String base = f.substring(0, f.length() - 4);
                    String name = (base.contains("_") ? base.substring(0, base.indexOf('_')) : base).toLowerCase(Locale.ROOT);
                    if (!name.isEmpty()) all.putIfAbsent(name, Identifier.fromNamespaceAndPath("p01t3rphone", "textures/emojis/" + f));
                }
            }
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't list emojis: {}", e.toString());
        }
        return all;
    }

    /** The picture for a name (as typed between the colons), or null. */
    static Identifier get(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        Identifier id = all().get(n);
        if (id == null && ALIASES.containsKey(n)) id = all().get(ALIASES.get(n));
        return id;
    }

    static boolean has(String text) {
        if (text == null || text.indexOf(':') < 0) return false;
        Matcher m = TOKEN.matcher(text);
        while (m.find()) if (get(m.group(1)) != null) return true;
        return false;
    }

    /** Only 1 to 3 emojis (and spaces): shown big, without a bubble. */
    static List<Identifier> big(String text) {
        if (text == null || text.length() > 120 || !has(text)) return null;
        List<Identifier> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(text);
        int pos = 0;
        while (m.find()) {
            if (!text.substring(pos, m.start()).isBlank()) return null;
            Identifier id = get(m.group(1));
            if (id == null) return null;
            out.add(id);
            pos = m.end();
        }
        if (!text.substring(pos).isBlank() || out.isEmpty() || out.size() > 3) return null;
        return out;
    }

    /** A line's width with its emojis drawn as pictures. */
    static float width(Canvas c, String line) {
        return width(c, line, SIZE);
    }

    static float width(Canvas c, String line, float size) {
        float w = 0;
        int pos = 0;
        Matcher m = TOKEN.matcher(line);
        while (m.find()) {
            if (get(m.group(1)) == null) continue;
            w += c.width(line.substring(pos, m.start())) + size + 1;
            pos = m.end();
        }
        return w + c.width(line.substring(pos));
    }

    /** A line of text with its emojis as pictures. */
    static void draw(Canvas c, String line, float x, float y, int ink) {
        draw(c, line, x, y, ink, SIZE);
    }

    /** {@code y} is the text's top; the pictures sit centred on it. */
    static void draw(Canvas c, String line, float x, float y, int ink, float size) {
        float iy = y - (size == SIZE ? 1 : Math.round((size - 7) / 2F));
        int pos = 0;
        Matcher m = TOKEN.matcher(line);
        c.exact(true);
        while (m.find()) {
            Identifier id = get(m.group(1));
            if (id == null) continue;
            String before = line.substring(pos, m.start());
            if (!before.isEmpty()) c.text(before, x, y, ink);
            x += c.width(before);
            c.image(id, x, iy, size, size, 3);
            x += size + 1;
            pos = m.end();
        }
        c.exact(false);
        String rest = line.substring(pos);
        if (!rest.isEmpty()) c.text(rest, x, y, ink);
    }

    /** Lines that fit {@code room}, with emojis measured as pictures {@code size} wide (words kept whole when they fit). */
    static List<String> wrap(Canvas c, String text, float room, float size) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\n", -1)) {
            String line = "";
            for (String word : para.split(" ", -1)) {
                String next = line.isEmpty() ? word : line + " " + word;
                if (width(c, next, size) <= room || line.isEmpty() && width(c, word, size) <= room) {
                    line = next;
                    continue;
                }
                if (!line.isEmpty()) out.add(line);
                line = "";
                if (width(c, word, size) <= room) {   // on the next line
                    line = word;
                    continue;
                }
                // a word too long for a line on its own: cut it (never inside an emoji)
                Matcher m = TOKEN.matcher(word);
                int pos = 0;
                List<String> parts = new ArrayList<>();
                while (m.find()) {
                    if (get(m.group(1)) == null) continue;
                    for (char ch : word.substring(pos, m.start()).toCharArray()) parts.add(String.valueOf(ch));
                    parts.add(m.group());
                    pos = m.end();
                }
                for (char ch : word.substring(pos).toCharArray()) parts.add(String.valueOf(ch));
                for (String part : parts) {
                    if (!line.isEmpty() && width(c, line + part, size) > room) {
                        out.add(line);
                        line = "";
                    }
                    line += part;
                }
            }
            out.add(line);
        }
        return out;
    }

    // ------------------------------------------------------------------ one line, cut to fit (previews, notifications)

    /** A piece of a line: text, or an emoji (text null). */
    record Seg(String text, Identifier emoji) {
    }

    /** The line in pieces, cut to {@code room} pixels with ".." if it's too long (emojis aren't cut in half). */
    static List<Seg> fit(String line, java.util.function.ToIntFunction<String> width, float room) {
        List<Seg> segs = new ArrayList<>();
        int pos = 0;
        Matcher m = TOKEN.matcher(line);
        while (m.find()) {
            Identifier id = get(m.group(1));
            if (id == null) continue;
            if (m.start() > pos) segs.add(new Seg(line.substring(pos, m.start()), null));
            segs.add(new Seg(null, id));
            pos = m.end();
        }
        if (pos < line.length()) segs.add(new Seg(line.substring(pos), null));
        float total = 0;
        for (Seg g : segs) total += g.text != null ? width.applyAsInt(g.text) : SIZE + 1;
        if (total <= room) return segs;
        float left = room - width.applyAsInt("..");
        List<Seg> out = new ArrayList<>();
        for (Seg g : segs) {
            float w = g.text != null ? width.applyAsInt(g.text) : SIZE + 1;
            if (w <= left) {
                out.add(g);
                left -= w;
                continue;
            }
            if (g.text != null) {   // as much of this text as fits
                int end = g.text.length();
                while (end > 0 && width.applyAsInt(g.text.substring(0, end)) > left) end--;
                if (end > 0) out.add(new Seg(g.text.substring(0, end), null));
            }
            break;
        }
        out.add(new Seg("..", null));
        return out;
    }

    /** On the phone: a line with emojis as pictures, cut to fit. */
    static void drawFit(Canvas c, String line, float x, float y, float room, int ink) {
        if (!has(line)) {
            c.text(PhoneUI.fit(c, line, room), x, y, ink);
            return;
        }
        for (Seg g : fit(line, c::width, room)) {
            if (g.text != null) {
                c.text(g.text, x, y, ink);
                x += c.width(g.text);
            } else {
                c.exact(true);
                c.image(g.emoji, x, y - 1, SIZE, SIZE, 3);
                c.exact(false);
                x += SIZE + 1;
            }
        }
    }

    // ------------------------------------------------------------------ typing

    /** What's typed after a ":" right before the cursor (at least one letter), or null. */
    static String typing(TextField f) {
        int end = Math.max(0, Math.min(f.cursor, f.text.length()));
        int i = end - 1;
        while (i >= 0 && (Character.isLetterOrDigit(f.text.charAt(i)) || f.text.charAt(i) == '<')) i--;
        if (i < 0 || f.text.charAt(i) != ':' || end - i - 1 < 1 || end - i - 1 > 32) return null;
        if (i > 0 && f.text.charAt(i - 1) != ' ' && f.text.charAt(i - 1) != ':') return null;   // "10:30", not an emoji
        return f.text.substring(i + 1, end);
    }

    /** Emojis whose name starts with, then contains, what's typed (4 at most). */
    static List<String> suggest(String typed) {
        List<String> starts = new ArrayList<>(), contains = new ArrayList<>();
        if (typed == null) return starts;
        String q = typed.toLowerCase(Locale.ROOT);
        for (String n : all().keySet()) {
            if (n.startsWith(q)) starts.add(n);
            else if (n.contains(q)) contains.add(n);
        }
        if (q.equals("<") && all().containsKey("angry")) starts.add(0, "angry");
        starts.addAll(contains);
        return starts.size() > 4 ? starts.subList(0, 4) : starts;
    }

    /** Swap the half-typed ":na" for ":name: ". */
    static void complete(TextField f, String name) {
        String typed = typing(f);
        if (typed == null) return;
        int end = Math.max(0, Math.min(f.cursor, f.text.length()));
        f.anchor = -1;
        f.text.delete(end - typed.length() - 1, end);
        f.cursor = end - typed.length() - 1;
        f.insert(":" + name + ": ");
    }

    /** From the picker: put ":name: " in at the cursor. */
    static void insert(TextField f, String name) {
        int at = Math.max(0, Math.min(f.cursor, f.text.length()));
        boolean space = at > 0 && f.text.charAt(at - 1) != ' ';
        f.anchor = -1;
        f.insert((space ? " " : "") + ":" + name + ": ");
    }

    // ------------------------------------------------------------------ recent

    private static Path recentFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_emoji_recent.txt");
    }

    static List<String> recent() {
        if (!recentLoaded) {
            recentLoaded = true;
            try {
                for (String l : Files.readAllLines(recentFile())) if (all().containsKey(l.trim()) && recent.size() < 20) recent.add(l.trim());
            } catch (Exception ignored) {
            }
        }
        return recent;
    }

    /** A message was sent: its emojis to the front of the recent ones (20 kept). */
    static void sent(String text) {
        if (!has(text)) return;
        recent();
        List<String> used = new ArrayList<>();
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            String n = m.group(1).toLowerCase(Locale.ROOT);
            if (ALIASES.containsKey(n) && !all().containsKey(n)) n = ALIASES.get(n);
            if (all().containsKey(n) && !used.contains(n)) used.add(n);
        }
        for (int i = used.size() - 1; i >= 0; i--) {
            recent.remove(used.get(i));
            recent.add(0, used.get(i));
        }
        while (recent.size() > 20) recent.remove(recent.size() - 1);
        try {
            Files.write(recentFile(), recent);
        } catch (Exception ignored) {
        }
    }
}
