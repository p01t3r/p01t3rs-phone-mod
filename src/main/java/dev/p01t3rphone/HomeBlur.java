package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * The home screen out of focus, for behind an open folder: a small picture of it (wallpaper, icons, names as soft
 * lines) put together once when the folder opens, blurred, and stretched over the screen.
 */
final class HomeBlur {
    /** One thing on the home screen: a picture, or a name (no picture; {@code ink} its colour). */
    record Item(Identifier tex, float x, float y, float w, float h, int ink) {
    }

    private static final Identifier ID = Identifier.fromNamespaceAndPath(Phone.ID, "home_blur");
    private static final int RADIUS = 2, PASSES = 3;
    private static final float DIM = 0.72F;
    private static final Map<Identifier, int[][]> art = new HashMap<>();   // a texture's pixels, by row
    private static Platform.Dyn dyn;
    private static int w, h;
    private static boolean ready;

    private HomeBlur() {
    }

    static void clear() {
        ready = false;
        art.clear();   // textures can change (resource packs)
    }

    static boolean ready(int W, int H) {
        return ready && w == W && h == H;
    }

    static void draw(Canvas c, int W, int H, float alpha) {
        c.image(ID, 0, 0, W, H, 0, 0, 1, 1, Math.round(255 * alpha) << 24 | 0xFFFFFF, 0);
    }

    static void make(int W, int H, List<Item> items) {
        float[][] px = new float[3][W * H];
        Theme.Wallpaper wp = Theme.wallpaper();
        for (int y = 0; y < H; y++) {
            int col = Canvas.lerp(wp.top(), wp.bottom(), y / (float) Math.max(1, H - 1));
            for (int x = 0; x < W; x++) put(px, W, H, x, y, col, 1);
        }
        Images.Tex photo = Theme.customWallpaper() ? Theme.wallpaperImage() : null;
        if (photo != null) {
            float[] uv = Theme.wallpaperUV(photo, W, H);
            NativeImage img = photo.dyn().getPixels();
            if (img != null) for (int y = 0; y < H; y++)
                for (int x = 0; x < W; x++) {
                    int sx = (int) ((uv[0] + (uv[2] - uv[0]) * (x + 0.5F) / W) * img.getWidth()), sy = (int) ((uv[1] + (uv[3] - uv[1]) * (y + 0.5F) / H) * img.getHeight());
                    int p = img.getPixel(Math.max(0, Math.min(img.getWidth() - 1, sx)), Math.max(0, Math.min(img.getHeight() - 1, sy)));
                    put(px, W, H, x, y, Canvas.lerp(0xFF000000, p | 0xFF000000, 0.82F), (p >>> 24) / 255F);
                }
        }
        for (Item it : items) {
            int[][] a = it.tex == null ? null : art.computeIfAbsent(it.tex, HomeBlur::read);
            int x0 = Math.round(it.x), y0 = Math.round(it.y), iw = Math.max(1, Math.round(it.w)), ih = Math.max(1, Math.round(it.h));
            for (int y = 0; y < ih; y++)
                for (int x = 0; x < iw; x++) {
                    if (a == null) {
                        if (it.tex == null) put(px, W, H, x0 + x, y0 + y, it.ink, 0.45F);
                        continue;
                    }
                    if (a.length == 0) continue;
                    int p = a[y * a.length / ih][x * a[0].length / iw];
                    put(px, W, H, x0 + x, y0 + y, p, (p >>> 24) / 255F);
                }
        }
        for (int ch = 0; ch < 3; ch++)
            for (int i = 0; i < PASSES; i++) {
                px[ch] = blur(px[ch], W, H, 1, W);
                px[ch] = blur(px[ch], H, W, W, 1);
            }
        if (dyn == null || w != W || h != H) {
            if (dyn != null) Platform.P.release(ID, dyn);
            dyn = Platform.P.dynamic(ID, "p01t3rphone home blur", new NativeImage(W, H, false), Platform.Filter.LINEAR);
            w = W;
            h = H;
        }
        NativeImage out = dyn.getPixels();
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                out.setPixel(x, y, 0xFF000000 | Math.round(px[0][i] * DIM) << 16 | Math.round(px[1][i] * DIM) << 8 | Math.round(px[2][i] * DIM));
            }
        dyn.upload();
        ready = true;
    }

    private static void put(float[][] px, int W, int H, int x, int y, int col, float a) {
        if (x < 0 || y < 0 || x >= W || y >= H || a <= 0) return;
        int i = y * W + x;
        px[0][i] += (((col >> 16) & 255) - px[0][i]) * a;
        px[1][i] += (((col >> 8) & 255) - px[1][i]) * a;
        px[2][i] += ((col & 255) - px[2][i]) * a;
    }

    /** A box blur along lines of {@code n} pixels {@code step} apart, {@code lines} of them {@code next} apart. */
    private static float[] blur(float[] in, int n, int lines, int step, int next) {
        float[] out = new float[in.length];
        for (int l = 0; l < lines; l++)
            for (int i = 0; i < n; i++) {
                float s = 0;
                for (int k = -RADIUS; k <= RADIUS; k++) s += in[l * next + Math.max(0, Math.min(n - 1, i + k)) * step];
                out[l * next + i * step] = s / (2 * RADIUS + 1);
            }
        return out;
    }

    private static int[][] read(Identifier id) {
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(id); NativeImage n = NativeImage.read(in)) {
            int s = Math.min(n.getWidth(), n.getHeight());   // an animated one: its first frame
            int[][] a = new int[s][n.getWidth()];
            for (int y = 0; y < s; y++) for (int x = 0; x < n.getWidth(); x++) a[y][x] = n.getPixel(x, y);
            return a;
        } catch (Exception e) {
            return new int[0][];
        }
    }
}
