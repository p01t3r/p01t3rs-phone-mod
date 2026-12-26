package dev.p01t3rphone.mixin;

import dev.p01t3rphone.Phone;
import net.minecraft.client.Options;
import net.minecraft.server.level.ClientInformation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tells other players' phones that we're holding ours: the skin-layer byte has a spare 8th bit that Minecraft
 * never uses but the server passes on to everyone. Clients without the mod ignore it.
 */
@Mixin(Options.class)
public abstract class OptionsMixin {
    @Inject(method = "buildPlayerInformation", at = @At("RETURN"), cancellable = true)
    private void p01t3rphone$holdingBit(CallbackInfoReturnable<ClientInformation> cir) {
        ClientInformation i = cir.getReturnValue();
        int parts = Phone.sharingHold() ? i.modelCustomisation() | Phone.HOLD_BIT : i.modelCustomisation() & ~Phone.HOLD_BIT;
        if (parts == i.modelCustomisation()) return;
        cir.setReturnValue(new ClientInformation(i.language(), i.viewDistance(), i.chatVisibility(), i.chatColors(), parts,
                i.mainHand(), i.textFilteringEnabled(), i.allowsListing(), i.particleStatus()));
    }
}
