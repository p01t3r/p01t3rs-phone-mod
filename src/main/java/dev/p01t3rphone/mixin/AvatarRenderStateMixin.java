package dev.p01t3rphone.mixin;

import dev.p01t3rphone.PhoneHolder;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
public abstract class AvatarRenderStateMixin implements PhoneHolder {
    @Unique
    private boolean p01t3rphone$holding;

    @Override
    public boolean p01t3rphone$holding() {
        return p01t3rphone$holding;
    }

    @Override
    public void p01t3rphone$setHolding(boolean holding) {
        p01t3rphone$holding = holding;
    }
}
