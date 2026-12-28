package dev.p01t3rphone;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import org.lwjgl.PointerBuffer;
import org.lwjgl.sdl.SDLClipboard;
import org.lwjgl.sdl.SDL_ClipboardCleanupCallback;
import org.lwjgl.sdl.SDL_ClipboardDataCallback;
import org.lwjgl.system.MemoryUtil;

/**
 * Copies a picture to the computer's clipboard (paste it into Discord, a document...), through the game window's
 * own clipboard (SDL). Offered as PNG, and as BMP, which is what Windows programs read.
 */
final class ImageClipboard {
    private record Data(ByteBuffer png, ByteBuffer bmp) {
    }

    private static final Map<Long, Data> offered = new HashMap<>();
    private static long next = 1;
    private static SDL_ClipboardDataCallback dataCallback;
    private static SDL_ClipboardCleanupCallback cleanupCallback;

    private ImageClipboard() {
    }

    /** Reads and encodes the picture off the main thread, then puts it on the clipboard. */
    static void copy(Path file) {
        PhoneUI.toast("Copying...");
        Thread t = new Thread(() -> {
            byte[] png = null, bmp = null;
            try {
                BufferedImage img = ImageIO.read(file.toFile());
                if (img != null) {
                    BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = rgb.createGraphics();
                    g.drawImage(img, 0, 0, null);
                    g.dispose();
                    ByteArrayOutputStream a = new ByteArrayOutputStream(), b = new ByteArrayOutputStream();
                    ImageIO.write(rgb, "png", a);
                    ImageIO.write(rgb, "bmp", b);
                    png = a.toByteArray();
                    bmp = b.toByteArray();
                }
            } catch (Exception e) {
                Phone.LOG.warn("Couldn't read {} to copy: {}", file, e.toString());
            }
            if (png != null && net.minecraft.util.Util.getPlatform() == net.minecraft.util.Util.OS.WINDOWS && windows(file)) {
                Minecraft.getInstance().execute(() -> PhoneUI.toast("Copied"));
                return;
            }
            byte[] p = png, m = bmp;
            Minecraft.getInstance().execute(() -> PhoneUI.toast(p != null && set(p, m) ? "Copied" : "Couldn't copy"));
        }, "p01t3rphone copy");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Windows: the game window's clipboard doesn't reliably hand pictures to other programs, so use Windows' own:
     * Java's clipboard when it's available (it is with MCEF installed), otherwise Windows' clipboard through PowerShell.
     */
    private static boolean windows(Path file) {
        try {
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                BufferedImage img = ImageIO.read(file.toFile());
                if (img != null) {
                    java.awt.datatransfer.Transferable t = new java.awt.datatransfer.Transferable() {
                        @Override
                        public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                            return new java.awt.datatransfer.DataFlavor[]{java.awt.datatransfer.DataFlavor.imageFlavor};
                        }

                        @Override
                        public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor f) {
                            return java.awt.datatransfer.DataFlavor.imageFlavor.equals(f);
                        }

                        @Override
                        public Object getTransferData(java.awt.datatransfer.DataFlavor f) {
                            return img;
                        }
                    };
                    java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(t, null);
                    return true;
                }
            }
        } catch (Throwable e) {
            Phone.LOG.warn("Java clipboard didn't take the picture: {}", e.toString());
        }
        try {
            String path = file.toAbsolutePath().toString().replace("'", "''");
            Process pr = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-STA", "-Command",
                    "Add-Type -AssemblyName System.Windows.Forms,System.Drawing; $i=[System.Drawing.Image]::FromFile('" + path + "'); [System.Windows.Forms.Clipboard]::SetImage($i); $i.Dispose()")
                    .redirectErrorStream(true).start();
            pr.getInputStream().readAllBytes();
            return pr.waitFor() == 0;
        } catch (Throwable e) {
            Phone.LOG.warn("Windows clipboard didn't take the picture: {}", e.toString());
            return false;
        }
    }

    /** On the main thread (the window's thread). */
    private static boolean set(byte[] png, byte[] bmp) {
        try {
            if (dataCallback == null) {   // made once and kept: the window calls back into them whenever something pastes
                dataCallback = SDL_ClipboardDataCallback.create((userdata, mimeType, size) -> {
                    Data d = offered.get(userdata);
                    String mime = mimeType == 0 ? "" : MemoryUtil.memUTF8(mimeType);
                    ByteBuffer buf = d == null ? null : mime.equals("image/png") ? d.png : mime.equals("image/bmp") ? d.bmp : null;
                    if (size != 0) MemoryUtil.memPutAddress(size, buf == null ? 0 : buf.remaining());
                    return buf == null ? 0 : MemoryUtil.memAddress(buf);
                });
                cleanupCallback = SDL_ClipboardCleanupCallback.create(userdata -> {   // replaced by something else: free ours
                    Data d = offered.remove(userdata);
                    if (d != null) {
                        MemoryUtil.memFree(d.png);
                        MemoryUtil.memFree(d.bmp);
                    }
                });
            }
            long id = next++;
            ByteBuffer p = MemoryUtil.memAlloc(png.length).put(png).flip();
            ByteBuffer b = MemoryUtil.memAlloc(bmp.length).put(bmp).flip();
            offered.put(id, new Data(p, b));
            ByteBuffer m1 = MemoryUtil.memUTF8("image/png"), m2 = MemoryUtil.memUTF8("image/bmp");
            PointerBuffer mimes = MemoryUtil.memAllocPointer(2).put(m1).put(m2).flip();
            boolean ok;
            try {
                ok = SDLClipboard.SDL_SetClipboardData(dataCallback, cleanupCallback, id, mimes);
            } finally {
                MemoryUtil.memFree(mimes);
                MemoryUtil.memFree(m1);
                MemoryUtil.memFree(m2);
            }
            if (!ok) {
                Data d = offered.remove(id);
                if (d != null) {
                    MemoryUtil.memFree(d.png);
                    MemoryUtil.memFree(d.bmp);
                }
            }
            return ok;
        } catch (Throwable t) {
            Phone.LOG.warn("Couldn't copy the picture: {}", t.toString());
            return false;
        }
    }
}
