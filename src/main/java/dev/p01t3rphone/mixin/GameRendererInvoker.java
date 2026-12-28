package dev.p01t3rphone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The hand bob, worked out the way the game (and a shader pack's hand pass) does it. */
@Mixin(GameRenderer.class)
public interface GameRendererInvoker {
    @Invoker("bobHurt")
    void p01t3rphone$bobHurt(CameraRenderState cameraState, PoseStack poseStack);

    @Invoker("bobView")
    void p01t3rphone$bobView(CameraRenderState cameraState, PoseStack poseStack);
}
