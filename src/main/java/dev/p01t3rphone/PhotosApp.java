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
    private static List<Path> files = List.of();
    private static long scannedAt;
    private static int index = -1;
    private static String remoteId;          // viewing a picture from a chat instead of a file
    private static long pickFor = -1;        // opened from a chat's photo button: Send goes straight there
    private static boolean pickWallpaper;    // opened from Settings' + : tapping a photo makes it a wallpaper
    private static float scroll, maxScroll;
    private static float zoom = 1, panX, panY;   // full-screen viewer: scroll to zoom, drag to move around

    private PhotosApp() {
    }

    /** Open the gallery; {@code chatId >= 0} means picking a picture to send to that chat. */
    static void open(long chatId) {
        fromCamera = false;
        pickWallpaper = false;
        sub = Sub.GRID;
        pickFor = chatId;
        remoteId = null;
        index = -1;
        scroll = 0;
        scan();
    }

    /** Opened from the wallpaper settings: pick a photo to add as a wallpaper. */
    static void pickWallpaper() {
        PhoneUI.open(PhoneUI.Page.PHOTOS);
        pickWallpaper = true;
    }

    /** Straight to the newest screenshot (the photo just taken). */
    static void viewNewest() {
        open(-1);
        fromCamera = true;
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

    static boolean viewingRemote() {
        return remoteId != null;
    }

    private static void scan() {
        scannedAt = Util.getMillis();
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
        if (!Files.isDirectory(dir)) {
            files = List.of();
            return;
        }
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> list = new ArrayList<>(s.filter(p -> {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return Files.isRegularFile(p) && (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg"));
            }).toList());
            list.sort(Comparator.comparingLong(PhotosApp::modified).reversed());
            files = List.copyOf(list.subList(0, Math.min(90, list.size())));
        } catch (Exception e) {
            files = List.of();
        }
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
        else titleBar(c, null, null, "Photos", Theme.bg, Theme.txt);
        c.fill(0, 30, W, 31, Theme.line, 2);
        if (files.isEmpty()) {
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
        Images.Tex t;
        // full size picture; zoomed in a lot, a sharper copy loads (the normal one shows until it's ready)
        int res = zoom > 2.5F ? Images.ZOOMED : Images.VIEW;
        if (remote) {
            t = Images.remote(remoteId, res);
            if (t == null && res != Images.VIEW) t = Images.remote(remoteId, Images.VIEW);
        } else if (index >= 0 && index < files.size()) {
            t = Images.file(files.get(index), res);
            if (t == null && res != Images.VIEW) t = Images.file(files.get(index), Images.VIEW);
        }
        else {
            sub = Sub.GRID;
            return;
        }
        float top = 32, bottom = remote ? H - 4 : H - 22;
        if (t == null) {
            boolean failed = remote ? Images.failed("m" + Images.VIEW + ":" + remoteId) : Images.failed("f" + Images.VIEW + ":" + files.get(index));
            String s = failed ? "Couldn't load picture" : "Loading...";
            c.text(s, (W - c.width(s)) / 2F, (top + bottom) / 2F - 4, 0xFF8C8C94);
        } else {
            float bw = W - 4, bh = bottom - top;
            float k = Math.min(bw / t.w(), bh / t.h()) * zoom;
            float w = t.w() * k, h = t.h() * k;
            // don't let it slide off: keep the picture covering the view where it's big enough
            float maxX = Math.max(0, (w - bw) / 2), maxY = Math.max(0, (h - bh) / 2);
            panX = Math.max(-maxX, Math.min(maxX, panX));
            panY = Math.max(-maxY, Math.min(maxY, panY));
            float x0 = (W - w) / 2 + panX, y0 = top + (bh - h) / 2 + panY;
            // crop to the view box (the canvas only clips vertically, so cut the texture coordinates sideways)
            float vx0 = 2, vx1 = W - 2;
            float ix0 = Math.max(x0, vx0), ix1 = Math.min(x0 + w, vx1);
            if (ix1 > ix0) {
                c.clip(top, bottom);
                c.exact(true);   // photos pan smoothly; they aren't pixel art
                c.image(t.id(), ix0, y0, ix1, y0 + h, (ix0 - x0) / w, 0, (ix1 - x0) / w, 1, 1);
                c.exact(false);
                c.noClip();
            }
            // drag to move around a zoomed picture
            c.gesture(0, top, W, bottom, new Canvas.Gesture() {
                float lx, ly;

                @Override
                public void press(float[] p) {
                    lx = p[0];
                    ly = p[1];
                }

                @Override
                public void move(float[] p) {
                    panX += p[0] - lx;
                    panY += p[1] - ly;
                    lx = p[0];
                    ly = p[1];
                }
            });
            if (zoom > 1.01F) {
                String z = Math.round(zoom * 10) / 10F + "x";
                c.text(z, W - 4 - c.width(z), 34, 0xFF8C8C94);
            }
        }
        if (!remote) {
            String label = pickFor >= 0 ? "Send" : "Share";
            boolean wall = pickFor < 0;   // picking a photo for a chat: just Send
            String wl = "Wallpaper";
            float b1 = c.width(label) + 12, b2 = wall ? c.width(wl) + 12 : 0, gap = wall ? 4 : 0;
            float x0 = Math.round((W - b1 - gap - b2) / 2), y0 = H - 18;
            boolean hot = PhoneUI.hover(x0, y0, x0 + b1, y0 + 13);
            c.round(x0, y0, x0 + b1, y0 + 13, 2, hot ? Theme.dark(Theme.accent) : Theme.accent, 2);
            c.text(label, x0 + 6, y0 + 3, 0xFFFFFFFF);
            c.hit(x0, y0, x0 + b1, y0 + 13, p -> {
                if (pickFor >= 0) {
                    send(pickFor);
                    PhoneUI.open(PhoneUI.Page.CHAT);
                } else {
                    sub = Sub.SHARE;
                    scroll = 0;
                }
            });
            if (wall) {
                float wx = x0 + b1 + gap;
                boolean wh = PhoneUI.hover(wx, y0, wx + b2, y0 + 13);
                c.round(wx, y0, wx + b2, y0 + 13, 2, wh ? 0xFF4A4A50 : 0xFF333336, 2);
                c.text(wl, wx + 6, y0 + 3, 0xFFFFFFFF);
                c.hit(wx, y0, wx + b2, y0 + 13, p -> {
                    if (index < 0 || index >= files.size()) return;
                    Theme.setWallpaper(files.get(index));
                    PhoneUI.toast("Wallpaper set");
                });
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
