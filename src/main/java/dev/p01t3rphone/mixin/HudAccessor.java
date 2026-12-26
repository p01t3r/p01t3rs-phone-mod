package dev.p01t3rphone.mixin;

import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Hud.class)
public interface HudAccessor {
    @Accessor("isHidden")
    boolean p01t3rphone$hidden();

    @Accessor("isHidden")
    void p01t3rphone$setHidden(boolean hidden);
}
