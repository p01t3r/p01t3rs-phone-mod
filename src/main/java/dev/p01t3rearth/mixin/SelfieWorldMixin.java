package dev.p01t3rearth.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.p01t3rearth.World;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the mobs in the phone's selfie picture too: it has a copy of the world of its own. */
@Mixin(targets = "dev.p01t3rphone.SelfieWorld", remap = false)
public abstract class SelfieWorldMixin {
    @Inject(method = "submit", at = @At("TAIL"), require = 0)
    private static void p01t3rearth$mobs(PoseStack ps, SubmitNodeCollector out, float x, float y, float z, CallbackInfo ci) {
        World.selfie(ps, out);
    }
}
