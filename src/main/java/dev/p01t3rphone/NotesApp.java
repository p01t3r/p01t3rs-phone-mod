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
    static final TextField editor = new TextField(true, 20000);

    static {
        editor.checklists = true;
    }
    private static String lastSeen = "";
    private static long lastEdit;
    private static float scroll, maxScroll;
    private static float view, maxView;   // scrolling the formatted note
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
                try {   // never saved over: kept beside it to get the notes back from
                    Files.copy(file(), file().resolveSibling("p01t3rphone_notes_damaged_" + System.currentTimeMillis() + ".json"));
                } catch (Exception ignored) {
                }
            }
        }
        return notes;
    }

    private static void save() {
        try {
            String json = GSON.toJson(notes());
            Path tmp = file().resolveSibling("p01t3rphone_notes.json.tmp");   // written whole, then swapped in: a crash can't leave half a file
            Files.writeString(tmp, json);
            Files.move(tmp, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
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
        if (open >= 0 && PhoneUI.field != editor) view = Math.max(0, Math.min(maxView, view - (float) amount * 10));
        else if (open >= 0) editor.scrollY = Math.max(0, Math.min(editor.maxScrollY, editor.scrollY - (float) amount * 10));
        else scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    /** The note without its checkbox markers or Markdown heading marks (for the list). */
    private static String plain(String note) {
        return note.replaceAll("(?m)^\\[[ xX]\\] ", "").replaceAll("(?m)^#{1,6} ", "");
    }

    /** A .md or .txt file from the computer becomes a new note. */
    private static void importFile(Path f) {
        try {
            if (Files.size(f) > 1_000_000) {
                PhoneUI.toast("That file's too big");
                return;
            }
            String text = Markdown.fromFile(Files.readString(f, java.nio.charset.StandardCharsets.UTF_8));
            boolean cut = text.length() > 20000;
            if (cut) text = text.substring(0, 20000);
            if (text.isBlank()) {
                PhoneUI.toast("That file's empty");
                return;
            }
            commit();
            notes().add(0, text);
            save();
            open = 0;
            editor.set(text);
            editor.cursor = 0;
            lastSeen = text;
            view = 0;
            PhoneUI.toast(cut ? "Imported (cut to 20,000 characters)" : "Imported");
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't import a note: {}", e.toString());
            PhoneUI.toast("Couldn't read that file");
        }
    }

    private static String title(String note) {
        String first = plain(note).strip().split("\n", 2)[0];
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
        // import a .md / .txt file
        String imp = "Import";
        float ix = W - 20 - c.width(imp);
        boolean ih = PhoneUI.hover(ix - 3, 12, W - 17, 31);
        c.text(imp, ix, 18, ih ? Theme.dark(Theme.accent) : Theme.accent);
        c.hit(ix - 3, 12, W - 17, 31, p -> FilePicker.open("Notes (.md, .txt)", "md;txt", NotesApp::importFile));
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
            String body = plain(note).strip();
            String rest = body.contains("\n") ? body.split("\n", 2)[1].replace('\n', ' ').strip() : "";
            c.text(PhoneUI.fit(c, rest.isEmpty() ? "No additional text" : rest, W - 10), 5, y + 12, Theme.mut);
            c.fill(5, y + row - 1, W, y + row, Theme.line, 2);
            final int idx = i;
            c.hit(0, y, W, y + row, p -> {
                open = idx;
                editor.set(notes().get(idx));
                editor.cursor = editor.text.length();
                editor.scrollY = 0;
                view = 0;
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
        // checklist: the line you're on becomes an item (or stops being one)
        float kx = dx - 16;
        boolean kh = PhoneUI.hover(kx - 2, 13, kx + 11, 30);
        int kc = kh ? Theme.dark(Theme.accent) : Theme.accent;
        c.fill(kx, 17, kx + 8, 18, kc, 3);
        c.fill(kx, 24, kx + 8, 25, kc, 3);
        c.fill(kx, 18, kx + 1, 24, kc, 3);
        c.fill(kx + 7, 18, kx + 8, 24, kc, 3);
        c.fill(kx + 2, 21, kx + 3, 22, kc, 3);
        c.fill(kx + 3, 22, kx + 4, 23, kc, 3);
        c.fill(kx + 4, 21, kx + 5, 22, kc, 3);
        c.fill(kx + 5, 20, kx + 6, 21, kc, 3);
        c.hit(kx - 3, 12, kx + 12, 31, p -> {
            PhoneUI.keepFocus();
            PhoneUI.focus(editor);
            editor.toggleChecklistLine();
        });
        c.fill(0, 30, W, 31, Theme.line, 1);
        if (confirmDelete) {
            confirm(c);
            return;
        }
        float x0 = 5, y0 = 35, h = H - y0 - 4;
        int width = W - 10;
        boolean focused = PhoneUI.field == editor;
        if (!focused && editor.text.length() > 0) {   // reading: formatted as Markdown; tap a line to type
            c.clip(31, H);
            float total = Markdown.draw(c, editor.get(), x0, y0, width, 31, H, Math.round(view), new Markdown.Actions() {
                @Override
                public void toggle(int at) {
                    if (at + 1 < editor.text.length()) {
                        editor.text.setCharAt(at + 1, editor.text.charAt(at + 1) == ' ' ? 'x' : ' ');
                        PhoneUI.clickSound();
                    }
                }

                @Override
                public void link(String url) {
                    BrowserApp.openLink(url);
                }

                @Override
                public void edit(int lineEnd) {
                    PhoneUI.keepFocus();
                    PhoneUI.focus(editor);
                    editor.cursor = Math.min(lineEnd, editor.text.length());
                    editor.anchor = -1;
                }
            });
            c.noClip();
            maxView = Math.max(0, total - h);
            view = Math.min(view, maxView);
            if (maxView > 0) PhoneUI.scrollbar(c, 31, H, view, maxView, v -> view = v);
            return;
        }
        editor.drawArea(c, x0, y0, width, h, focused, "Start typing", Theme.txt, Theme.fnt, Canvas.lerp(Theme.bg, Theme.accent, 0.45F));
        c.tap(0, y0 - 2, W, H, p -> {
            int box = editor.checkboxAt(c, p[0] - x0, p[1] - y0, width);
            if (box >= 0) {   // tick / untick, without moving the cursor or bringing up typing
                if (PhoneUI.field == editor) PhoneUI.keepFocus();
                editor.toggleCheck(box);
                PhoneUI.clickSound();
                return;
            }
            PhoneUI.keepFocus();
            PhoneUI.focus(editor);
            editor.clickArea(c, p[0] - x0, p[1] - y0, width);
        });
    }
}
