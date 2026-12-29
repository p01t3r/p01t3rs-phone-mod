package dev.p01t3rphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Vanilla's own drawing of one hand with its item (the same in 26.3 and 26.4). */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public interface ArmItemInvoker {
    @Invoker("submitArmWithItem")
    void p01t3rphone$submitArmWithItem(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float partialTicks, float xRot,
                                       InteractionHand hand, float attackValue, ItemStack item, float inverseArmHeight, PoseStack poseStack,
                                       SubmitNodeCollector out, int lightCoords);
}
