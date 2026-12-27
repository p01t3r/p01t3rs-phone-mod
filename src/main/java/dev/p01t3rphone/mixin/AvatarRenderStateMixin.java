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

    @Unique
    private boolean p01t3rphone$selfie;

    @Override
    public boolean p01t3rphone$selfie() {
        return p01t3rphone$selfie;
    }

    @Override
    public void p01t3rphone$setSelfie(boolean selfie) {
        p01t3rphone$selfie = selfie;
    }

    @Unique
    private int p01t3rphone$hand = 1;
    @Unique
    private boolean p01t3rphone$landscape;

    @Override
    public int p01t3rphone$hand() {
        return p01t3rphone$hand;
    }

    @Override
    public void p01t3rphone$setHand(int hand, boolean landscape) {
        p01t3rphone$hand = hand;
        p01t3rphone$landscape = landscape;
    }

    @Override
    public boolean p01t3rphone$landscape() {
        return p01t3rphone$landscape;
    }
}
