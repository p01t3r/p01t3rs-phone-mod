package dev.p01t3rphone.mixin.v264;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 26.4: the game's map hands (renamed, and the one hand also knows which hand it is). */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public interface FirstPersonRendererInvoker {
    @Invoker("submitTwoHandedMap")
    void p01t3rphone$submitTwoHandedMap(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, float xRot,
                                        float inverseArmHeight, float attackValue, PlayerRenderState playerState,
                                        FirstPersonHandsAndItemsRenderState state);

    @Invoker("submitOneHandedMap")
    void p01t3rphone$submitOneHandedMap(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, float inverseArmHeight,
                                        InteractionHand hand, HumanoidArm arm, float attackValue, PlayerRenderState playerState,
                                        FirstPersonHandsAndItemsRenderState state);
}
