package dev.p01t3rphone.mixin;

import dev.p01t3rphone.HeldRender;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Selfie camera: instead of the F5 front view from 4 blocks away, the view is from the phone itself, at arm's
 * length in front of the face and a little to the right (the right hand holds it), looking back at you (the classic selfie).
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private Entity entity;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void p01t3rphone$selfie(float partialTicks, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (entity == null || entity != mc.player || !HeldRender.selfie() || mc.options.getCameraType().isFirstPerson()) return;
        Vec3 eye = entity.getEyePosition(partialTicks);
        Vec3 look = entity.getViewVector(partialTicks);
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 cam = eye.add(look.scale(0.8)).add(right.scale(dev.p01t3rphone.HeldRender.oneHand() == net.minecraft.world.entity.HumanoidArm.LEFT ? -0.22 : 0.22)).add(0, -0.08, 0);   // where the phone is
        Vec3 d = eye.subtract(cam);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        setPosition(cam);
        setRotation(yaw, pitch);
    }
}
