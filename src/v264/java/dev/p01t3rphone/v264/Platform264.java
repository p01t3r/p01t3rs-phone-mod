package dev.p01t3rphone.v264;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.p01t3rphone.Platform;
import dev.p01t3rphone.mixin.v264.FirstPersonRendererInvoker;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;

/** Minecraft 26.4: textures are handed to the game through providers, the GUI draws with GuiPipelines. */
public final class Platform264 implements Platform {
    /** A texture handle whose picture can be swapped (what the game draws when it shows the name). */
    private static final class Handle implements TextureHandle {
        volatile GpuTextureView view;
        volatile GpuSampler sampler;

        @Override
        public GpuTextureView textureView() {
            return view;
        }

        @Override
        public GpuSampler sampler() {
            return sampler;
        }
    }

    /** A picture the phone draws: its pixels here, a copy on the graphics card. */
    private static final class Dyn264 implements Platform.Dyn {
        final NativeImage pixels;
        final GpuTexture texture;
        final GpuTextureView view;
        final Handle handle = new Handle();

        Dyn264(String label, NativeImage image, Filter filter) {
            pixels = image;
            GpuDevice device = RenderSystem.getDevice();
            texture = device.createTexture(() -> label, 5, GpuFormat.RGBA8_UNORM, image.getWidth(), image.getHeight(), 1, 1);
            view = device.createTextureView(texture);
            handle.view = view;
            handle.sampler = filter == Filter.DEFAULT ? RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST)
                    : RenderSystem.getSamplerCache().getClampToEdge(filter == Filter.NEAREST ? FilterMode.NEAREST : FilterMode.LINEAR);
            upload();
        }

        @Override
        public NativeImage getPixels() {
            return pixels;
        }

        @Override
        public void upload() {
            pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture);
        }

        void close() {
            view.close();
            texture.close();
            pixels.close();
        }
    }

    private final Map<Identifier, Handle> external = new HashMap<>();

    private static void register(Identifier id, Handle h) {
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(h, (i, dir) -> {
        }));
    }

    @Override
    public Dyn dynamic(Identifier id, String label, NativeImage image, Filter filter) {
        Dyn264 t = new Dyn264(label, image, filter);
        register(id, t.handle);
        return t;
    }

    @Override
    public void release(Identifier id, Dyn tex) {
        Minecraft.getInstance().getTextureManager().release(id);   // the provider doesn't free it: we do
        if (tex instanceof Dyn264 d) d.close();
    }

    @Override
    public void external(Identifier id, GpuTextureView view, GpuSampler sampler) {
        Handle h = external.get(id);
        if (h == null) {
            h = new Handle();
            external.put(id, h);
            h.view = view;
            h.sampler = sampler;
            register(id, h);
        }
        h.view = view;
        h.sampler = sampler;
    }

    @Override
    public RenderPass pass(Supplier<String> label, GpuTextureView color, GpuTextureView depth) {
        return RenderSystem.getDevice().createCommandEncoder().createRenderPass(label, RenderPassLayouts.COLOR_DEPTH, color, new GpuTextureView[]{depth});
    }

    @Override
    public void readBack(GpuTexture texture, GpuBuffer buffer, Runnable done) {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, 0);
        RenderSystem.queueFencedTask(done);
    }

    @Override
    public void blit(GuiGraphicsExtractor g, Identifier tex, int x, int y, float u, float v, int w, int h, int regionW, int regionH, int texW, int texH) {
        g.blit(GuiPipeline.TEXTURED, tex, x, y, u, v, w, h, regionW, regionH, texW, texH);
    }

    @Override
    public void playUi(SoundEvent sound, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(sound), pitch, volume));
    }

    @Override
    public String plain(FormattedText text) {
        StringBuilder b = new StringBuilder();
        visit(text, (s, t) -> b.append(t));
        return b.toString();
    }

    @Override
    public void visit(FormattedText text, BiConsumer<Style, String> piece) {
        text.visitUnbounded((style, s) -> {
            piece.accept(style, s);
            return Optional.empty();
        }, Style.EMPTY);
    }

    @Override
    public void mapHands(Object renderer, PoseStack poseStack, SubmitNodeCollector out, int light, boolean oneHand, HumanoidArm arm,
                         float pitch, float lowered, PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state) {
        FirstPersonRendererInvoker r = (FirstPersonRendererInvoker) renderer;
        if (oneHand) {
            InteractionHand hand = arm == playerState.avatarRenderState.mainArm ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            r.p01t3rphone$submitOneHandedMap(poseStack, out, light, lowered, hand, arm, 0.0F, playerState, state);
        } else r.p01t3rphone$submitTwoHandedMap(poseStack, out, light, pitch, lowered, 0.0F, playerState, state);
    }
}
