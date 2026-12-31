package dev.p01t3rearth.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.p01t3rearth.World;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the mobs along with the world's own entities. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "submitEntities", at = @At("TAIL"))
    private void p01t3rearth$mobs(PoseStack poseStack, LevelRenderState state, SubmitNodeCollector out, CallbackInfo ci) {
        World.draw(poseStack, state, out);
    }
}
