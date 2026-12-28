package dev.p01t3rphone.mixin;

import dev.p01t3rphone.SelfiePreview;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The selfie preview is drawn where the game draws its own entity pictures (the inventory player). */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Shadow
    @Final
    private FeatureRenderDispatcher featureRenderDispatcher;

    @Inject(method = "preparePictureInPicture", at = @At("HEAD"))
    private void p01t3rphone$selfie(CallbackInfo ci) {
        SelfiePreview.render(featureRenderDispatcher);
        dev.p01t3rphone.MiniView.render(featureRenderDispatcher);   // CraftMine's 3D view
        dev.p01t3rphone.CraftMineIcons.render(featureRenderDispatcher);   // and its block icons (once)
        dev.p01t3rphone.BackCameraView.render(featureRenderDispatcher);   // the camera's view when a shader pack is on
    }
}
