package dev.p01t3rphone;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.resources.Identifier;

/**
 * The Camera's live view: each frame, just before the hands are drawn, the game's picture so far (the world, no
 * hands, no HUD) is copied into this texture, and the phone shows its middle square.
 */
public final class CameraPreview {
    static final Identifier ID = Identifier.fromNamespaceAndPath("p01t3rphone", "camera_preview");
    static boolean ready;
    static int width, height;
    private static TextureTarget target;
    /**
     * The copy comes out pure black (some rendering mods draw the world somewhere else first): the Camera uses the
     * phone's own drawing of the view instead (as with shader packs) for the rest of the game.
     */
    public static volatile boolean black;
    private static long checkAt;
    private static int blackChecks;
    private static boolean checking;

    private CameraPreview() {
    }

    /** Called from the hand render hook while the Camera is open. */
    public static void copy(RenderTarget main) {
        if (main == null || main.getColorTexture() == null) return;
        try {
            if (target == null || target.width != main.width || target.height != main.height) {
                if (target != null) target.destroyBuffers();
                target = new TextureTarget("p01t3rphone camera", main.width, main.height, main.getColorTexture().getFormat(), null);
                Platform.P.external(ID, target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            }
            target.copyColorFrom(main);
            width = main.width;
            height = main.height;
            if (!ready) checkAt = net.minecraft.util.Util.getMillis() + 500;
            ready = true;
            checkBlack();
        } catch (Throwable t) {
            ready = false;
            Phone.LOG.warn("Camera preview failed: {}", t.toString());
        }
    }

    /** Every few seconds while the Camera is open: is the copy all black? (8 x 8 spots, every one exactly 0, twice running.) */
    private static void checkBlack() {
        long now = net.minecraft.util.Util.getMillis();
        if (checking || black || now < checkAt || target == null) return;
        checkAt = now + 3000;
        checking = true;
        try {
            var tex = target.getColorTexture();
            int w = target.width, h = target.height, bs = tex.getFormat().blockSize();
            var buffer = RenderSystem.getDevice().createBuffer(() -> "p01t3rphone camera check", 9, (long) w * h * bs);
            Platform.P.readBack(tex, buffer, () -> {
                boolean allBlack = true;
                try (var read = buffer.map(true, false)) {
                    for (int j = 0; j < 8 && allBlack; j++)
                        for (int i = 0; i < 8; i++) {
                            int x = (i * 2 + 1) * w / 16, y = (j * 2 + 1) * h / 16;
                            if ((read.data().getInt((x + y * w) * bs) & 0x00FFFFFF) != 0) {
                                allBlack = false;
                                break;
                            }
                        }
                } catch (Throwable t) {
                    allBlack = false;
                } finally {
                    buffer.close();
                    checking = false;
                }
                blackChecks = allBlack ? blackChecks + 1 : 0;
                if (blackChecks >= 2) {
                    black = true;
                    Phone.LOG.info("Camera: the game's picture copies as black here; using the phone's own view instead");
                }
            });
        } catch (Throwable t) {
            checking = false;
        }
    }
}
