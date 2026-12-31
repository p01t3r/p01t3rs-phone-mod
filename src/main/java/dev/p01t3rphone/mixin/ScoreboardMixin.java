package dev.p01t3rphone.mixin;

import dev.p01t3rphone.Sidebar;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Show Sidebar off: nothing is told there's a sidebar, so mods and clients that draw their own have none to draw. */
@Mixin(Scoreboard.class)
public abstract class ScoreboardMixin {
    @Inject(method = "getDisplayObjective", at = @At("HEAD"), cancellable = true, require = 0)
    private void p01t3rphone$hidden(DisplaySlot slot, CallbackInfoReturnable<Objective> cir) {
        if (Sidebar.hides((Scoreboard) (Object) this, slot)) cir.setReturnValue(null);
    }

    // the game itself looks up what's shown when an objective goes away: it has to see the truth
    @Inject(method = "removeObjective", at = @At("HEAD"), require = 0)
    private void p01t3rphone$removing(Objective objective, CallbackInfo ci) {
        Sidebar.truth++;
    }

    @Inject(method = "removeObjective", at = @At("RETURN"), require = 0)
    private void p01t3rphone$removed(Objective objective, CallbackInfo ci) {
        Sidebar.truth--;
    }
}
