package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.util.Util;
import org.joml.Matrix4f;

/**
 * Screenshot of the phone's screen: hold the lock button 1 second. The game's picture is taken with the HUD
 * hidden, and the screen's tilted rectangle in it is straightened out to a flat picture of just the screen.
 */
public final class PhoneShot {
    private static final long HOLD_MS = 1000;
    private static long downAt;   // the lock button held since (0: not held)
    private static int phase, frames, wait;
    private static final Matrix4f drawn = new Matrix4f();   // phone pixels -> clip space, last frame the phone was drawn
    private static long drawnAt;
    private static int drawnW, drawnH;
    private static long flashAt;

    private PhoneShot() {
    }

    /** HUD hidden for the picture (crosshair, hotbar...). */
    public static boolean hideHud() {
        return phase == 1;
    }

    static void lockDown() {
        downAt = Util.getMillis();
    }

    /** Lock button let go: a short press locks. False if it wasn't held. */
    static boolean lockUp() {
        if (downAt == 0) return false;
        boolean quick = Util.getMillis() - downAt < HOLD_MS;
        downAt = 0;
        if (quick && !LockScreen.locked) LockScreen.lock();
        return true;
    }

    /** Each frame the phone is drawn. */
    static void remember(Matrix4f m) {
        drawn.set(m);
        drawnW = PhoneUI.W;
        drawnH = PhoneUI.H;
        drawnAt = System.nanoTime();
        if (downAt != 0 && Util.getMillis() - downAt >= HOLD_MS) {
            downAt = 0;
            if (phase == 0) {
                phase = 1;
                frames = 0;
                wait = 40;
            }
        }
    }

    /** Phone pixels to clip space, if the phone was drawn this frame. */
    static Matrix4f drawnMatrix() {
        return System.nanoTime() - drawnAt < 100_000_000L ? new Matrix4f(drawn) : null;
    }

    public static void frameDone() {
        if (phase == 1 && ++frames >= 2) grab();
    }

    static void tick() {
        if (!Phone.held()) downAt = 0;
        if (phase == 1 && --wait <= 0) grab();
    }

    /** White flash over the screen just after (1 .. 0). */
    static float flash() {
        float t = (Util.getMillis() - flashAt) / 250F;
        return t < 0 || t >= 1 ? 0 : 1 - t;
    }

    private static void grab() {
        phase = 0;
        if (System.nanoTime() - drawnAt > 1_000_000_000L) {   // the phone wasn't on screen
            PhoneUI.toast("Couldn't take a screenshot");
            return;
        }
        Matrix4f m = new Matrix4f(drawn);
        int w = drawnW, h = drawnH;
        try {
            Screenshot.takeScreenshot(Minecraft.getInstance().gameRenderer.mainRenderTarget(),
                    img -> Util.ioPool().execute(() -> save(img, m, w, h)));
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't take a screenshot: {}", t.toString());
            PhoneUI.toast("Couldn't take a screenshot");
            return;
        }
        flashAt = Util.getMillis();
        Sfx.play("ui.button.click", 1.6F, 0.6F);
    }

    /** Phone pixel (u, v) to a pixel of the game's picture. */
    private static float[] project(Matrix4f m, float u, float v, int iw, int ih) {
        float cx = m.m00() * u + m.m10() * v + m.m30();
        float cy = m.m01() * u + m.m11() * v + m.m31();
        float cw = m.m03() * u + m.m13() * v + m.m33();
        if (cw <= 1e-6F) return null;
        return new float[]{(cx / cw + 1) / 2 * iw, (1 - cy / cw) / 2 * ih};
    }

    private static void save(NativeImage img, Matrix4f m, int w, int h) {
        NativeImage out = null;
        try (img) {
            int iw = img.getWidth(), ih = img.getHeight();
            float[] a = project(m, 0, 0, iw, ih), b = project(m, w, 0, iw, ih), d = project(m, 0, h, iw, ih);
            if (a == null || b == null || d == null) throw new IllegalStateException("phone behind the camera");
            // as many pixels as the screen took up in the game's picture
            float k = Math.max((float) Math.hypot(b[0] - a[0], b[1] - a[1]) / w, (float) Math.hypot(d[0] - a[0], d[1] - a[1]) / h);
            k = Math.max(1, Math.min(8, k));
            int ow = Math.round(w * k), oh = Math.round(h * k);
            out = new NativeImage(ow, oh, false);
            for (int y = 0; y < oh; y++)
                for (int x = 0; x < ow; x++) {
                    float[] p = project(m, (x + 0.5F) / k, (y + 0.5F) / k, iw, ih);
                    out.setPixel(x, y, p == null ? 0xFF000000 : sample(img, p[0] - 0.5F, p[1] - 0.5F, iw, ih) | 0xFF000000);
                }
            File dir = new File(Minecraft.getInstance().gameDirectory, Screenshot.SCREENSHOT_DIR);
            dir.mkdirs();
            String base = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"));
            File file = new File(dir, base + "_phone.png");
            for (int i = 1; file.exists(); i++) file = new File(dir, base + "_phone_" + i + ".png");
            out.writeToFile(file);
            Minecraft.getInstance().execute(() -> PhoneUI.toast("Screenshot saved"));
        } catch (Exception e) {
            Phone.LOG.warn("Couldn't save a screenshot: {}", e.toString());
            Minecraft.getInstance().execute(() -> PhoneUI.toast("Couldn't take a screenshot"));
        } finally {
            if (out != null) out.close();
        }
    }

    /** Bilinear: the four nearest pixels, blended. */
    private static int sample(NativeImage img, float x, float y, int iw, int ih) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        int c00 = px(img, x0, y0, iw, ih), c10 = px(img, x0 + 1, y0, iw, ih), c01 = px(img, x0, y0 + 1, iw, ih), c11 = px(img, x0 + 1, y0 + 1, iw, ih);
        int r = 0;
        for (int s = 0; s < 24; s += 8) {
            float top = ((c00 >> s) & 255) * (1 - fx) + ((c10 >> s) & 255) * fx;
            float bot = ((c01 >> s) & 255) * (1 - fx) + ((c11 >> s) & 255) * fx;
            r |= Math.round(top * (1 - fy) + bot * fy) << s;
        }
        return r;
    }

    private static int px(NativeImage img, int x, int y, int iw, int ih) {
        return img.getPixel(Math.max(0, Math.min(iw - 1, x)), Math.max(0, Math.min(ih - 1, y)));
    }
}
