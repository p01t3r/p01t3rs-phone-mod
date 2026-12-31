package dev.p01t3rphone;

import dev.p01t3rphone.EssentialBridge.Chat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * Photos: your Minecraft screenshots as a grid, a full-screen viewer, and sending a picture into a chat
 * (uploaded through Essential's own screenshot sharing). Also shows pictures from chats full screen.
 */
final class PhotosApp {
    enum Sub { GRID, VIEW, SHARE }

    private static Sub sub = Sub.GRID;
    private static boolean fromCamera;   // opened from the Camera's thumbnail: going back returns to the Camera
    private static volatile List<Path> files = List.of();
    private static long scannedAt;
    private static int index = -1;
    private static String remoteId;          // viewing a picture from a chat instead of a file
    private static long pickFor = -1;        // opened from a chat's photo button: Send goes straight there
    private static boolean pickWallpaper;    // opened from Settings' + : tapping a photo makes it a wallpaper
    private static boolean pickPaint;        // opened from Paint: tapping a picture imports it to draw on
    private static float scroll, maxScroll;
    private static float zoom = 1, panX, panY;   // full-screen viewer: scroll to zoom, drag to move around

    private PhotosApp() {
    }

    /** Open the gallery; {@code chatId >= 0} means picking a picture to send to that chat. */
    static void open(long chatId) {
        MarkupEditor.close();
        fromCamera = false;
        pickWallpaper = false;
        pickPaint = false;
        sub = Sub.GRID;
        pickFor = chatId;
        remoteId = null;
        index = -1;
        scroll = 0;
        Images.retryFailed();   // one caught half-written gets another go
        scan();
    }

    /** Opened from the wallpaper settings: pick a photo to add as a wallpaper. */
    static void pickWallpaper() {
        PhoneUI.open(PhoneUI.Page.PHOTOS);
        pickWallpaper = true;
    }

    /** Opened from Paint: pick a picture to import. */
    static void pickForPaint() {
        PhoneUI.open(PhoneUI.Page.PHOTOS);
        pickPaint = true;
    }

    /** Straight to the newest screenshot (the photo just taken). */
    static void viewNewest() {
        open(-1);
        fromCamera = true;
        scanNow();   // the one just taken
        if (files.isEmpty()) return;
        index = 0;
        resetZoom();
        sub = Sub.VIEW;
    }

    /** Show a picture from a chat full screen. */
    static void viewRemote(String mediaId) {
        resetZoom();
        remoteId = mediaId;
        pickFor = -1;
        sub = Sub.VIEW;
    }

    /** After saving a drawing: show the new copy. */
    static void showSaved(Path saved) {
        scanNow();
        index = Math.max(0, files.indexOf(saved));
        resetZoom();
        sub = files.isEmpty() ? Sub.GRID : Sub.VIEW;
    }

    static boolean viewingRemote() {
        return remoteId != null;
    }

    private static volatile boolean scanning;

    /** Every picture in the screenshots folder, newest first (no limit; only the ones on screen get loaded). */
    private static List<Path> listAll() {
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> list = new ArrayList<>(s.filter(p -> {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return Files.isRegularFile(p) && (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg"));
            }).toList());
            java.util.Map<Path, Long> when = new java.util.HashMap<>();
            for (Path p : list) when.put(p, modified(p));
            list.sort(Comparator.comparingLong((Path p) -> when.get(p)).reversed());
            return List.copyOf(list);
        } catch (Exception e) {
            return List.of();
        }
    }

    /** Looks again in the background (a big folder takes a moment). */
    private static void scan() {
        scannedAt = Util.getMillis();
        if (scanning) return;
        scanning = true;
        Util.ioPool().execute(() -> {
            List<Path> found = listAll();
            Minecraft.getInstance().execute(() -> {
                scanning = false;
                if (sub != Sub.GRID && remoteId == null && index >= 0 && index < files.size()) {   // looking at one: stay on it if newer ones came in before it
                    int at = found.indexOf(files.get(index));
                    if (at < 0) return;
                    index = at;
                }
                files = found;
            });
        });
    }

    /** Looks again now (when the next step needs the answer). */
    private static void scanNow() {
        scannedAt = Util.getMillis();
        files = listAll();
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Back one step; false when there's nowhere left to go inside the app. */
    static boolean back() {
        if (MarkupEditor.open()) {
            MarkupEditor.close();
            return true;
        }
        switch (sub) {
            case SHARE -> sub = Sub.VIEW;
            case VIEW -> {
                if (remoteId != null) {
                    remoteId = null;
                    return false;   // came from a chat: go back to it
                }
                sub = Sub.GRID;
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    static void scroll(double amount) {
        if (sub != Sub.VIEW) {
            scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
            return;
        }
        float before = zoom;
        zoom = Math.max(1, Math.min(8, zoom * (float) Math.pow(1.25, amount)));
        // keep the point under the cursor in place while zooming
        float mx = Float.isNaN(PhoneUI.mx) ? PhoneUI.W / 2F : PhoneUI.mx, my = Float.isNaN(PhoneUI.my) ? PhoneUI.H / 2F : PhoneUI.my;
        float cx = PhoneUI.W / 2F, cy = (32 + PhoneUI.H) / 2F;
        panX = (panX - (mx - cx)) * (zoom / before) + (mx - cx);
        panY = (panY - (my - cy)) * (zoom / before) + (my - cy);
        if (zoom == 1) panX = panY = 0;
    }

    private static void resetZoom() {
        zoom = 1;
        panX = panY = 0;
    }

    // ------------------------------------------------------------------ drawing

    static void draw(Canvas c) {
        if (MarkupEditor.open()) {
            MarkupEditor.draw(c);
            return;
        }
        switch (sub) {
            case GRID -> grid(c);
            case VIEW -> view(c);
            case SHARE -> share(c);
        }
    }

    private static void titleBar(Canvas c, String back, Runnable onBack, String title, int bg, int ink) {
        int W = PhoneUI.W;
        c.fill(0, 0, W, 31, bg, 1);
        PhoneUI.statusBar(c, ink);
        if (back != null) PhoneUI.backButton(c, back, onBack);
        float tw = c.width(title);
        float left = back == null ? 6 : 14 + c.width(back) + 4;
        if (back == null) c.text(PhoneUI.bold(title), 6, 17, ink, 1);
        else if ((W - tw) / 2F > left) c.text(PhoneUI.bold(title), (W - tw) / 2F, 18, ink, 1);
    }

    private static void grid(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        if (Util.getMillis() - scannedAt > 5000) scan();   // pick up new screenshots
        c.fill(0, 0, W, H, Theme.bg, 0);
        if (pickFor >= 0) titleBar(c, "Chat", () -> PhoneUI.open(PhoneUI.Page.CHAT), "Photos", Theme.bg, Theme.txt);
        else if (pickWallpaper) titleBar(c, "Settings", SettingsApp::openWallpaper, "Pick", Theme.bg, Theme.txt);
        else if (pickPaint) titleBar(c, "Paint", () -> PhoneUI.open(PhoneUI.Page.PAINT), "Import", Theme.bg, Theme.txt);
        else titleBar(c, null, null, "Photos", Theme.bg, Theme.txt);
        c.fill(0, 30, W, 31, Theme.line, 2);
        if (files.isEmpty()) {
            if (scanning) return;   // still looking
            List<String> lines = PhoneUI.wrap("No screenshots yet. Press F2 to take one.", W - 12);
            for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), (W - c.width(lines.get(i))) / 2F, H / 2F - 8 + i * 10, Theme.mut);
            return;
        }
        int cols = Math.max(3, W / 34);
        float gap = 1, size = (W - gap * (cols - 1)) / cols;
        int rows = (files.size() + cols - 1) / cols;
        maxScroll = Math.max(0, rows * (size + gap) - (H - 31));
        scroll = Math.min(scroll, maxScroll);
        c.clip(31, H);
        for (int i = 0; i < files.size(); i++) {
            float x0 = (i % cols) * (size + gap), y0 = 31 + (i / cols) * (size + gap) - scroll;
            if (y0 + size < 31 || y0 > H) continue;
            Images.Tex t = Images.file(files.get(i), Images.THUMB);
            if (t == null) c.fill(x0, y0, x0 + size, y0 + size, Theme.card, 1);
            else cropped(c, t, x0, y0, size, size, 1);
            final int idx = i;
            c.hit(x0, y0, x0 + size, y0 + size, p -> {
                if (pickPaint) {   // into Paint, to draw on
                    Path f = files.get(idx);
                    PhoneUI.open(PhoneUI.Page.PAINT);
                    PaintApp.importFrom(f);
                    return;
                }
                if (pickWallpaper) {   // straight in as a wallpaper, back to the settings
                    Theme.setWallpaper(files.get(idx));
                    SettingsApp.openWallpaper();
                    return;
                }
                index = idx;
                resetZoom();
                sub = Sub.VIEW;
            });
        }
        c.noClip();
        PhoneUI.scrollbar(c, 31, H, scroll, maxScroll, v -> scroll = v);
    }

    /** Draws a texture filling the box, cropping the middle (like a gallery thumbnail). */
    private static void cropped(Canvas c, Images.Tex t, float x0, float y0, float w, float h, int layer) {
        cropped(c, t, x0, y0, w, h, -1, layer);
    }

    static void cropped(Canvas c, Images.Tex t, float x0, float y0, float w, float h, int tint, int layer) {
        float ta = t.w() / (float) t.h(), ba = w / h;
        float u0 = 0, u1 = 1, v0 = 0, v1 = 1;
        if (ta > ba) {
            float keep = ba / ta;
            u0 = (1 - keep) / 2;
            u1 = 1 - u0;
        } else {
            float keep = ta / ba;
            v0 = (1 - keep) / 2;
            v1 = 1 - v0;
        }
        c.image(t.id(), x0, y0, x0 + w, y0 + h, u0, v0, u1, v1, tint, layer);
    }

    private static void view(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        boolean remote = remoteId != null;
        c.fill(0, 0, W, H, 0xFF000000, 0);
        String back = remote ? "Chat" : fromCamera ? "Camera" : "Photos";
        titleBar(c, back, () -> {
            if (fromCamera && !remote) {
                PhoneUI.open(PhoneUI.Page.CAMERA);
                return;
            }
            if (!back()) PhoneUI.open(PhoneUI.Page.CHAT);
        }, "", 0xFF000000, 0xFFFFFFFF);
        String act = remote ? "Save" : pickFor < 0 ? "Edit" : null;   // keep a chat picture / draw on your own
        if (act != null) {
            float ax = W - 6 - c.width(act);
            boolean ah = PhoneUI.hover(ax - 3, 14, W, 30);
            c.text(PhoneUI.bold(act), ax, 18, ah ? 0xFFFFFFFF : Theme.accent, 1);
            c.hit(ax - 3, 14, W, 30, p -> {
                if (remote) Images.saveRemote(remoteId);
                else if (index >= 0 && index < files.size()) MarkupEditor.start(files.get(index));
            });
        }
        float top = 32, bottom = remote ? H - 4 : H - 22;
        boolean swipe = !remote && files.size() > 1;   // more than one photo: swipe (or tap the arrows) between them
        // the swipe springs back / slides in after you let go
        if (!dragging) swipeX += (0 - swipeX) * Math.min(1, clock() * 14);
        if (Math.abs(swipeX) < 0.3F) swipeX = 0;
        Images.Tex t = picture(remote, index, zoom > 2.5F ? Images.ZOOMED : Images.VIEW);
        if (!remote && (index < 0 || index >= files.size())) {
            sub = Sub.GRID;
            return;
        }
        float gapW = W + 6;   // one photo's width plus a gap: where the next one sits
        float[] box = place(t, top, bottom, zoom, panX, panY);
        if (t == null) {
            boolean failed = remote ? Images.failed("m" + Images.VIEW + ":" + remoteId) : Images.failed("f" + Images.VIEW + ":" + files.get(index));
            String s = failed ? "Couldn't load picture" : "Loading...";
            c.text(s, (W - c.width(s)) / 2F + swipeX, (top + bottom) / 2F - 4, 0xFF8C8C94);
        } else drawPicture(c, t, box, swipeX, top, bottom);
        if (swipe && swipeX != 0) {   // the neighbour coming in
            int other = swipeX < 0 ? index + 1 : index - 1;
            if (other >= 0 && other < files.size()) {
                Images.Tex o = picture(false, other, Images.VIEW);
                if (o != null) drawPicture(c, o, place(o, top, bottom, 1, 0, 0), swipeX + (swipeX < 0 ? gapW : -gapW), top, bottom);
            }
        }
        // drag: moves a zoomed photo around; otherwise swipes to the next one
        c.gesture(0, top, W, bottom, new Canvas.Gesture() {
            float lx, ly;

            @Override
            public void press(float[] p) {
                lx = p[0];
                ly = p[1];
                dragging = zoom <= 1.01F && swipe;
            }

            @Override
            public void move(float[] p) {
                if (dragging) {
                    float d = p[0] - lx;
                    boolean atEnd = d > 0 && index == 0 || d < 0 && index == files.size() - 1;
                    swipeX += atEnd ? d * 0.3F : d;   // resists past the first and last photo
                } else {
                    panX += p[0] - lx;
                    panY += p[1] - ly;
                }
                lx = p[0];
                ly = p[1];
            }

            @Override
            public void release(float[] p) {
                if (!dragging) return;
                dragging = false;
                if (swipeX < -W * 0.18F && index < files.size() - 1) step(1, gapW);
                else if (swipeX > W * 0.18F && index > 0) step(-1, gapW);
            }
        });
        if (swipe && zoom <= 1.01F) {   // arrows at the sides
            float my = (top + bottom) / 2F;
            if (index > 0) arrow(c, 3, my, true, () -> step(-1, gapW));
            if (index < files.size() - 1) arrow(c, W - 11, my, false, () -> step(1, gapW));
        }
        if (zoom > 1.01F) {
            String z = Math.round(zoom * 10) / 10F + "x";
            c.text(z, W - 4 - c.width(z), 34, 0xFF8C8C94);
        }
        if (!remote && pickFor >= 0) {   // picking a photo for a chat: just Send
            String label = "Send";
            float b1 = c.width(label) + 12;
            float x0 = Math.round((W - b1) / 2), y0 = H - 18;
            boolean hot = PhoneUI.hover(x0, y0, x0 + b1, y0 + 13);
            c.round(x0, y0, x0 + b1, y0 + 13, 2, hot ? Theme.dark(Theme.accent) : Theme.accent, 2);
            c.text(label, x0 + 6, y0 + 3, 0xFFFFFFFF);
            c.hit(x0, y0, x0 + b1, y0 + 13, p -> {
                send(pickFor);
                PhoneUI.open(PhoneUI.Page.CHAT);
            });
        } else if (!remote) {   // share, copy, wallpaper, delete
            boolean armed = Util.getMillis() - deleteArmedAt < 3000;
            net.minecraft.resources.Identifier[] icons = {Tex.PHOTO_SHARE, Tex.PHOTO_COPY, Tex.PHOTO_WALLPAPER, Tex.PHOTO_DELETE};
            float gap = (W - 4 * 14) / 5F, y0 = H - 19;
            for (int i = 0; i < 4; i++) {
                float x0 = Math.round(gap + i * (14 + gap));
                boolean hot = PhoneUI.hover(x0 - 2, y0 - 2, x0 + 16, y0 + 16);
                if (hot) c.round(x0 - 2, y0 - 2, x0 + 16, y0 + 16, 2, 0xFF333336, 2);
                int tint = i == 3 && armed ? 0xFFFF453A : 0xFFFFFFFF;
                c.tinted(icons[i], x0 + 1, y0 + 1, 12, 12, tint, 3);
                int which = i;
                c.hit(x0 - 2, y0 - 2, x0 + 16, y0 + 16, p -> photoAction(which));
            }
        }
    }

    private static long deleteArmedAt;
    private static float swipeX;
    private static boolean dragging;
    private static long lastFrame;

    /** Seconds since the last frame (for the swipe's spring). */
    private static float clock() {
        long now = Util.getNanos();
        float dt = lastFrame == 0 ? 0 : Math.min(0.05F, (now - lastFrame) / 1e9F);
        lastFrame = now;
        return dt;
    }

    private static Images.Tex picture(boolean remote, int i, int res) {
        if (remote) {
            Images.Tex t = Images.remote(remoteId, res);
            return t == null && res != Images.VIEW ? Images.remote(remoteId, Images.VIEW) : t;
        }
        if (i < 0 || i >= files.size()) return null;
        Images.Tex t = Images.file(files.get(i), res);
        return t == null && res != Images.VIEW ? Images.file(files.get(i), Images.VIEW) : t;
    }

    /** Where a picture goes in the view: x0, y0, w, h (zoomed and moved; kept covering the view where it can). */
    private static float[] place(Images.Tex t, float top, float bottom, float z, float px, float py) {
        if (t == null) return null;
        int W = PhoneUI.W;
        float bw = W - 4, bh = bottom - top;
        float k = Math.min(bw / t.w(), bh / t.h()) * z;
        float w = t.w() * k, h = t.h() * k;
        float maxX = Math.max(0, (w - bw) / 2), maxY = Math.max(0, (h - bh) / 2);
        if (z == zoom) {   // the photo being looked at: keep it from sliding off
            panX = Math.max(-maxX, Math.min(maxX, panX));
            panY = Math.max(-maxY, Math.min(maxY, panY));
            px = panX;
            py = panY;
        }
        return new float[]{(W - w) / 2 + px, top + (bh - h) / 2 + py, w, h};
    }

    /** A picture at its place, moved sideways by {@code dx}, cut to the view (the canvas only clips up and down). */
    private static void drawPicture(Canvas c, Images.Tex t, float[] b, float dx, float top, float bottom) {
        float x0 = b[0] + dx, y0 = b[1], w = b[2], h = b[3];
        float vx0 = 2, vx1 = PhoneUI.W - 2;
        float ix0 = Math.max(x0, vx0), ix1 = Math.min(x0 + w, vx1);
        if (ix1 <= ix0) return;
        c.clip(top, bottom);
        c.exact(true);   // photos pan smoothly; they aren't pixel art
        c.image(t.id(), ix0, y0, ix1, y0 + h, (ix0 - x0) / w, 0, (ix1 - x0) / w, 1, 1);
        c.exact(false);
        c.noClip();
    }

    /** To the next (1) or previous (-1) photo, sliding in from that side. */
    private static void step(int dir, float gapW) {
        int to = index + dir;
        if (to < 0 || to >= files.size()) return;
        index = to;
        resetZoom();
        swipeX += dir * gapW;   // the new photo starts where it was next to the old one, then slides to the middle
        deleteArmedAt = 0;
    }

    private static void arrow(Canvas c, float x, float y, boolean left, Runnable go) {
        boolean hot = PhoneUI.hover(x - 2, y - 8, x + 10, y + 8);
        c.round(x - 2, y - 8, x + 10, y + 8, 2, hot ? 0xAA000000 : 0x66000000, 3);
        c.tinted(left ? Tex.SMALL_ARROW_LEFT : Tex.SMALL_ARROW_RIGHT, x, y - 4, 8, 8, 0xFFFFFFFF, 4);
        c.hit(x - 2, y - 8, x + 10, y + 8, p -> go.run());
    }

    private static void photoAction(int which) {
        if (index < 0 || index >= files.size()) return;
        Path file = files.get(index);
        switch (which) {
            case 0 -> {
                sub = Sub.SHARE;
                scroll = 0;
            }
            case 1 -> ImageClipboard.copy(file);
            case 2 -> {
                Theme.setWallpaper(file);
                PhoneUI.toast("Wallpaper set");
            }
            default -> {
                if (Util.getMillis() - deleteArmedAt > 3000) {   // tap twice to delete
                    deleteArmedAt = Util.getMillis();
                    PhoneUI.toast("Tap again to delete");
                    return;
                }
                deleteArmedAt = 0;
                try {
                    Files.deleteIfExists(file);
                    String norm = file.toAbsolutePath().normalize().toString();
                    if (Theme.photos().contains(norm)) Theme.removeWallpaper(norm);   // a deleted photo is no wallpaper
                    PhoneUI.toast("Deleted");
                } catch (Exception e) {
                    PhoneUI.toast("Couldn't delete");
                    return;
                }
                scanNow();
                if (files.isEmpty()) sub = Sub.GRID;
                else index = Math.min(index, files.size() - 1);
                resetZoom();
            }
        }
    }

    private static void send(long chatId) {
        if (index < 0 || index >= files.size()) return;
        PhoneUI.toast(EssentialBridge.sharePicture(chatId, files.get(index)) ? "Sending picture..." : "Couldn't send picture");
    }

    private static void share(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H, row = 20;
        c.fill(0, 0, W, H, Theme.bg, 0);
        titleBar(c, "Back", () -> sub = Sub.VIEW, "Send to", Theme.bg, Theme.txt);
        c.fill(0, 30, W, 31, Theme.line, 2);
        List<Chat> chats = EssentialBridge.chats.stream().filter(ch -> ch.id() >= 0).toList();
        if (chats.isEmpty()) {
            String s = "No chats";
            c.text(s, (W - c.width(s)) / 2F, H / 2F, Theme.mut);
            return;
        }
        maxScroll = Math.max(0, chats.size() * row - (H - 33));
        scroll = Math.min(scroll, maxScroll);
        c.clip(31, H);
        float y = 33 - Math.round(scroll);
        for (Chat ch : chats) {
            if (y + row > 31 && y < H) {
                if (PhoneUI.my >= 31 && PhoneUI.hover(0, y, W, y + row)) c.round(2, y, W - 2, y + row - 1, 2, Theme.hover, 1);
                c.face(People.skin(ch.face()), 4, y + 3, 16, 2);
                c.text(PhoneUI.fit(c, ch.title(), W - 28), 24, y + 7, Theme.txt);
                c.fill(24, y + row - 1, W - 3, y + row, Theme.line, 1);
                c.hit(0, y, W, y + row, p -> {
                    send(ch.id());
                    sub = Sub.VIEW;
                });
            }
            y += row;
        }
        c.noClip();
        PhoneUI.scrollbar(c, 31, H, scroll, maxScroll, v -> scroll = v);
    }

}
