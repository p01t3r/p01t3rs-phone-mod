package dev.p01t3rphone;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

/**
 * The Camera's live view: each frame, just before the hands are drawn, the game's picture so far (the world, no
 * hands, no HUD) is copied into this texture, and the phone shows its middle square.
 */
public final class CameraPreview extends AbstractTexture {
    static final Identifier ID = Identifier.fromNamespaceAndPath("p01t3rphone", "camera_preview");
    private static CameraPreview instance;
    static boolean ready;
    static int width, height;
    private TextureTarget target;

    private CameraPreview() {
    }

    /** Called from the hand render hook while the Camera is open. */
    public static void copy(RenderTarget main) {
        if (main == null || main.getColorTexture() == null) return;
        try {
            if (instance == null) {
                instance = new CameraPreview();
                Minecraft.getInstance().getTextureManager().register(ID, instance);
            }
            instance.copyFrom(main);
        } catch (Throwable t) {
            ready = false;
            Phone.LOG.warn("Camera preview failed: {}", t.toString());
        }
    }

    private void copyFrom(RenderTarget main) {
        if (target == null || target.width != main.width || target.height != main.height) {
            if (target != null) target.destroyBuffers();
            target = new TextureTarget("p01t3rphone camera", main.width, main.height, main.getColorTexture().getFormat(), null);
            texture = target.getColorTexture();
            textureView = target.getColorTextureView();
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
        target.copyColorFrom(main);
        width = main.width;
        height = main.height;
        ready = true;
    }

    @Override
    public void close() {
        if (target != null) target.destroyBuffers();   // the texture belongs to the target: free it once, there
        target = null;
        texture = null;
        textureView = null;
        ready = false;
        if (instance == this) instance = null;
    }
}
