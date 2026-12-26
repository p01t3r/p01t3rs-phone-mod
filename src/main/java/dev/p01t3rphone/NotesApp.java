package dev.p01t3rphone;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Util;

/** Notes: a list of notes and a full-screen editor. Saved to config/p01t3rphone_notes.json. */
final class NotesApp {
    private static final Gson GSON = new Gson();
    private static List<String> notes;
    private static int open = -1;           // note being edited
    static final TextField editor = new TextField(true, 5000);
    private static String lastSeen = "";
    private static long lastEdit;
    private static float scroll, maxScroll;
    private static boolean confirmDelete;

    private NotesApp() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("p01t3rphone_notes.json");
    }

    private static List<String> notes() {
        if (notes == null) {
            notes = new ArrayList<>();
            try {
                Path f = file();
                if (Files.exists(f)) {
                    List<String> l = GSON.fromJson(Files.readString(f), new TypeToken<List<String>>() {
                    }.getType());
                    if (l != null) notes.addAll(l);
                }
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't read phone notes: {}", e.toString());
            }
        }
        return notes;
    }

    private static void save() {
        try {
            Files.writeString(file(), GSON.toJson(notes()));
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save phone notes: {}", e.toString());
        }
    }

    /** Store what's in the editor; empty notes are dropped. */
    private static void commit() {
        if (open < 0) return;
        List<String> n = notes();
        String text = editor.get();
        if (open < n.size()) {
            if (text.isBlank()) n.remove(open);
            else n.set(open, text);
        } else if (!text.isBlank()) {
            n.add(0, text);
        }
        save();
    }

    static void reset() {
        close();
        scroll = 0;
    }

    static void close() {
        confirmDelete = false;
        if (open >= 0) {
            commit();
            open = -1;
            if (PhoneUI.field == editor) PhoneUI.unfocus();
        }
    }

    static boolean editing() {
        return open >= 0;
    }

    /** Autosave a moment after typing stops. */
    static void tick() {
        if (open < 0) return;
        String now = editor.get();
        if (!now.equals(lastSeen)) {   // still typing
            lastSeen = now;
            lastEdit = Util.getMillis();
            return;
        }
        String saved = open < notes().size() ? notes().get(open) : "";
        if (!now.equals(saved) && Util.getMillis() - lastEdit > 1500) {
            if (open >= notes().size()) {   // a new note gets its place once it has text
                if (now.isBlank()) return;
                notes().add(0, now);
                open = 0;
            } else {
                notes().set(open, now);
            }
            save();
        }
    }

    static void scroll(double amount) {
        if (open >= 0) editor.scrollY = Math.max(0, Math.min(editor.maxScrollY, editor.scrollY - (float) amount * 10));
        else scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    private static String title(String note) {
        String first = note.strip().split("\n", 2)[0];
        return first.isEmpty() ? "New Note" : first;
    }

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, Theme.bg, 0);
        PhoneUI.statusBar(c, Theme.txt);
        if (open >= 0) {
            drawEditor(c);
            return;
        }
        c.text(PhoneUI.bold("Notes"), 6, 17, Theme.txt, 1);   // an app: the home button leaves it
        // new note button
        boolean nh = PhoneUI.hover(W - 16, 13, W - 2, 30);
        c.tinted(Tex.NEW_NOTE, W - 13, 17, 8, 8, nh ? Theme.dark(Theme.accent) : Theme.accent, 3);
        c.hit(W - 17, 12, W, 31, p -> {
            open = notes().size();
            editor.set("");
            PhoneUI.focus(editor);
        });
        c.fill(0, 30, W, 31, Theme.line, 1);

        List<String> n = notes();
        int row = 22, top = 31;
        if (n.isEmpty()) {
            String s = "No notes";
            c.text(s, (W - c.width(s)) / 2F, H / 2F - 4, Theme.mut);
            return;
        }
        maxScroll = Math.max(0, n.size() * row - (H - top));
        scroll = Math.min(scroll, maxScroll);
        c.clip(top, H);
        for (int i = 0; i < n.size(); i++) {
            float y = top + i * row - Math.round(scroll);
            if (y + row < top || y > H) continue;
            if (PhoneUI.my >= top && PhoneUI.hover(0, y, W, y + row)) c.fill(0, y, W, y + row - 1, Theme.hover, 1);
            String note = n.get(i);
            c.text(PhoneUI.fit(c, title(note), W - 10), 5, y + 3, Theme.txt);
            String rest = note.strip().contains("\n") ? note.strip().split("\n", 2)[1].replace('\n', ' ').strip() : "";
            c.text(PhoneUI.fit(c, rest.isEmpty() ? "No additional text" : rest, W - 10), 5, y + 12, Theme.mut);
            c.fill(5, y + row - 1, W, y + row, Theme.line, 1);
            final int idx = i;
            c.hit(0, y, W, y + row, p -> {
                open = idx;
                editor.set(notes().get(idx));
                editor.cursor = editor.text.length();
                editor.scrollY = 0;
            });
        }
        c.noClip();
        PhoneUI.scrollbar(c, top, H, scroll, maxScroll, v -> scroll = v);
    }

    /** "Delete this note?" over the editor, with Cancel and Delete. */
    private static void confirm(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        float bw = W - 16, bh = 46, x0 = 8, y0 = Math.round((H - bh) / 2);
        // text always draws over shapes, so only the lines above the box are shown (faded) behind it
        java.util.List<String> lines = PhoneUI.wrap(editor.get().replace('\n', ' '), W - 10);
        for (int i = 0; i < lines.size() && 35 + i * 10 + 9 < y0; i++) c.text(lines.get(i), 5, 35 + i * 10, Theme.fnt);
        c.hit(0, 31, W, H, p -> {
        });
        c.round(x0, y0, x0 + bw, y0 + bh, 2, Theme.card, 5);
        String q = PhoneUI.fit(c, "Delete this note?", bw - 8);
        c.text(q, Math.round(x0 + (bw - c.width(q)) / 2), y0 + 7, Theme.txt);
        c.fill(x0, y0 + 22, x0 + bw, y0 + 23, Theme.line, 6);
        c.fill(Math.round(x0 + bw / 2), y0 + 23, Math.round(x0 + bw / 2) + 1, y0 + bh, Theme.line, 6);
        float mid = Math.round(x0 + bw / 2);
        boolean ch = PhoneUI.hover(x0, y0 + 23, mid, y0 + bh), dh = PhoneUI.hover(mid + 1, y0 + 23, x0 + bw, y0 + bh);
        String cancel = "Cancel", del = "Delete";
        c.text(cancel, Math.round(x0 + (mid - x0 - c.width(cancel)) / 2), y0 + 30, ch ? Theme.dark(Theme.accent) : Theme.accent);
        c.text(del, Math.round(mid + 1 + (x0 + bw - mid - 1 - c.width(del)) / 2), y0 + 30, dh ? 0xFFB82733 : 0xFFE0333F);
        c.hit(x0, y0 + 23, mid, y0 + bh, p -> confirmDelete = false);
        c.hit(mid + 1, y0 + 23, x0 + bw, y0 + bh, p -> {
            confirmDelete = false;
            if (open < notes().size()) notes().remove(open);
            save();
            open = -1;
        });
    }

    private static void drawEditor(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        PhoneUI.backButton(c, "Notes", NotesApp::close);
        // delete
        String del = "Delete";
        float dx = W - 4 - c.width(del);
        boolean dh = PhoneUI.hover(dx - 2, 13, W, 30);
        c.text(del, dx, 18, dh ? 0xFFB82733 : 0xFFE0333F);
        c.hit(dx - 3, 12, W, 31, p -> {
            confirmDelete = true;
            PhoneUI.unfocus();
        });
        c.fill(0, 30, W, 31, Theme.line, 1);
        if (confirmDelete) {
            confirm(c);
            return;
        }
        float x0 = 5, y0 = 35, h = H - y0 - 4;
        int width = W - 10;
        boolean focused = PhoneUI.field == editor;
        editor.drawArea(c, x0, y0, width, h, focused, "Start typing", Theme.txt, Theme.fnt, Canvas.lerp(Theme.bg, Theme.accent, 0.45F));
        c.tap(0, y0 - 2, W, H, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(editor);
            editor.clickArea(c, p[0] - x0, p[1] - y0, width);
        });
    }
}
