package dev.p01t3rphone.mixin;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PictureInPictureRenderer.class)
public interface PipAccessor {
    @Accessor("texture")
    GpuTexture p01t3rphone$texture();

    @Accessor("textureView")
    GpuTextureView p01t3rphone$textureView();
}
