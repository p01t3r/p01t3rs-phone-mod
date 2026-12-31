package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Pictures for the phone (your screenshots, pictures in chats), loaded one at a time off the main thread,
 * scaled down, and turned into textures. Least recently used ones are freed past a limit.
 */
final class Images {
    record Tex(Identifier id, int w, int h, Platform.Dyn dyn) {
    }

    /** Longest side in pixels: gallery thumbnails, pictures in chats, the full screen viewer, and zoomed in. */
    static final int THUMB = 192, CHAT = 384, VIEW = 1024, ZOOMED = 2048;
    /** Total pixels kept as textures (about 128 MB); least recently used pictures are freed past this. */
    private static final long PIXEL_BUDGET = 32_000_000L;
    private static final int MAX_BYTES = 64 << 20;            // 64 MB file
    private static final long MAX_PIXELS = 70_000_000L;       // 8K screenshots (33 million) and big phone photos fit
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "p01t3rphone images");
        t.setDaemon(true);
        // the game's class loader, so image readers shipped by other mods (e.g. WebP) can be found
        t.setContextClassLoader(Images.class.getClassLoader());
        return t;
    });
    private static boolean scanned;
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10)).build();
    private static final Map<String, Tex> loaded = new LinkedHashMap<>(16, 0.75F, true);
    private static final Set<String> pending = new HashSet<>(), failed = new HashSet<>();
    private static int next;

    private Images() {
    }

    interface Source {
        BufferedImage read() throws Exception;
    }

    /** The texture for {@code key}, or null while it loads (or if it failed). Starts loading on first ask. */
    static Tex get(String key, Source source, int maxSize) {
        Tex t = loaded.get(key);
        if (t != null || failed.contains(key) || !pending.add(key)) return t;
        LOADER.execute(() -> {
            NativeImage img = null;
            try {
                if (!scanned) {
                    scanned = true;
                    ImageIO.scanForPlugins();
                }
                BufferedImage b = source.read();
                if (b == null) throw new IllegalStateException("unsupported image");
                img = toNative(b, maxSize);
            } catch (Throwable e) {
                Phone.LOG.warn("Couldn't load picture {}: {}", key, e.toString());
            }
            NativeImage done = img;
            Minecraft.getInstance().execute(() -> {
                pending.remove(key);
                if (done == null) {
                    failed.add(key);
                    return;
                }
                Identifier id = Identifier.fromNamespaceAndPath(Phone.ID, "pic/" + (next++));
                Platform.Dyn dyn = Platform.P.dynamic(id, "p01t3rphone picture", done, Platform.Filter.DEFAULT);
                loaded.put(key, new Tex(id, done.getWidth(), done.getHeight(), dyn));
                trim();
            });
        });
        return null;
    }

    static boolean failed(String key) {
        return failed.contains(key);
    }

    /** Reads a picture, or refuses one so big it could use up the game's memory (anyone can send you one). */
    static BufferedImage decode(InputStream in) throws java.io.IOException {
        byte[] data = in.readNBytes(MAX_BYTES + 1);
        if (data.length > MAX_BYTES) throw new java.io.IOException("picture file too big");
        try (var stream = ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return null;
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);   // from its first few bytes, before unpacking it
                if (pixels > MAX_PIXELS) throw new java.io.IOException("picture too big: " + reader.getWidth(0) + " x " + reader.getHeight(0));
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    static Tex file(Path path, int maxSize) {
        return get("f" + maxSize + ":" + path, () -> {
            try (InputStream in = Files.newInputStream(path)) {
                return decode(in);
            }
        }, maxSize);
    }

    static Tex remote(String mediaId, int maxSize) {
        return get("m" + maxSize + ":" + mediaId, () -> {
            String url = EssentialBridge.mediaUrl(mediaId);
            if (url == null) throw new IllegalStateException("no media address");
            HttpResponse<InputStream> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                            .header("User-Agent", "p01t3rphone (Minecraft mod)").GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                if (r.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + r.statusCode() + " for " + url);
                BufferedImage img = decode(in);
                if (img == null) throw new IllegalStateException("unreadable image format from " + url);
                return img;
            }
        }, maxSize);
    }

    /** Keep a picture from a chat: downloaded whole and written to your screenshots folder (so it's in Photos). */
    static void saveRemote(String mediaId) {
        PhoneUI.toast("Saving...");
        LOADER.execute(() -> {
            java.nio.file.Path out = null;
            try {
                String url = EssentialBridge.mediaUrl(mediaId);
                if (url == null) throw new IllegalStateException("no media address");
                HttpResponse<InputStream> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                                .header("User-Agent", "p01t3rphone (Minecraft mod)").GET().build(),
                        HttpResponse.BodyHandlers.ofInputStream());
                BufferedImage img;
                try (InputStream in = r.body()) {
                    if (r.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + r.statusCode());
                    img = decode(in);
                }
                if (img == null) throw new IllegalStateException("unreadable image");
                Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
                Files.createDirectories(dir);
                String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"));
                out = dir.resolve(stamp + "_chat.png");
                for (int i = 2; Files.exists(out); i++) out = dir.resolve(stamp + "_chat_" + i + ".png");
                ImageIO.write(img, "png", out.toFile());
            } catch (Throwable e) {   // out of memory too
                Phone.LOG.warn("Couldn't save chat picture {}: {}", mediaId, e.toString());
                out = null;
            }
            boolean ok = out != null;
            Minecraft.getInstance().execute(() -> PhoneUI.toast(ok ? "Saved to Photos" : "Couldn't save"));
        });
    }

    private static NativeImage toNative(BufferedImage b, int maxSize) {
        int sw = b.getWidth(), sh = b.getHeight();
        float k = Math.min(1F, maxSize / (float) Math.max(sw, sh));
        int w = Math.max(1, Math.round(sw * k)), h = Math.max(1, Math.round(sh * k));
        NativeImage out = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                // box filter over the source pixels this one covers
                int x0 = x * sw / w, x1 = Math.max(x0 + 1, (x + 1) * sw / w), y0 = y * sh / h, y1 = Math.max(y0 + 1, (y + 1) * sh / h);
                long a = 0, r = 0, g = 0, bl = 0;
                int n = 0;
                for (int yy = y0; yy < y1; yy += Math.max(1, (y1 - y0) / 4)) {
                    for (int xx = x0; xx < x1; xx += Math.max(1, (x1 - x0) / 4)) {
                        int p = b.getRGB(xx, yy);
                        a += p >>> 24;
                        r += (p >> 16) & 255;
                        g += (p >> 8) & 255;
                        bl += p & 255;
                        n++;
                    }
                }
                int ar = (int) (r / n), ag = (int) (g / n), ab = (int) (bl / n);
                // the game's shadow colour for white text (3F3F3F): resource packs that restyle shadows recolour it
                // in the text shader, which draws the phone too, and turned that shade white in photos
                if (Math.min(ar, Math.min(ag, ab)) >= 62 && Math.max(ar, Math.max(ag, ab)) <= 64) ar = ag = ab = ar + ag + ab < 189 ? 61 : 65;
                out.setPixel(x, y, (int) (a / n) << 24 | ar << 16 | ag << 8 | ab);
            }
        }
        return out;
    }

    private static void trim() {
        long total = 0;
        for (Tex t : loaded.values()) total += (long) t.w() * t.h();
        while (loaded.size() > 1 && total > PIXEL_BUDGET) {
            var it = loaded.entrySet().iterator();
            Map.Entry<String, Tex> oldest = it.next();
            it.remove();
            total -= (long) oldest.getValue().w() * oldest.getValue().h();
            Platform.P.release(oldest.getValue().id(), oldest.getValue().dyn());
        }
    }

    /** Forget failures so a later visit tries again (e.g. after reconnecting). */
    static void retryFailed() {
        failed.clear();
    }
}
