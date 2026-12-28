package dev.p01t3rphone.mixin.v263;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
public interface FirstPersonRendererInvoker {
    @Invoker("renderTwoHandedMap")
    void p01t3rphone$renderTwoHandedMap(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, float xRot,
                                        float inverseArmHeight, float attackValue, PlayerRenderState playerState,
                                        FirstPersonHandsAndItemsRenderState state);

    @Invoker("renderOneHandedMap")
    void p01t3rphone$renderOneHandedMap(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, float inverseArmHeight,
                                        HumanoidArm arm, float attackValue, ItemStack map, PlayerRenderState playerState,
                                        FirstPersonHandsAndItemsRenderState state);
}
