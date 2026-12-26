package dev.p01t3rphone.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
    @Accessor("mouseGrabbed")
    void p01t3rphone$setGrabbed(boolean grabbed);

    @Accessor("xpos")
    void p01t3rphone$setX(double x);

    @Accessor("ypos")
    void p01t3rphone$setY(double y);
}
