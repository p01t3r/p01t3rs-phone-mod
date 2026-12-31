package dev.p01t3rearth.mixin;

import dev.p01t3rearth.Earth;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    private int rightClickDelay;

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void p01t3rearth$rightClick(CallbackInfo ci) {
        if (!Earth.rightClick()) return;
        rightClickDelay = 4;
        ci.cancel();
    }
}
