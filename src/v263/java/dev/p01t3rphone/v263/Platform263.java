package dev.p01t3rphone.v263;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.p01t3rphone.Platform;
import dev.p01t3rphone.mixin.v263.FirstPersonRendererInvoker;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

/** Minecraft 26.3. */
public final class Platform263 implements Platform {
    private static final class Dyn263 extends DynamicTexture implements Platform.Dyn {
        Dyn263(String label, NativeImage image, Filter filter) {
            super(() -> label, image);
            if (filter != Filter.DEFAULT)
                sampler = RenderSystem.getSamplerCache().getClampToEdge(filter == Filter.NEAREST ? FilterMode.NEAREST : FilterMode.LINEAR);
        }
    }

    /** A texture someone else owns, shown under a name. */
    private static final class Ext extends AbstractTexture {
        void set(GpuTextureView view, GpuSampler s) {
            texture = view.texture();
            textureView = view;
            sampler = s;
        }

        @Override
        public void close() {
            texture = null;   // not ours to free
            textureView = null;
        }
    }

    private final Map<Identifier, Ext> external = new HashMap<>();

    @Override
    public Dyn dynamic(Identifier id, String label, NativeImage image, Filter filter) {
        Dyn263 t = new Dyn263(label, image, filter);
        Minecraft.getInstance().getTextureManager().register(id, t);
        return t;
    }

    @Override
    public void release(Identifier id, Dyn tex) {
        Minecraft.getInstance().getTextureManager().release(id);   // closes it
    }

    @Override
    public void external(Identifier id, GpuTextureView view, GpuSampler sampler) {
        Ext e = external.get(id);
        if (e == null) {
            e = new Ext();
            external.put(id, e);
            e.set(view, sampler);
            Minecraft.getInstance().getTextureManager().register(id, e);
        }
        e.set(view, sampler);
    }

    @Override
    public RenderPass pass(Supplier<String> label, GpuTextureView color, GpuTextureView depth) {
        return RenderSystem.getDevice().createCommandEncoder().createRenderPass(label, color, Optional.empty(), depth, OptionalDouble.empty());
    }

    @Override
    public void readBack(GpuTexture texture, GpuBuffer buffer, Runnable done) {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, done, 0);
    }

    @Override
    public void blit(GuiGraphicsExtractor g, Identifier tex, int x, int y, float u, float v, int w, int h, int regionW, int regionH, int texW, int texH) {
        g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, u, v, w, h, regionW, regionH, texW, texH);
    }

    @Override
    public void playUi(SoundEvent sound, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    @Override
    public String plain(FormattedText text) {
        return text.getString();
    }

    @Override
    public void visit(FormattedText text, BiConsumer<Style, String> piece) {
        text.visit((style, s) -> {
            piece.accept(style, s);
            return Optional.empty();
        }, Style.EMPTY);
    }

    @Override
    public void mapHands(Object renderer, PoseStack poseStack, SubmitNodeCollector out, int light, boolean oneHand, HumanoidArm arm,
                         float pitch, float lowered, PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state) {
        FirstPersonRendererInvoker r = (FirstPersonRendererInvoker) renderer;
        if (oneHand) r.p01t3rphone$renderOneHandedMap(poseStack, out, light, lowered, arm, 0.0F, ItemStack.EMPTY, playerState, state);
        else r.p01t3rphone$renderTwoHandedMap(poseStack, out, light, pitch, lowered, 0.0F, playerState, state);
    }
}
