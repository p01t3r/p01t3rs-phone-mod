package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import dev.p01t3rphone.mixin.HudAccessor;
import java.io.File;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Util;

/**
 * Camera: square photos of what's in front of you. The game screen shows the square that will be kept; pressing
 * the shutter hides the phone and the HUD for a moment, grabs the frame, keeps the middle square and saves it
 * with your screenshots (so it shows up in Photos).
 */
public final class CameraApp {
    private static int phase;              // 0 idle, 1 hidden (waiting for a clean frame), 2 grab now
    private static int wait;               // ticks left in phase 1
    private static boolean hudWasHidden;
    private static long flashAt;
    private static Path last;              // newest photo taken with the camera
    private static boolean selfie;         // selfie camera chosen
    private static boolean forcedView;     // we switched the game to the front view for a selfie photo
    private static net.minecraft.client.CameraType viewBefore = net.minecraft.client.CameraType.FIRST_PERSON;

    /** Selfie mode is showing: Camera open in your hands, unlocked, selfie chosen. */
    static boolean selfieActive() {
        return selfie && Phone.held() && PhoneUI.page == PhoneUI.Page.CAMERA && !LockScreen.locked;
    }

    static void setSelfie(boolean on) {
        if (selfie == on) return;
        selfie = on;
        PhoneUI.clickSound();
    }

    /**
     * Selfie photos are taken from the phone's spot (see CameraMixin): the view switches there just for the shot,
     * while the phone and HUD are hidden, then straight back.
     */
    private static void restoreView(Minecraft mc) {
        if (!forcedView) return;
        forcedView = false;
        if (mc.options.getCameraType() == net.minecraft.client.CameraType.THIRD_PERSON_FRONT) mc.options.setCameraType(viewBefore);
    }

    private CameraApp() {
    }

    /** While true the phone (and HUD) stay out of the shot. */
    // zoom (the back camera): where it's going, and where it is now (eased towards it)
    private static float zoomTarget = 1, zoomNow = 1;
    private static long zoomShownAt;
    private static final float[] ZOOMS = {1, 2, 5, 10, 15};

    /** How far the world is zoomed in for the camera right now (1 = not at all). */
    public static float zoom() {
        // also while a photo is being taken (the phone's hidden then, but the photo should be zoomed like the preview)
        boolean on = !selfie && PhoneUI.page == PhoneUI.Page.CAMERA && (HeldRender.visible() || capturing()) && !LockScreen.locked
                && (capturing() || Util.getMillis() - zoomShownAt < 500);
        return on ? zoomNow : 1;
    }

    /** The selfie phone slid by dragging the picture: -1..1 each way (right and up are positive). */
    public static float selfiePanX, selfiePanY;
    private static long panTapAt;

    /** The selfie stick, in blocks out: 1 is the phone in your hand. */
    private static float stickTarget = 1, stickNow = 1;
    private static long stickAt;
    private static final float[] STICKS = {1, 2, 3, 4};

    /** For the selfie camera: how far out the phone is (eased towards where it's set). */
    public static float stick() {
        long now = Util.getMillis();
        float dt = stickAt == 0 ? 0 : Math.min(0.1F, (now - stickAt) / 1000F);
        stickAt = now;
        stickNow += (stickTarget - stickNow) * Math.min(1, dt * 8);
        if (Math.abs(stickNow - stickTarget) < 0.005F) stickNow = stickTarget;
        return stickNow;
    }

    static void scroll(double amount) {
        if (selfie) {   // scroll up: closer, down: further out
            stickTarget = Math.max(1, Math.min(4, stickTarget - (float) amount * 0.25F));
            return;
        }
        zoomTarget = Math.max(1, Math.min(15, zoomTarget * (float) Math.pow(1.18, amount)));
    }

    static boolean capturing() {
        return phase != 0;
    }

    static void shutter() {
        if (phase != 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (selfieActive()) {   // a selfie: exactly the picture on the phone (mirrored as shown), no view change
            if (!SelfiePreview.capture(CameraApp::save)) PhoneUI.toast("Couldn't take a photo");
            flashAt = Util.getMillis();
            Sfx.play("ui.button.click", 1.6F, 0.6F);
            return;
        }
        HudAccessor hud = (HudAccessor) mc.gui.hud;
        hudWasHidden = hud.p01t3rphone$hidden();
        hud.p01t3rphone$setHidden(true);
        phase = 1;
        wait = 40;   // ticks: give up if no frames get drawn (the window minimised)
        frames = 0;
    }

    private static int frames;   // whole frames drawn since the phone and HUD were hidden

    /**
     * After each frame. The photo is taken once two whole frames have been drawn without the phone: counting game
     * ticks instead let it grab a frame from before (with the phone in hand) when the game ran below 20 fps, as
     * several ticks then run before one frame.
     */
    public static void frameDone() {
        if (phase == 1 && ++frames >= 2) grab();
    }

    /** Client tick: only a fallback, if frames stop coming. */
    static void tick() {
        if (phase == 1 && --wait <= 0) grab();
    }

    private static void grab() {
        phase = 0;
        Minecraft mc = Minecraft.getInstance();
        try {
            Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), CameraApp::save);
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't take a photo: {}", t.toString());
            PhoneUI.toast("Couldn't take a photo");
        }
        ((HudAccessor) mc.gui.hud).p01t3rphone$setHidden(hudWasHidden);
        restoreView(mc);
        flashAt = Util.getMillis();
        Sfx.play("ui.button.click", 1.6F, 0.6F);
    }

    /** Keep the middle square and write it next to the game's screenshots. */
    private static void save(NativeImage image) {
        int w = image.getWidth(), h = image.getHeight(), s = Math.min(w, h);
        NativeImage square = new NativeImage(s, s, false);
        image.copyRect(square, (w - s) / 2, (h - s) / 2, 0, 0, s, s, false, false);
        image.close();
        File dir = new File(Minecraft.getInstance().gameDirectory, Screenshot.SCREENSHOT_DIR);
        dir.mkdirs();
        String base = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"));
        File file = new File(dir, base + "_square.png");
        for (int i = 1; file.exists(); i++) file = new File(dir, base + "_square_" + i + ".png");
        File out = file;
        Util.ioPool().execute(() -> {
            try (square) {
                square.writeToFile(out);
                Minecraft.getInstance().execute(() -> {
                    last = out.toPath();
                    PhoneUI.toast("Photo saved");
                });
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't save a photo: {}", e.toString());
                Minecraft.getInstance().execute(() -> PhoneUI.toast("Couldn't save the photo"));
            }
        });
    }

    static void reset() {
        selfie = false;
        zoomTarget = zoomNow = 1;
        restoreView(Minecraft.getInstance());
        if (phase != 0) {
            phase = 0;
            ((HudAccessor) Minecraft.getInstance().gui.hud).p01t3rphone$setHidden(hudWasHidden);
        }
    }

    // ------------------------------------------------------------------ phone screen

    /** The live views' tint: a touch less green, so no plain grey comes out as the text shadow colour (see Images.toNative). */
    private static final int VIEW = 0xFFFFF7FF;

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, 0xFF000000, 0);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        c.text(PhoneUI.bold("Camera"), 6, 17, 0xFFFFFFFF, 1);   // an app: the home button leaves it
        // live view: the middle square of what's in front of you (the part the photo keeps). Upright it's on top
        // with the buttons below; sideways it's on the left with the buttons on the right.
        boolean land = W > H;
        int s = land ? Math.min(H - 35, W - 90) : Math.min(W - 8, H - 86);
        float sx = land ? 4 : Math.round((W - s) / 2F), sy = 32;
        float ax0 = land ? sx + s + 4 : 0, ay0 = land ? 31 : sy + s, ax1 = W;   // where the buttons go
        if (selfie && SelfiePreview.ready) {   // you, flipped like a mirror
            c.gradient(sx, sy, sx + s, sy + s, 0xFF5B6475, 0xFF23262E, 1);
            c.exact(true);
            c.image(SelfiePreview.ID, sx, sy, sx + s, sy + s, 1, 1, 0, 0, VIEW, 2);   // stored upside down; u flipped for the mirror
            c.exact(false);
            // drag the picture to slide the phone a little (double-click puts it back in the middle)
            float perPx = 2F / s;
            c.gesture(sx, sy, sx + s, sy + s, new Canvas.Gesture() {
                float x0, y0, px0, py0;

                @Override
                public void press(float[] p) {
                    x0 = p[0];
                    y0 = p[1];
                    px0 = selfiePanX;
                    py0 = selfiePanY;
                    long now = Util.getMillis();
                    if (now - panTapAt < 350) selfiePanX = selfiePanY = px0 = py0 = 0;
                    panTapAt = now;
                }

                @Override
                public void move(float[] p) {
                    selfiePanX = Math.max(-1, Math.min(1, px0 + (p[0] - x0) * perPx));
                    selfiePanY = Math.max(-1, Math.min(1, py0 + (p[1] - y0) * perPx));
                }

                @Override
                public void release(float[] p) {
                }
            });
        } else if (selfie) {
            c.gradient(sx, sy, sx + s, sy + s, 0xFF5B6475, 0xFF23262E, 1);
        } else if (BackCameraView.needed()) {   // a shader pack is on: the phone's own drawing of the view
            if (BackCameraView.ready) {
                c.exact(true);
                c.image(BackCameraView.ID, sx, sy, sx + s, sy + s, 0, 1, 1, 0, VIEW, 1);   // stored upside down: flip
                c.exact(false);
            }
        } else if (CameraPreview.ready && CameraPreview.width > 0 && CameraPreview.height > 0) {
            float w = CameraPreview.width, h = CameraPreview.height, side = Math.min(w, h);
            float u0 = (w - side) / 2 / w, u1 = 1 - u0, vTop = 1 - (h - side) / 2 / h, vBottom = 1 - vTop;
            c.exact(true);   // a live picture, not pixel art
            c.image(CameraPreview.ID, sx, sy, sx + s, sy + s, u0, vTop, u1, vBottom, VIEW, 1);   // stored upside down: flip
            c.exact(false);
        } else {
            java.util.List<String> lines = PhoneUI.wrap("Frame the square on your screen", s - 10);
            for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), Math.round(sx + (s - c.width(lines.get(i))) / 2F), Math.round(sy + s / 2F - 4 - (lines.size() - 1) * 5 + i * 10), 0xFF9C9CA4);
        }
        corners(c, sx, sy, s, 0xFFFFFFFF);
        if (!selfie) zoomButtons(c, sx, sy, s);
        else stickButtons(c, sx, sy, s);
        float acx = (ax0 + ax1) / 2;
        // which camera: tap a word or the flip button
        String sw = "Selfie", bw = "Back";
        float ly = ay0 + 4, gap = 8, total = c.width(sw) + gap + c.width(bw), lx = Math.round(acx - total / 2F);
        c.text(sw, lx, ly, selfie ? Theme.accent : 0xFF9C9CA4);
        c.text(bw, lx + c.width(sw) + gap, ly, selfie ? 0xFF9C9CA4 : Theme.accent);
        c.hit(lx - 3, ly - 3, lx + c.width(sw) + gap / 2, ly + 11, p -> setSelfie(true));
        c.hit(lx + c.width(sw) + gap / 2, ly - 3, lx + total + 3, ly + 11, p -> setSelfie(false));
        // shutter (take_photo, twice size), flip on its right, the last photo on its left
        int d = 32;
        float bx = Math.round(acx - d / 2F), by = land ? Math.round((ly + 12 + H) / 2F - d / 2F) : H - d - 6;
        boolean hot = PhoneUI.hover(bx, by, bx + d, by + d);
        c.tinted(Tex.TAKE_PHOTO, bx, by, d, d, hot ? 0xFFD8D8DE : 0xFFFFFFFF, 2);
        c.hit(bx - 2, by - 2, bx + d + 2, by + d + 2, p -> shutter());
        int fd = 16;
        float fx = Math.round(bx + d + Math.min(12, (ax1 - bx - d - fd) / 2)), fy = by + (d - fd) / 2F;
        boolean fh = PhoneUI.hover(fx, fy, fx + fd, fy + fd);
        c.tinted(Tex.FLIP_CAMERA, fx, fy, fd, fd, fh ? 0xFFD8D8DE : 0xFFFFFFFF, 2);
        if (selfie) c.outline(fx - 1, fy - 1, fx + fd + 1, fy + fd + 1, Theme.accent, 3);   // selfie camera on
        c.hit(fx - 2, fy - 2, fx + fd + 2, fy + fd + 2, p -> setSelfie(!selfie));
        // last photo: tap to see it in Photos
        if (last != null) {
            Images.Tex t = Images.file(last, Images.THUMB);
            float tx = Math.round(bx - Math.min(12, (bx - ax0 - 16) / 2) - 16), ty = by + (d - 16) / 2F;
            if (t != null) c.image(t.id(), tx, ty, tx + 16, ty + 16, 0, 0, 1, 1, 2);
            else c.round(tx, ty, tx + 16, ty + 16, 2, 0xFF3A3A40, 2);
            c.hit(tx - 2, ty - 2, tx + 18, ty + 18, p -> {
                PhoneUI.open(PhoneUI.Page.PHOTOS);
                PhotosApp.viewNewest();
            });
        }
        long since = Util.getMillis() - flashAt;
        if (since < 250) {   // shutter flash, over the words too
            Canvas o = c.overlay(0.8F);
            o.fill(0, 0, W, H, (Math.round(255 * (1 - since / 250F)) << 24) | 0xFFFFFF, 0);
            o.flush();
        }
    }

    /** 1x 2x 5x 10x 15x along the bottom of the view (the scroll wheel zooms in between); the nearest shows the zoom. */
    /** The selfie stick: Arm (in your hand), then 2, 3 and 4 blocks out; the one picked shows the exact length. */
    private static void stickButtons(Canvas c, float sx, float sy, int s) {
        int nearest = 0;
        for (int i = 1; i < STICKS.length; i++) if (Math.abs(STICKS[i] - stickTarget) < Math.abs(STICKS[nearest] - stickTarget)) nearest = i;
        String[] labels = new String[STICKS.length];
        float[] widths = new float[STICKS.length];
        float d = 11, gap = 3, total = -gap;
        for (int i = 0; i < STICKS.length; i++) {
            float v = i == nearest ? Math.round(stickTarget * 10) / 10F : STICKS[i];
            labels[i] = v <= 1.001F ? "Arm" : (v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v)) + (i == nearest ? "m" : "");
            widths[i] = Math.max(d, c.width(labels[i]) + 4);
            total += widths[i] + gap;
        }
        float x = Math.round(sx + (s - total) / 2), y = Math.round(sy + s - d - 4);
        c.round(x - 3, y - 2, x + total + 3, y + d + 2, 2, 0x66000000, 3);
        float bx = x;
        for (int i = 0; i < STICKS.length; i++) {
            float bw = widths[i];
            boolean on = i == nearest, hot = PhoneUI.hover(bx - 1, y - 1, bx + bw + 1, y + d + 1);
            c.round(bx, y, bx + bw, y + d, 2, on ? 0xCC1D1D21 : hot ? 0x88444448 : 0x00000000, 4);
            c.text(labels[i], Math.round(bx + (bw - c.width(labels[i])) / 2F), Math.round(y + 2), on ? 0xFFFED83D : 0xFFFFFFFF);
            float target = STICKS[i];
            c.hit(bx - 1, y - 1, bx + bw + 1, y + d + 1, p -> stickTarget = target);
            bx += bw + gap;
        }
    }

    private static void zoomButtons(Canvas c, float sx, float sy, int s) {
        long now = Util.getMillis();
        float dt = zoomShownAt == 0 ? 0 : Math.min(0.1F, (now - zoomShownAt) / 1000F);
        zoomShownAt = now;
        // ease in log space, so 1x to 10x feels even
        zoomNow = (float) Math.exp(Math.log(zoomNow) + (Math.log(zoomTarget) - Math.log(zoomNow)) * Math.min(1, dt * 10));
        if (Math.abs(zoomNow - zoomTarget) < 0.005F) zoomNow = zoomTarget;
        int nearest = 0;
        for (int i = 1; i < ZOOMS.length; i++) if (Math.abs(Math.log(ZOOMS[i] / zoomTarget)) < Math.abs(Math.log(ZOOMS[nearest] / zoomTarget))) nearest = i;
        // each button fits its label (the highlighted one says the exact zoom, e.g. "12.5x")
        String[] labels = new String[ZOOMS.length];
        float[] widths = new float[ZOOMS.length];
        float d = 11, gap = 3, total = -gap;
        for (int i = 0; i < ZOOMS.length; i++) {
            float z = i == nearest ? Math.round(zoomTarget * 10) / 10F : ZOOMS[i];
            labels[i] = (z == Math.floor(z) ? String.valueOf((int) z) : String.valueOf(z)) + (i == nearest ? "x" : "");
            widths[i] = Math.max(d, c.width(labels[i]) + 4);
            total += widths[i] + gap;
        }
        float x = Math.round(sx + (s - total) / 2), y = Math.round(sy + s - d - 4);
        c.round(x - 3, y - 2, x + total + 3, y + d + 2, 2, 0x66000000, 3);
        float bx = x;
        for (int i = 0; i < ZOOMS.length; i++) {
            float bw = widths[i];
            boolean on = i == nearest, hot = PhoneUI.hover(bx - 1, y - 1, bx + bw + 1, y + d + 1);
            c.round(bx, y, bx + bw, y + d, 2, on ? 0xCC1D1D21 : hot ? 0x88444448 : 0x00000000, 4);
            c.text(labels[i], Math.round(bx + (bw - c.width(labels[i])) / 2F), Math.round(y + 2), on ? 0xFFFED83D : 0xFFFFFFFF);
            float target = ZOOMS[i];
            c.hit(bx - 1, y - 1, bx + bw + 1, y + d + 1, p -> zoomTarget = target);
            bx += bw + gap;
        }
    }

    private static void corners(Canvas c, float x, float y, int s, int color) {
        int l = Math.max(4, s / 6);
        c.fill(x, y, x + l, y + 1, color, 3);
        c.fill(x, y, x + 1, y + l, color, 3);
        c.fill(x + s - l, y, x + s, y + 1, color, 3);
        c.fill(x + s - 1, y, x + s, y + l, color, 3);
        c.fill(x, y + s - 1, x + l, y + s, color, 3);
        c.fill(x, y + s - l, x + 1, y + s, color, 3);
        c.fill(x + s - l, y + s - 1, x + s, y + s, color, 3);
        c.fill(x + s - 1, y + s - l, x + s, y + s, color, 3);
    }
}
