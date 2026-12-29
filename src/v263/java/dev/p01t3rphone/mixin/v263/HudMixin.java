package dev.p01t3rphone.mixin.v263;

import dev.p01t3rphone.Phone;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class HudMixin {
    /** Drawn just before the held item's name, so that name (shown briefly when switching items) stays readable. */
    @Inject(method = "extractHotbarAndDecorations", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Hud;extractSelectedItemName(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void p01t3rphone$icon(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        Phone.drawHud(g);
    }

    /** No hotbar selection frame while the phone is out: the phone is what you're holding. */
    @Redirect(method = "extractItemHotbar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
    private void p01t3rphone$selection(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h) {
        if (Phone.held() && !Phone.inOffHand() && sprite.getPath().equals("hud/hotbar_selection")) return;   // main hand free: keep it
        g.blitSprite(pipeline, sprite, x, y, w, h);
    }

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$crosshair(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        if (Phone.hideCrosshair()) ci.cancel();
    }
}
