package dev.p01t3rphone;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/** The phone's Settings app, laid out like a real phone's: grouped rows, switches, sliders and sub-pages. */
final class SettingsApp {
    enum Sub { ROOT, DISPLAY, WALLPAPER, NOTIFICATIONS, FRIENDS, GENERAL, CONTROLS, ABOUT, SCREEN_TIME, SOUND, POSITION }

    private static final int ROW = 16, TOP = 31;
    private static float cardTop, cardBottom;   // the card being filled, so row highlights can round off at its corners

    private static Sub sub = Sub.ROOT;
    private static float scroll, maxScroll;

    private SettingsApp() {
    }

    static void reset() {
        Phone.rebinding = null;
        editing = null;
        sub = Sub.ROOT;
        scroll = 0;
    }

    /** Straight to the Wallpaper page. */
    static void closeEditor() {
        editing = null;
    }

    static void openWallpaper() {
        PhoneUI.open(PhoneUI.Page.SETTINGS);
        go(Sub.WALLPAPER);
    }

    private static void go(Sub s) {
        Phone.rebinding = null;
        sub = s;
        scroll = 0;
    }

    static boolean back() {
        switch (sub) {
            case ROOT -> {
                return false;
            }
            case SOUND, POSITION -> go(Sub.NOTIFICATIONS);
            default -> go(Sub.ROOT);
        }
        return true;
    }

    static void scroll(double amount) {
        if (editing != null) {   // the editor: scroll zooms
            editZoom = Math.max(1, Math.min(4, editZoom * (float) Math.pow(1.1, amount)));
            return;
        }
        scroll = Math.max(0, Math.min(maxScroll, scroll - (float) amount * 11));
    }

    // ------------------------------------------------------------------ wallpaper editor

    private static String editing;                  // the wallpaper picture being moved, or null
    private static float editZoom = 1, editX = 0.5F, editY = 0.5F;

    private static void edit(String path) {
        float[] cr = Theme.crop(path);
        editing = path;
        editZoom = cr[0];
        editX = cr[1];
        editY = cr[2];
    }

    /** Drag to move the picture, scroll (or - / +) to zoom; Done keeps it, Cancel doesn't, Remove takes it off the list. */
    private static void editor(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, 0xFF000000, -1);
        Images.Tex t = Theme.photo(editing);
        float[] crop = {editZoom, editX, editY};
        if (t != null) {
            float[] uv = Theme.cropUV(t, W, H, crop);
            editX = (uv[0] + uv[2]) / 2;   // kept inside the picture
            editY = (uv[1] + uv[3]) / 2;
            Theme.drawPlaced(c, t, 0, 0, W, H, crop, 0xFFD0D0D0, 0);
            final float ku = uv[2] - uv[0], kv = uv[3] - uv[1];
            c.gesture(0, 28, W, H - 32, new Canvas.Gesture() {
                float lx, ly;

                @Override
                public void press(float[] p) {
                    lx = p[0];
                    ly = p[1];
                }

                @Override
                public void move(float[] p) {
                    editX -= (p[0] - lx) / W * ku;   // the picture follows the mouse
                    editY -= (p[1] - ly) / H * kv;
                    lx = p[0];
                    ly = p[1];
                }
            });
        } else {
            String m = Images.failed("f" + Images.VIEW + ":" + java.nio.file.Path.of(editing)) ? "Picture missing" : "Loading...";
            c.text(m, Math.round((W - c.width(m)) / 2F), H / 2F - 4, 0xFFB4B4BA);
        }
        // top: Cancel, title, Done
        c.fill(0, 0, W, 28, 0xB0000000, 1);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        c.text("Cancel", 5, 16, 0xFFFFFFFF);
        c.hit(0, 12, c.width("Cancel") + 8, 28, p -> editing = null);
        String done = "Done";
        float dx = W - 5 - c.width(done);
        c.text(done, dx, 16, Theme.accent);
        c.hit(dx - 4, 12, W, 28, p -> {
            Theme.setCrop(editing, editZoom, editX, editY);
            editing = null;
        });
        String title = "Move";
        c.text(PhoneUI.bold(title), Math.round((W - c.width(title)) / 2F), 16, 0xFFFFFFFF, 1);
        // bottom: the hint, then zoom out, reset, zoom in, remove
        c.fill(0, H - 32, W, H, 0xB0000000, 1);
        String hint = PhoneUI.fit(c, "Drag to move, scroll to zoom", W - 8);
        c.text(hint, Math.round((W - c.width(hint)) / 2F), H - 29, 0xFFB4B4BA);
        String[] labels = {"-", "Reset", "+", "Remove"};
        float bw = (W - 8 - 3 * 3) / 4F, by = H - 17;
        for (int i = 0; i < 4; i++) {
            float bx = 4 + i * (bw + 3);
            boolean hot = PhoneUI.hover(bx, by, bx + bw, by + 13);
            c.round(bx, by, bx + bw, by + 13, 2, hot ? 0xFF4A4A50 : 0xFF333336, 2);
            String l = PhoneUI.fit(c, labels[i], bw - 2);
            c.text(l, Math.round(bx + (bw - c.width(l)) / 2F), by + 3, i == 3 ? 0xFFE0333F : 0xFFFFFFFF);
            final int idx = i;
            c.hit(bx, by, bx + bw, by + 13, p -> {
                switch (idx) {
                    case 0 -> editZoom = Math.max(1, editZoom / 1.25F);
                    case 1 -> {
                        editZoom = 1;
                        editX = 0.5F;
                        editY = 0.5F;
                    }
                    case 2 -> editZoom = Math.min(4, editZoom * 1.25F);
                    default -> {
                        Theme.removeWallpaper(editing);
                        editing = null;
                        PhoneUI.toast("Wallpaper removed");
                    }
                }
            });
        }
    }

    // ------------------------------------------------------------------ page

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        if (editing != null) {   // moving a wallpaper picture: the whole screen is the preview
            editor(c);
            return;
        }
        c.fill(0, 0, W, H, Theme.grouped, 0);
        PhoneUI.statusBar(c, Theme.txt);
        String title = switch (sub) {
            case ROOT -> "Settings";
            case DISPLAY -> "Display";
            case WALLPAPER -> "Wallpaper";
            case NOTIFICATIONS -> "Notifications";
            case FRIENDS -> "Friends";
            case GENERAL -> "General";
            case CONTROLS -> "Controls";
            case ABOUT -> "About";
            case SCREEN_TIME -> "Screen Time";
            case SOUND -> "Sound";
            case POSITION -> "Position";
        };
        if (sub == Sub.ROOT) {
            c.text(PhoneUI.bold(title), 6, 17, Theme.txt, 1);
        } else {
            String backTo = null;
            PhoneUI.backButton(c, backTo, SettingsApp::back);
            float tw = c.width(title) + 1;
            float room = W - 2 * (backTo == null ? 16 : 14 + c.width(backTo));
            if (tw <= room) c.text(PhoneUI.bold(title), (W - tw) / 2F, 18, Theme.txt, 1);
        }
        c.fill(0, 30, W, 31, Theme.line, 1);

        c.clip(TOP, H - 2);
        float y = TOP + 6 - scroll;
        switch (sub) {
            case ROOT -> y = root(c, y);
            case DISPLAY -> y = display(c, y);
            case WALLPAPER -> y = wallpaper(c, y);
            case NOTIFICATIONS -> y = notifications(c, y);
            case FRIENDS -> y = friends(c, y);
            case GENERAL -> y = general(c, y);
            case CONTROLS -> y = controls(c, y);
            case ABOUT -> y = about(c, y);
            case SCREEN_TIME -> y = screenTime(c, y);
            case SOUND -> y = sound(c, y);
            case POSITION -> y = position(c, y);
        }
        c.noClip();
        maxScroll = Math.max(0, y + scroll - (H - 4));
        scroll = Math.min(scroll, maxScroll);
        PhoneUI.scrollbar(c, TOP, H - 2, scroll, maxScroll, v -> scroll = v);
    }

    // ------------------------------------------------------------------ pages

    private static float root(Canvas c, float y) {
        int W = PhoneUI.W;
        // account card at the top, like the profile row on a real phone
        Minecraft mc = Minecraft.getInstance();
        float h = 26;
        card(c, y, h);
        c.face(People.skin(mc.getUser().getProfileId()), 9, y + 5, 16, 3);
        c.text(PhoneUI.fit(c, mc.getUser().getName(), W - 40), 30, y + 5, Theme.txt);
        String sub2 = EssentialBridge.status == EssentialBridge.Status.READY ? "Essential" : "Essential offline";
        c.text(PhoneUI.fit(c, sub2, W - 40), 30, y + 15, Theme.mut);
        y += h + 8;

        card(c, y, ROW * 2);
        y = nav(c, y, Icon.GENERAL, "General", null, () -> go(Sub.GENERAL), true);
        y = nav(c, y, Icon.ABOUT, "About", null, () -> go(Sub.ABOUT), false);
        y += 8;
        card(c, y, ROW * 3);
        y = nav(c, y, Icon.DISPLAY, "Display", null, () -> go(Sub.DISPLAY), true);
        y = nav(c, y, Icon.WALLPAPER, "Wallpaper", null, () -> go(Sub.WALLPAPER), true);
        y = nav(c, y, Icon.CONTROLS, "Controls", null, () -> go(Sub.CONTROLS), false);
        y += 8;
        card(c, y, ROW * 2);
        y = nav(c, y, Icon.NOTIFICATIONS, "Notifications", null, () -> go(Sub.NOTIFICATIONS), true);
        y = nav(c, y, Icon.FRIENDS, "Friends", null, () -> go(Sub.FRIENDS), false);
        y += 8;
        card(c, y, ROW);
        ScreenTime.Day today = ScreenTime.day(java.time.LocalDate.now(java.time.ZoneOffset.UTC));
        y = nav(c, y, Icon.SCREEN_TIME, "Screen Time", ScreenTime.format(today == null ? 0 : today.total), () -> go(Sub.SCREEN_TIME), false);
        return y + 6;
    }

    /** Screen time: today by real-world hour, the last 7 days, and today's apps. */
    private static float screenTime(Canvas c, float y) {
        int W = PhoneUI.W;
        java.time.LocalDate now = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        ScreenTime.Day today = ScreenTime.day(now);
        long total = today == null ? 0 : today.total;

        y = header(c, y, "TODAY");
        float h = 22 + 40 + 14;
        card(c, y, h);
        c.text(PhoneUI.bold(ScreenTime.format(total)), 9, y + 5, Theme.txt, 1);
        String date = now.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH));
        c.text(date, W - 9 - c.width(date), y + 5, Theme.mut);
        // each hour of the day (real time), up to a full hour high
        float cx0 = 9, cx1 = W - 9, cy1 = y + 22 + 40, bw = (cx1 - cx0) / 24F;
        long max = 1;
        if (today != null) for (long v : today.hours) max = Math.max(max, v);
        max = Math.max(max, 15 * 60_000L);   // a few minutes shouldn't fill the chart
        int nowHour = java.time.LocalTime.now(java.time.ZoneOffset.UTC).getHour();
        c.fill(cx0, cy1, cx1, cy1 + 1, Theme.line, 3);
        for (int i = 0; i < 24; i++) {
            long v = today == null ? 0 : today.hours[i];
            if (v <= 0) continue;
            float bh = Math.max(1, Math.round(38F * v / max));
            float x0 = Math.round(cx0 + i * bw), x1 = Math.max(x0 + 1, Math.round(cx0 + (i + 1) * bw) - 1);
            c.fill(x0, cy1 - bh, x1, cy1, i == nowHour ? Theme.accent : Canvas.lerp(Theme.accent, Theme.section, 0.4F), 3);
        }
        int shift = Math.floorDiv(java.time.OffsetDateTime.now().getOffset().getTotalSeconds(), 3600);   // the hours it says are yours
        for (int i = 0; i < 24; i += 6) c.text(String.valueOf(Math.floorMod(i + shift, 24)), Math.round(cx0 + i * bw), cy1 + 3, Theme.fnt);
        y += h + 8;

        // the last seven days
        y = header(c, y, "LAST 7 DAYS");
        h = 50 + 14;
        card(c, y, h);
        long[] week = new long[7];
        long wmax = 1, sum = 0;
        for (int i = 0; i < 7; i++) {
            ScreenTime.Day d = ScreenTime.day(now.minusDays(6 - i));
            week[i] = d == null ? 0 : d.total;
            wmax = Math.max(wmax, week[i]);
            sum += week[i];
        }
        String avg = "Daily average " + ScreenTime.format(sum / 7);
        c.text(PhoneUI.fit(c, avg, W - 18), 9, y + 4, Theme.mut);
        float dy1 = y + 14 + 36, dw = (W - 18) / 7F;
        c.fill(9, dy1, W - 9, dy1 + 1, Theme.line, 3);
        for (int i = 0; i < 7; i++) {
            float x0 = Math.round(9 + i * dw + dw * 0.2F), x1 = Math.round(9 + (i + 1) * dw - dw * 0.2F);
            if (week[i] > 0) {
                float bh = Math.max(1, Math.round(34F * week[i] / wmax));
                c.fill(x0, dy1 - bh, x1, dy1, i == 6 ? Theme.accent : Canvas.lerp(Theme.accent, Theme.section, 0.4F), 3);
            }
            String letter = now.minusDays(6 - i).getDayOfWeek().getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.ENGLISH);
            c.text(letter, Math.round((x0 + x1) / 2F - c.width(letter) / 2F), dy1 + 3, i == 6 ? Theme.txt : Theme.fnt);
        }
        y += h + 8;

        // every minute, ever
        y = header(c, y, "ALL TIME");
        ScreenTime.Day all = ScreenTime.allTime();
        card(c, y, ROW + 6);
        c.text(PhoneUI.bold(ScreenTime.formatLong(all.total)), 9, y + 5, Theme.txt, 1);
        String since = "since " + java.time.LocalDate.parse(all.since).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH));
        since = PhoneUI.fit(c, since, W - 22 - c.width(ScreenTime.formatLong(all.total)) - 4);
        c.text(since, W - 9 - c.width(since), y + 5, Theme.mut);
        y += ROW + 6 + 8;

        // today's apps, most used first
        y = header(c, y, "MOST USED");
        java.util.List<java.util.Map.Entry<String, Long>> apps = new java.util.ArrayList<>(today == null ? java.util.List.of() : today.apps.entrySet());
        apps.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        if (apps.isEmpty()) {
            card(c, y, ROW);
            c.text("Nothing yet today", 9, y + 4, Theme.mut);
            return y + ROW + 6;
        }
        int row = 20;
        card(c, y, row * apps.size());
        long top = Math.max(1, apps.get(0).getValue());
        for (int i = 0; i < apps.size(); i++) {
            var e = apps.get(i);
            float ry = y + i * row;
            String v = ScreenTime.format(e.getValue());
            c.text(PhoneUI.fit(c, e.getKey(), W - 22 - c.width(v)), 9, ry + 3, Theme.txt);
            c.text(v, W - 9 - c.width(v), ry + 3, Theme.mut);
            float bw2 = Math.max(1, Math.round((W - 18) * (float) e.getValue() / top));
            c.fill(9, ry + 13, 9 + bw2, ry + 15, Canvas.lerp(Theme.accent, Theme.section, 0.2F), 3);
            if (i < apps.size() - 1) separator(c, ry + row - ROW, 9);
        }
        return y + row * apps.size() + 6;
    }

    private static float display(Canvas c, float y) {
        int W = PhoneUI.W;
        y = header(c, y, "APPEARANCE");
        int pv = 32;   // the 16x16 preview pictures, drawn at twice size
        float h = 5 + pv + 3 + 9 + 9 + 5;
        card(c, y, h);
        float tileW = (W - 8 - 18) / 2F;
        for (int i = 0; i < 2; i++) {
            boolean dark = i == 1;
            float x0 = 4 + 6 + i * (tileW + 6), ty = y + 5;
            float px = Math.round(x0 + (tileW - pv) / 2);
            c.image(dark ? Tex.DARK_MODE : Tex.LIGHT_MODE, px, ty, pv, pv, 2);
            c.tinted(dark ? Tex.DARK_MODE_ACCENT : Tex.LIGHT_MODE_ACCENT, px, ty, pv, pv, Theme.accent, 3);
            String label = dark ? "Dark" : "Light";
            c.text(label, x0 + (tileW - c.width(label)) / 2F, ty + pv + 3, Theme.txt);
            boolean on = PhoneConfig.dark == dark;
            radio(c, Math.round(x0 + tileW / 2F - 4), ty + pv + 13, on);
            c.hit(x0, y, x0 + tileW, y + h, p -> set(() -> PhoneConfig.dark = dark));
        }
        y += h + 2;

        y = accent(c, y + 6) + 2;

        y = header(c, y, "BRIGHTNESS");
        card(c, y, ROW + 2);
        y = slider(c, y, 30, 100, PhoneConfig.brightness, v -> PhoneConfig.brightness = v, true) + 8;

        y = header(c, y, "DISPLAY");
        card(c, y, ROW * 2 + (ROW + 2) * 2);
        y = value(c, y, "Text Size", PhoneConfig.textScale + "%", false);
        y = slider(c, y, 75, 100, PhoneConfig.textScale, v -> PhoneConfig.textScale = Math.round(v / 5F) * 5, false);
        y = value(c, y, "Size in Hand", PhoneConfig.size + "%", false);
        y = slider(c, y, 50, 150, PhoneConfig.size, v -> PhoneConfig.size = Math.round(v / 5F) * 5, false);
        y += 8;

        y = header(c, y, "HOLDING");
        card(c, y, ROW * 2);
        y = toggle(c, y, "Landscape", PhoneConfig.landscape, v -> PhoneConfig.landscape = v, true);
        String[] hands = {"Left", "Both", "Right"};
        rowHighlight(c, y, ROW);
        y = value(c, y, "Hand", hands[Math.max(0, Math.min(2, PhoneConfig.hand))], false);
        c.hit(4, y - ROW, PhoneUI.W - 4, y, p -> set(() -> PhoneConfig.hand = (PhoneConfig.hand + 1) % 3));   // tap to switch
        return y + 6;
    }

    private static float wallpaper(Canvas c, float y) {
        int W = PhoneUI.W;
        Theme.Wallpaper[] all = Theme.WALLPAPERS;
        int cols = 3;
        float gap = 6, pad = 8;
        float tw = (W - 8 - pad * 2 - gap * (cols - 1)) / cols, th = Math.round(tw * 10 / 6F);
        java.util.List<String> photos = Theme.photos();
        int rows = (all.length + photos.size() + 1 + cols - 1) / cols;   // the presets, your pictures, then +
        float h = pad + rows * (th + 14) + 2;
        card(c, y, h);
        for (int i = 0; i < all.length; i++) {
            Theme.Wallpaper wp = all[i];
            float x0 = 4 + pad + (i % cols) * (tw + gap), y0 = y + pad + (i / cols) * (th + 14);
            boolean on = PhoneConfig.wallpaper == i && !Theme.customWallpaper();
            if (on) c.round(x0 - 2, y0 - 2, x0 + tw + 2, y0 + th + 2, 2, Theme.accent, 2);
            c.gradient(x0, y0, x0 + tw, y0 + th, wp.top(), wp.bottom(), 3);
            // little clock on the preview
            int ink = wp.light() ? 0xFF15151A : 0xFFFFFFFF;
            c.fill(x0 + tw / 2 - 3, y0 + 4, x0 + tw / 2 + 3, y0 + 6, ink, 4);
            String name = PhoneUI.fit(c, wp.name(), tw + gap);
            c.text(name, x0 + (tw - c.width(name)) / 2F, y0 + th + 3, on ? Theme.accent : Theme.txt);
            final int idx = i;
            c.hit(x0 - 2, y0 - 2, x0 + tw + 2, y0 + th + 12, p -> set(() -> {
                PhoneConfig.wallpaper = idx;
                PhoneConfig.customWallpaper = false;
            }));
        }
        // your pictures: tap to use, right-click to take off the list
        for (int k = 0; k < photos.size(); k++) {
            String path = photos.get(k);
            int i = all.length + k;
            float x0 = 4 + pad + (i % cols) * (tw + gap), y0 = y + pad + (i / cols) * (th + 14);
            boolean on = Theme.customWallpaper() && path.equals(PhoneConfig.wallpaperFile);
            if (on) c.round(x0 - 2, y0 - 2, x0 + tw + 2, y0 + th + 2, 2, Theme.accent, 2);
            Images.Tex t = Theme.photo(path);
            if (t != null) Theme.drawPlaced(c, t, x0, y0, tw, th, Theme.crop(path), -1, 3);   // as it's placed
            else c.fill(x0, y0, x0 + tw, y0 + th, Theme.card, 3);
            String name = PhoneUI.fit(c, "Photo " + (k + 1), tw + gap);
            c.text(name, x0 + (tw - c.width(name)) / 2F, y0 + th + 3, on ? Theme.accent : Theme.txt);
            c.hit(x0 - 2, y0 - 2, x0 + tw + 2, y0 + th + 12, p -> Theme.useWallpaper(path));
            c.rightClick(x0 - 2, y0 - 2, x0 + tw + 2, y0 + th + 12, () -> edit(path));   // move it, or remove it
        }
        // + : add one from Photos
        int i = all.length + photos.size();
        float x0 = 4 + pad + (i % cols) * (tw + gap), y0 = y + pad + (i / cols) * (th + 14);
        boolean hot = PhoneUI.hover(x0 - 2, y0 - 2, x0 + tw + 2, y0 + th + 12);
        c.round(x0, y0, x0 + tw, y0 + th, 2, hot ? Theme.hover : Theme.card, 3);
        c.tinted(Tex.NEW_NOTE, Math.round(x0 + tw / 2 - 4), Math.round(y0 + th / 2 - 4), 8, 8, Theme.accent, 4);
        String add = PhoneUI.fit(c, "Add", tw + gap);
        c.text(add, x0 + (tw - c.width(add)) / 2F, y0 + th + 3, Theme.accent);
        c.hit(x0 - 2, y0 - 2, x0 + tw + 2, y0 + th + 12, p -> PhotosApp.pickWallpaper());
        return y + h + 6;
    }

    /** Accent colour section of the Display page: the colour swatches. */
    private static float accent(Canvas c, float y) {
        int W = PhoneUI.W;
        y = header(c, y, "ACCENT COLOR");
        Theme.Accent[] all = Theme.ACCENTS;
        int perRow = 5;
        float d = 8, rowH = 14;
        float h = 6 + rowH * ((all.length + perRow - 1) / perRow);
        card(c, y, h);
        float span = (W - 8 - 16 - d) / (perRow - 1);
        for (int i = 0; i < all.length; i++) {
            float cx = Math.round(4 + 8 + (i % perRow) * span), cy = y + 5 + (i / perRow) * rowH;
            c.tinted(Tex.SWATCH_ACCENT, cx, cy, d, d, all[i].color(), 4);
            if (PhoneConfig.accent == i) c.tinted(Tex.ACCENT_SELECT, cx, cy, d, d, Theme.txt, 5);   // ring on the chosen one
            final int idx = i;
            c.hit(cx - 3, cy - 3, cx + d + 3, cy + d + 3, p -> set(() -> PhoneConfig.accent = idx));
        }
        return y + h + 4;
    }

    private static float notifications(Canvas c, float y) {
        card(c, y, ROW * 2);
        y = nav(c, y, null, "Sound", Sfx.noteName(PhoneConfig.notifySound), () -> go(Sub.SOUND), true);
        y = nav(c, y, null, "Position", Banners.Corner.of(PhoneConfig.bannerCorner).label, () -> go(Sub.POSITION), false) + 8;
        card(c, y, ROW * 5);
        y = toggle(c, y, "Banners", PhoneConfig.banners, v -> PhoneConfig.banners = v, true);
        y = toggle(c, y, "Message Dot", PhoneConfig.unreadDot, v -> PhoneConfig.unreadDot = v, true);
        y = toggle(c, y, "Show on HUD", PhoneConfig.hudIcon, v -> PhoneConfig.hudIcon = v, true);
        // the phone icon by names of players with the mod
        y = toggle(c, y, "Nametag Icon", PhoneConfig.iconNametag, v -> PhoneConfig.iconNametag = v, true);
        y = toggle(c, y, "Tab List Icon", PhoneConfig.iconTab, v -> PhoneConfig.iconTab = v, false);
        return y + 6;
    }

    /** Where notifications show on the game screen (with the phone out they always drop from the top of its screen). */
    private static float position(Canvas c, float y) {
        Banners.Corner[] all = Banners.Corner.values();
        card(c, y, ROW * all.length);
        for (int i = 0; i < all.length; i++) {
            Banners.Corner k = all[i];
            y = check(c, y, k.label, k == Banners.Corner.of(PhoneConfig.bannerCorner), () -> set(() -> PhoneConfig.bannerCorner = k.name()), i < all.length - 1);
        }
        return y + 6;
    }

    /** Every note block sound; tapping one plays it and picks it. */
    private static float sound(Canvas c, float y) {
        card(c, y, ROW * Sfx.NOTES.size());
        for (int i = 0; i < Sfx.NOTES.size(); i++) {
            String id = Sfx.NOTES.get(i);
            y = check(c, y, Sfx.noteName(id), id.equals(PhoneConfig.notifySound), () -> {
                set(() -> PhoneConfig.notifySound = id);
                Sfx.play("block.note_block." + id, 1.0F, 0.9F);
            }, i < Sfx.NOTES.size() - 1);
        }
        return y + 6;
    }

    /** Essential's own Friends settings (the same ones as in Essential's settings menu), changed from the phone. */
    private static float friends(Canvas c, float y) {
        if (EssentialBridge.status != EssentialBridge.Status.READY) {
            c.text("Essential isn't available", 9, y + 4, Theme.mut);
            return y + 20;
        }
        Boolean offline = EssentialBridge.pairSetting("appearOffline");
        Object activity = EssentialBridge.plainSetting("sendServerUpdates");
        Object discord = EssentialBridge.plainSetting("discordRichPresence");
        Boolean lastOnline = EssentialBridge.pairSetting("shareProfileLastOnline");
        boolean off = offline != null && offline;

        y = header(c, y, "ACTIVITY");
        int rows = off ? 3 : 4;
        card(c, y, ROW * rows);
        y = essentialToggle(c, y, "Appear Offline", off, v -> EssentialBridge.setPairSetting("appearOffline", v), true);
        if (!off) y = essentialToggle(c, y, "Show Server", Boolean.TRUE.equals(activity), v -> EssentialBridge.setPlainSetting("sendServerUpdates", v), true);
        y = essentialToggle(c, y, "Discord Status", Boolean.TRUE.equals(discord), v -> EssentialBridge.setPlainSetting("discordRichPresence", v), true);
        y = essentialToggle(c, y, "Last Online", lastOnline == null || lastOnline, v -> EssentialBridge.setPairSetting("shareProfileLastOnline", v), false);
        y += 8;

        y = header(c, y, "FRIEND REQUESTS");
        card(c, y, ROW);
        Object privacy = EssentialBridge.plainSetting("friendRequestPrivacy");
        String label = privacy == null ? "?" : switch (String.valueOf(privacy)) {
            case "ANY_ONE" -> "Everyone";
            case "FRIEND_OF_FRIENDS" -> "Friends of Friends";
            case "NO_ONE" -> "Nobody";
            default -> String.valueOf(privacy);
        };
        y = nav(c, y, null, "From", label, () -> {   // tap to go to the next choice
            if (privacy instanceof Enum<?> e) {
                Object[] all = e.getDeclaringClass().getEnumConstants();
                EssentialBridge.setPlainSetting("friendRequestPrivacy", all[(e.ordinal() + 1) % all.length]);
            }
        }, false);
        y += 8;

        y = header(c, y, "CHAT SAFETY");
        card(c, y, ROW);
        Boolean filter = EssentialBridge.pairSetting("chatFilterWithSource");
        y = essentialToggle(c, y, "Chat Filter", filter == null || filter, v -> EssentialBridge.setPairSetting("chatFilterWithSource", v), false);
        return y + 6;
    }

    /** A switch for a setting that Essential keeps (not saved in the phone's own config). */
    private static float essentialToggle(Canvas c, float y, String label, boolean on, Consumer<Boolean> setter, boolean sep) {
        int W = PhoneUI.W;
        float tx0 = W - 7 - 24;
        c.text(PhoneUI.fit(c, label, tx0 - 13), 9, y + 4, Theme.txt);
        c.image(on ? Tex.TOGGLE_ON : Tex.TOGGLE_OFF, tx0, y, 24, 16, 4);
        if (sep) separator(c, y, 9);
        c.hit(4, y, W - 4, y + ROW, p -> setter.accept(!on));
        return y + ROW;
    }

    private static float general(Canvas c, float y) {
        card(c, y, ROW * 4);
        y = toggle(c, y, "24-Hour Time", PhoneConfig.clock24, v -> PhoneConfig.clock24 = v, true);
        y = toggle(c, y, "Hide Crosshair", PhoneConfig.hideCrosshair, v -> PhoneConfig.hideCrosshair = v, true);
        y = toggle(c, y, "Lock Screen", PhoneConfig.lockScreen, v -> PhoneConfig.lockScreen = v, true);
        y = toggle(c, y, "Lite Mode", PhoneConfig.lite, v -> PhoneConfig.lite = v, false);   // for slower computers
        return y + 6;
    }

    /** The phone's keys, changed right here: click one, then press the new key (Esc cancels). */
    private static float controls(Canvas c, float y) {
        card(c, y, ROW * 2 + 2);
        y = value(c, y, "SteadyHold", PhoneConfig.steadyHold + "%", false);
        y = slider(c, y, 0, 100, PhoneConfig.steadyHold, v -> PhoneConfig.steadyHold = v, false) + 8;
        card(c, y, ROW * 6);
        y = keyRow(c, y, "Hold Phone", Phone.holdKey, true);
        y = keyRow(c, y, "Look Around", Phone.lookKey, true);
        y = toggle(c, y, "Toggle Look Around", PhoneConfig.lookToggle, v -> PhoneConfig.lookToggle = v, true);
        y = keyRow(c, y, "Landscape", Phone.landscapeKey, true);
        y = keyRow(c, y, "Switch Hand", Phone.handKey, true);
        y = keyRow(c, y, "Play Mode", Phone.playKey, false);
        return y + 6;
    }

    private static float keyRow(Canvas c, float y, String label, net.minecraft.client.KeyMapping key, boolean sep) {
        int W = PhoneUI.W;
        rowHighlight(c, y, ROW);
        boolean listening = Phone.rebinding == key;
        String v = listening ? "Press a key" : key.getTranslatedKeyMessage().getString();
        v = PhoneUI.fit(c, v, Math.max(0, W - 22 - c.width(label)));
        c.text(PhoneUI.fit(c, label, W - 22 - c.width(v)), 9, y + 4, Theme.txt);
        c.text(v, W - 9 - c.width(v), y + 4, listening ? Theme.accent : Theme.mut);
        if (sep) separator(c, y, 9);
        c.hit(4, y, W - 4, y + ROW, p -> Phone.rebinding = listening ? null : key);
        return y + ROW;
    }

    private static float about(Canvas c, float y) {
        String version = FabricLoader.getInstance().getModContainer(Phone.ID).map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
        List<EssentialBridge.Chat> chats = EssentialBridge.chats;
        long real = chats.stream().filter(ch -> ch.id() >= 0).count();
        card(c, y, ROW * 4);
        y = value(c, y, "Name", "Phone", true);
        y = value(c, y, "Version", version, true);
        y = value(c, y, "Chat", EssentialBridge.status == EssentialBridge.Status.READY ? "Essential" : "Offline", true);
        y = value(c, y, "Chats", String.valueOf(real), false);
        return y + 6;
    }

    // ------------------------------------------------------------------ building blocks

    /** Change a setting from the phone: apply it now and save. */
    private static void set(Runnable change) {
        change.run();
        PhoneUI.settingsChanged();
        PhoneUI.saveIfChanged();
    }

    private static void card(Canvas c, float y, float h) {
        c.round(4, y, PhoneUI.W - 4, y + h, 2, Theme.section, 1);
        cardTop = y;
        cardBottom = y + h;
    }

    /** Hover highlight for a row, keeping the card's rounded corners where the row touches them. */
    private static void rowHighlight(Canvas c, float y, float h) {
        if (!rowHot(y, h)) return;
        c.rowFill(4, y, PhoneUI.W - 4, y + h, Math.abs(y - cardTop) < 0.5F, Math.abs(y + h - cardBottom) < 0.5F, Theme.hover, 2);
    }

    private static float header(Canvas c, float y, String text) {
        c.text(text, 9, y, Theme.mut);
        return y + 10;
    }

    private static void separator(Canvas c, float y, float x0) {
        c.fill(x0, y + ROW - 1, PhoneUI.W - 4, y + ROW, Theme.line, 3);
    }

    private static boolean rowHot(float y, float h) {
        return PhoneUI.my >= TOP && PhoneUI.hover(4, y, PhoneUI.W - 4, y + h);
    }

    private static float nav(Canvas c, float y, Icon icon, String label, String value, Runnable action, boolean sep) {
        int W = PhoneUI.W;
        rowHighlight(c, y, ROW);
        float x = 9;
        if (icon != null) {
            c.image(icon.tex, 9, y + 4, 8, 8, 3);
            x = 22;
        }
        float right = W - 11;
        if (value != null) {
            String v = PhoneUI.fit(c, value, Math.max(0, right - 4 - x - c.width(label)));
            c.text(v, right - 3 - c.width(v), y + 4, Theme.mut);
        }
        c.text(PhoneUI.fit(c, label, right - x - 4), x, y + 4, Theme.txt);
        chevronRight(c, W - 10, y + 5);
        if (sep) separator(c, y, x);
        c.hit(4, y, W - 4, y + ROW, p -> action.run());
        return y + ROW;
    }

    private static float value(Canvas c, float y, String label, String value, boolean sep) {
        int W = PhoneUI.W;
        String v = PhoneUI.fit(c, value, W - 18 - c.width(label) - 4);
        c.text(label, 9, y + 4, Theme.txt);
        c.text(v, W - 9 - c.width(v), y + 4, Theme.mut);
        if (sep) separator(c, y, 9);
        return y + ROW;
    }

    private static float check(Canvas c, float y, String label, boolean on, Runnable action, boolean sep) {
        int W = PhoneUI.W;
        rowHighlight(c, y, ROW);
        c.text(PhoneUI.fit(c, label, W - 30), 9, y + 4, Theme.txt);
        if (on) {   // check mark
            float x = W - 15, cy = y + 7;
            int[][] px = {{0, 2}, {1, 3}, {2, 4}, {3, 3}, {4, 2}, {5, 1}, {6, 0}};
            for (int[] p : px) c.fill(x + p[0], cy + p[1] - 1, x + p[0] + 1, cy + p[1] + 1, Theme.accent, 3);
        }
        if (sep) separator(c, y, 9);
        c.hit(4, y, W - 4, y + ROW, p -> action.run());
        return y + ROW;
    }

    private static float toggle(Canvas c, float y, String label, boolean on, Consumer<Boolean> setter, boolean sep) {
        int W = PhoneUI.W;
        float tx0 = W - 7 - 24;
        c.text(PhoneUI.fit(c, label, tx0 - 13), 9, y + 4, Theme.txt);
        c.image(on ? Tex.TOGGLE_ON : Tex.TOGGLE_OFF, tx0, y, 24, 16, 4);   // 24x16, the switch fills its middle 12 rows
        if (sep) separator(c, y, 9);
        c.hit(4, y, W - 4, y + ROW, p -> set(() -> setter.accept(!on)));
        return y + ROW;
    }

    /** The 8x8 checkbox pictures: filled one in the accent colour when chosen. */
    private static void radio(Canvas c, float x, float y, boolean on) {
        if (on) {
            c.image(Tex.CHECK_FILL, x, y, 8, 8, 3);
            c.tinted(Tex.CHECK_FILL_ACCENT, x, y, 8, 8, Theme.accent, 4);
        } else {
            c.image(Tex.CHECK_EMPTY, x, y, 8, 8, 3);
        }
    }

    /** Slider row: drag anywhere on it. {@code sun} draws the small/big sun ends of a brightness slider. */
    private static float slider(Canvas c, float y, int min, int max, int value, IntConsumer setter, boolean sun) {
        int W = PhoneUI.W;
        float h = ROW + 2;
        float x0 = sun ? 18 : 10, x1 = W - (sun ? 18 : 10), cy = y + h / 2;
        if (sun) {
            c.tinted(Tex.BRIGHTNESS, 6, Math.round(cy - 4), 8, 8, Theme.fnt, 4);
            c.tinted(Tex.BRIGHTNESS, W - 14, Math.round(cy - 4), 8, 8, Theme.mut, 4);
        }
        float f = (value - min) / (float) (max - min);
        float kx = Math.round(x0 + (x1 - x0) * f), ty = Math.round(cy - 2);
        // track: the slider texture's 4 middle rows, ends kept and the middle stretched; filled part in the accent colour
        c.slice(Tex.SLIDER, 8, 8, 0, 2, 8, 6, 1, 0, 1, 0, x0, ty, x1, ty + 4, 1, PhoneConfig.dark ? 0xFF3A3A40 : 0xFFDDDDE2, 2);
        c.slice(Tex.SLIDER, 8, 8, 0, 2, 8, 6, 1, 0, 1, 0, x0, ty, Math.max(x0 + 2, kx), ty + 4, 1, Theme.accent, 3);
        c.image(Tex.SLIDER_BUTTON, kx - 4, Math.round(cy - 4), 8, 8, 5);
        c.drag(4, y, W - 4, y + h, p -> {
            float t = Math.max(0, Math.min(1, (p[0] - x0) / (x1 - x0)));
            int v = Math.round(min + t * (max - min));
            setter.accept(v);
            PhoneUI.settingsChanged();
        });
        return y + h;
    }

    private static void chevronRight(Canvas c, float x, float y) {
        c.tinted(Tex.SMALL_ARROW_RIGHT, x - 3, y - 1, 8, 8, Theme.fnt, 3);   // the arrow's pixels sit in columns 3-5, rows 1-6
    }

    // ------------------------------------------------------------------ icons (10x10 pixel art on a coloured tile)

    /** Row icons (8x8 pictures). */
    enum Icon {
        DISPLAY(Tex.DISPLAY), WALLPAPER(Tex.WALLPAPER), NOTIFICATIONS(Tex.NOTIFICATIONS), FRIENDS(Tex.FRIENDS), GENERAL(Tex.GENERAL), CONTROLS(Tex.CONTROLS), ABOUT(Tex.ABOUT), SCREEN_TIME(Tex.SCREEN_TIME);

        final net.minecraft.resources.Identifier tex;

        Icon(net.minecraft.resources.Identifier tex) {
            this.tex = tex;
        }
    }
}
