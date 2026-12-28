package dev.p01t3rphone;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.HumanoidArm;

/**
 * The few things Minecraft 26.3 and 26.4 do differently (textures, render passes, drawing on the HUD, sounds, text),
 * done the right way for whichever game is running. One version of this is built against each game; the phone
 * picks the matching one when it starts. Everything else in the phone is the same on both.
 */
public interface Platform {
    Platform P = load();

    private static Platform load() {
        String v = FabricLoader.getInstance().getModContainer("minecraft").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("");
        String cls = v.startsWith("26.3") ? "dev.p01t3rphone.v263.Platform263" : "dev.p01t3rphone.v264.Platform264";
        try {
            return (Platform) Class.forName(cls).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("p01t3r's Phone: no support for Minecraft " + v, e);
        }
    }

    static boolean is264() {
        return P.getClass().getName().endsWith("264");
    }

    enum Filter { DEFAULT, NEAREST, LINEAR }

    /** A picture the phone draws into and shows (its pixels, then {@link #upload()} after changing them). */
    interface Dyn {
        NativeImage getPixels();

        void upload();
    }

    /** A new picture registered as {@code id} (taking over {@code image}). */
    Dyn dynamic(Identifier id, String label, NativeImage image, Filter filter);

    /** Frees a picture made with {@link #dynamic}. */
    void release(Identifier id, Dyn tex);

    /** Shows a texture the phone renders itself (the camera views, CraftMine) as {@code id}; call again when it changes. */
    void external(Identifier id, GpuTextureView view, GpuSampler sampler);

    /** A render pass drawing into a colour and a depth texture. */
    RenderPass pass(Supplier<String> label, GpuTextureView color, GpuTextureView depth);

    /** Copies a texture into a buffer, then runs {@code done} once the graphics card has finished. */
    void readBack(GpuTexture texture, GpuBuffer buffer, Runnable done);

    /** A textured rectangle on the HUD (like the game's own blit). */
    void blit(GuiGraphicsExtractor g, Identifier tex, int x, int y, float u, float v, int w, int h, int regionW, int regionH, int texW, int texH);

    /** A sound in the interface (not in the world). */
    void playUi(SoundEvent sound, float pitch, float volume);

    /** The plain text of something formatted. */
    String plain(FormattedText text);

    /** Each piece of a formatted text with its style. */
    void visit(FormattedText text, BiConsumer<Style, String> piece);

    /** The game's own hands holding a map, which the phone draws over: one hand, or both. */
    void mapHands(Object renderer, PoseStack poseStack, SubmitNodeCollector out, int light, boolean oneHand, HumanoidArm arm,
                  float pitch, float lowered, PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state);
}
