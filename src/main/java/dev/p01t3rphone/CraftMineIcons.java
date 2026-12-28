package dev.p01t3rphone;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * CraftMine's block icons, drawn exactly like the game's own inventory icons (the item models, turned and lit the
 * same way), once, into one texture: 8 x 8 slots of 32 pixels.
 */
public final class CraftMineIcons {
    static final Identifier ID = Identifier.fromNamespaceAndPath("p01t3rphone", "craftmine_icons");
    private static final int SLOT = 32, PER_ROW = 8, SIZE = SLOT * PER_ROW;

    private static GpuTexture color, depth;
    private static GpuTextureView colorView, depthView;
    private static final Projection projection = new Projection();
    private static ProjectionMatrixBuffer projectionBuffer;
    private static final SubmitNodeStorage storage = new SubmitNodeStorage();
    private static boolean drawn, wanted, warned;

    private CraftMineIcons() {
    }

    /** The icons are needed (from CraftMine's screen); they get drawn at the next chance. */
    static boolean ready() {
        wanted = true;
        return drawn;
    }

    /** Where block {@code i}'s icon is on the texture: u0, v0, u1, v1 (the texture is stored upside down). */
    static float[] uv(int i) {
        float s = SLOT / (float) SIZE, u0 = (i % PER_ROW) * s, v0 = 1 - (i / PER_ROW) * s;
        return new float[]{u0, v0, u0 + s, v0 - s};
    }

    /** From the GUI renderer, next to the selfie and CraftMine views. */
    public static void render(FeatureRenderDispatcher features) {
        if (drawn || !wanted) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var modelView = RenderSystem.getModelViewStack();
        boolean pushed = false;
        try {
            GpuDevice device = RenderSystem.getDevice();
            if (color == null) {
                color = device.createTexture(() -> "p01t3rphone craftmine icons", 13, GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
                colorView = device.createTextureView(color);
                depth = device.createTexture(() -> "p01t3rphone craftmine icons depth", 9, GpuFormat.D32_FLOAT, SIZE, SIZE, 1, 1);
                depthView = device.createTextureView(depth);
                projectionBuffer = new ProjectionMatrixBuffer("p01t3rphone craftmine icons");
            }
            device.createCommandEncoder().clearColorAndDepthTextures(color, new org.joml.Vector4f(0, 0, 0, 0), depth, 0.0);
            modelView.pushMatrix();
            pushed = true;
            modelView.identity();
            projection.setupOrtho(-1000F, 1000F, SIZE, SIZE, true);
            RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.ORTHOGRAPHIC);
            Block[] blocks = CraftMineApp.BLOCKS;
            for (int i = 0; i < blocks.length; i++) {   // one at a time, as the game does (each with its own lighting)
                ItemStackRenderState item = new ItemStackRenderState();
                mc.getItemModelResolver().updateForTopItem(item, new ItemStack(blocks[i].asItem()), ItemDisplayContext.GUI, mc.level, null, 0);
                PoseStack ps = new PoseStack();
                ps.translate((i % PER_ROW) * SLOT + SLOT / 2F, (i / PER_ROW) * SLOT + SLOT / 2F, 0);
                ps.scale(SLOT, -SLOT, SLOT);
                mc.gameRenderer.lighting().setupFor(item.usesBlockLight() ? Lighting.Entry.ITEMS_3D : Lighting.Entry.ITEMS_FLAT);
                item.submit(ps, storage, 15728880, OverlayTexture.NO_OVERLAY, 0);
                try (FeatureRenderDispatcher.PreparedFrame frame = features.prepareFrame(storage)) {
                    try (RenderPass pass = Platform.P.pass(() -> "p01t3rphone craftmine icon", colorView, depthView)) {
                        RenderSystem.bindDefaultUniforms(pass);
                        FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                    }
                }
            }
            Platform.P.external(ID, colorView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            drawn = true;
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                Phone.LOG.warn("CraftMine icons failed: {}", t.toString());
            }
        } finally {
            if (pushed) modelView.popMatrix();
        }
    }

    /** After a resource reload (textures may have changed): draw them again. */
    static void redraw() {
        drawn = false;
    }

}
