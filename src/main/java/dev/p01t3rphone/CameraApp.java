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
final class CameraApp {
    private static int phase;              // 0 idle, 1 hidden (waiting for a clean frame), 2 grab now
    private static boolean hudWasHidden;
    private static long flashAt;
    private static Path last;              // newest photo taken with the camera

    private CameraApp() {
    }

    /** While true the phone (and HUD) stay out of the shot. */
    static boolean capturing() {
        return phase != 0;
    }

    static void shutter() {
        if (phase != 0) return;
        Minecraft mc = Minecraft.getInstance();
        HudAccessor hud = (HudAccessor) mc.gui.hud;
        hudWasHidden = hud.p01t3rphone$hidden();
        hud.p01t3rphone$setHidden(true);
        phase = 1;
    }

    /** Client tick: one tick for clean frames to be drawn, then grab. */
    static void tick() {
        if (phase == 1) {
            phase = 2;
            return;
        }
        if (phase != 2) return;
        phase = 0;
        Minecraft mc = Minecraft.getInstance();
        try {
            Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), CameraApp::save);
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't take a photo: {}", t.toString());
            PhoneUI.toast("Couldn't take a photo");
        }
        ((HudAccessor) mc.gui.hud).p01t3rphone$setHidden(hudWasHidden);
        flashAt = Util.getMillis();
        mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.6F, 0.6F));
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
        if (phase != 0) {
            phase = 0;
            ((HudAccessor) Minecraft.getInstance().gui.hud).p01t3rphone$setHidden(hudWasHidden);
        }
    }

    // ------------------------------------------------------------------ phone screen

    static void draw(Canvas c) {
        int W = PhoneUI.W, H = PhoneUI.H;
        c.fill(0, 0, W, H, 0xFF000000, 0);
        PhoneUI.statusBar(c, 0xFFFFFFFF);
        c.text(PhoneUI.bold("Camera"), 6, 17, 0xFFFFFFFF, 1);   // an app: the home button leaves it
        // live view: the middle square of what's in front of you (the part the photo keeps)
        int s = Math.min(W - 8, H - 76);
        float sx = Math.round((W - s) / 2F), sy = 32;
        if (CameraPreview.ready && CameraPreview.width > 0 && CameraPreview.height > 0) {
            float w = CameraPreview.width, h = CameraPreview.height, side = Math.min(w, h);
            float u0 = (w - side) / 2 / w, u1 = 1 - u0, vTop = 1 - (h - side) / 2 / h, vBottom = 1 - vTop;
            c.exact(true);   // a live picture, not pixel art
            c.image(CameraPreview.ID, sx, sy, sx + s, sy + s, u0, vTop, u1, vBottom, 1);   // stored upside down: flip
            c.exact(false);
        } else {
            java.util.List<String> lines = PhoneUI.wrap("Frame the square on your screen", s - 10);
            for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), Math.round((W - c.width(lines.get(i))) / 2F), Math.round(sy + s / 2F - 4 - (lines.size() - 1) * 5 + i * 10), 0xFF9C9CA4);
        }
        corners(c, sx, sy, s, 0xFFFFFFFF);
        // shutter: white ring, white middle
        int d = 22;
        float bx = Math.round((W - d) / 2F), by = H - d - 10;
        boolean hot = PhoneUI.hover(bx, by, bx + d, by + d);
        c.circle(bx, by, d, 0xFFFFFFFF, 2);
        c.circle(bx + 2, by + 2, d - 4, 0xFF000000, 3);
        c.circle(bx + 3, by + 3, d - 6, hot ? 0xFFD8D8DE : 0xFFFFFFFF, 4);
        c.hit(bx - 2, by - 2, bx + d + 2, by + d + 2, p -> shutter());
        // last photo: tap to see it in Photos
        if (last != null) {
            Images.Tex t = Images.file(last, Images.THUMB);
            float tx = 10, ty = by + 3;
            if (t != null) c.image(t.id(), tx, ty, tx + 16, ty + 16, 0, 0, 1, 1, 2);
            else c.round(tx, ty, tx + 16, ty + 16, 2, 0xFF3A3A40, 2);
            c.hit(tx - 2, ty - 2, tx + 18, ty + 18, p -> {
                PhoneUI.open(PhoneUI.Page.PHOTOS);
                PhotosApp.viewNewest();
            });
        }
        long since = Util.getMillis() - flashAt;
        if (since < 250) c.fill(0, 0, W, H, (Math.round(255 * (1 - since / 250F)) << 24) | 0xFFFFFF, 9);   // shutter flash
    }

    private static void corners(Canvas c, float x, float y, int s, int color) {
        int l = Math.max(4, s / 6);
        c.fill(x, y, x + l, y + 1, color, 2);
        c.fill(x, y, x + 1, y + l, color, 2);
        c.fill(x + s - l, y, x + s, y + 1, color, 2);
        c.fill(x + s - 1, y, x + s, y + l, color, 2);
        c.fill(x, y + s - 1, x + l, y + s, color, 2);
        c.fill(x, y + s - l, x + 1, y + s, color, 2);
        c.fill(x + s - l, y + s - 1, x + s, y + s, color, 2);
        c.fill(x + s - 1, y + s - l, x + s, y + s, color, 2);
    }

    /** On the game screen while the Camera is open: corner marks around the middle square that the photo keeps. */
    static void viewfinder(GuiGraphicsExtractor g) {
        if (!Phone.held() || PhoneUI.page != PhoneUI.Page.CAMERA || LockScreen.locked || capturing()) return;
        int w = g.guiWidth(), h = g.guiHeight(), s = Math.min(w, h) - 2;
        int x = (w - s) / 2, y = (h - s) / 2, l = Math.max(8, s / 10), col = 0xCCFFFFFF;
        g.fill(x, y, x + l, y + 1, col);
        g.fill(x, y, x + 1, y + l, col);
        g.fill(x + s - l, y, x + s, y + 1, col);
        g.fill(x + s - 1, y, x + s, y + l, col);
        g.fill(x, y + s - 1, x + l, y + s, col);
        g.fill(x, y + s - l, x + 1, y + s, col);
        g.fill(x + s - l, y + s - 1, x + s, y + s, col);
        g.fill(x + s - 1, y + s - l, x + s, y + s, col);
    }
}
