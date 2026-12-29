package dev.p01t3rphone.mixin.v264;

import dev.p01t3rphone.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.Hud;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 26.4's HUD (its parts no longer take the frame's timing). */
@Mixin(Hud.class)
public abstract class HudMixin {
    /** Drawn just before the held item's name, so that name (shown briefly when switching items) stays readable. */
    @Inject(method = "extractHotbarAndDecorations", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Hud;extractSelectedItemName(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void p01t3rphone$icon(GuiGraphicsExtractor g, CallbackInfo ci) {
        Phone.drawHud(g);
    }

    /** No hotbar selection frame while the phone is out: the phone is what you're holding. */
    @Redirect(method = "extractItemHotbar", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
    private void p01t3rphone$selection(GuiGraphicsExtractor g, GuiPipeline pipeline, Identifier sprite, int x, int y, int w, int h) {
        if (Phone.held() && !Phone.inOffHand() && sprite.getPath().equals("hud/hotbar_selection")) return;   // main hand free: keep it
        g.blitSprite(pipeline, sprite, x, y, w, h);
    }

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void p01t3rphone$crosshair(GuiGraphicsExtractor g, CallbackInfo ci) {
        if (Phone.hideCrosshair()) ci.cancel();
    }
}
