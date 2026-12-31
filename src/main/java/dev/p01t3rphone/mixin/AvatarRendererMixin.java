package dev.p01t3rphone.mixin;

import dev.p01t3rphone.HeldRender;
import dev.p01t3rphone.PhoneHolder;
import dev.p01t3rphone.PhoneLayer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In third person (F5) your own player model holds the phone with both hands (see PhoneLayer, PlayerModelMixin). */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void p01t3rphone$layer(EntityRendererProvider.Context context, boolean slim, CallbackInfo ci) {
        ((LivingEntityRendererInvoker) (Object) this).p01t3rphone$addLayer(new PhoneLayer((RenderLayerParent) (Object) this));
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
    private void p01t3rphone$holdPhone(Avatar entity, AvatarRenderState state, float partialTicks, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        state.nameTag = dev.p01t3rphone.Seen.nametag(entity.getUUID(), state.nameTag);   // phone icon for players with the mod
        boolean holding;
        if (entity == mc.player) {
            holding = (HeldRender.visible() || HeldRender.selfie()) && !dev.p01t3rphone.EssentialBridge.emoting();   // an Essential emote owns the arms
        } else {
            // another player with the mod: their spare skin-layer bit says they're holding their phone
            byte parts = entity.getEntityData().get(AvatarAccessor.p01t3rphone$customisation());
            holding = (parts & dev.p01t3rphone.Phone.HOLD_BIT) != 0 && !entity.isInvisible() && !entity.isSpectator();
        }
        ((PhoneHolder) state).p01t3rphone$setHolding(holding);
        ((PhoneHolder) state).p01t3rphone$setSelfie(holding && entity == mc.player && HeldRender.selfie());
        boolean own = entity == mc.player;   // others' hand and orientation aren't known: both hands, upright
        ((PhoneHolder) state).p01t3rphone$setHand(own ? dev.p01t3rphone.PhoneConfig.hand : 1, own && dev.p01t3rphone.Phone.landscape());
        if (!holding) return;
        // the phone's hand (drawn by PhoneLayer) holds nothing else; with both hands on it, neither does
        boolean selfie = ((PhoneHolder) state).p01t3rphone$selfie();
        int hand = own ? dev.p01t3rphone.PhoneConfig.hand : 1;
        boolean clearLeft = selfie ? HeldRender.oneHand() == net.minecraft.world.entity.HumanoidArm.LEFT : hand != 2;
        boolean clearRight = selfie ? !clearLeft : hand != 0;
        if (clearRight) {
            state.rightHandItemState.clear();
            state.rightHandItemStack = ItemStack.EMPTY;
            state.rightArmPose = HumanoidModel.ArmPose.EMPTY;
        }
        if (clearLeft) {
            state.leftHandItemState.clear();
            state.leftHandItemStack = ItemStack.EMPTY;
            state.leftArmPose = HumanoidModel.ArmPose.EMPTY;
        }
        // body turns with the head (vanilla lets it lag behind), so the arms and phone stay in front of the face
        state.bodyRot += state.yRot;
        state.yRot = 0;
    }
}
