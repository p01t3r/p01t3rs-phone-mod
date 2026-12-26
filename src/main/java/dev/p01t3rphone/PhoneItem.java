package dev.p01t3rphone;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The phone as an item: a paper stack wearing the phone's item model (assets/p01t3rphone/items/phone.json). Client-side only. */
public final class PhoneItem {
    public static final Identifier MODEL = Identifier.fromNamespaceAndPath("p01t3rphone", "phone");
    public static final Identifier BACK_MODEL = Identifier.fromNamespaceAndPath("p01t3rphone", "phone_back");
    private static ItemStack stack, back;
    private static final ItemStackRenderState STATE = new ItemStackRenderState(), BACK = new ItemStackRenderState();

    private PhoneItem() {
    }

    public static ItemStack stack() {
        if (stack == null) {
            stack = new ItemStack(Items.PAPER);
            stack.set(DataComponents.ITEM_MODEL, MODEL);
        }
        return stack;
    }

    private static ItemStack backStack() {
        if (back == null) {
            back = new ItemStack(Items.PAPER);
            back.set(DataComponents.ITEM_MODEL, BACK_MODEL);
        }
        return back;
    }

    /**
     * Draws the phone centred on the current point (item rendering centres the 0..1 model itself), no display
     * transform. The item model gives the front and the stitched sides; the back of the phone is its own picture
     * (phone_back.png), a paper-thin copy turned around and laid just behind the back face.
     */
    public static void submit(PoseStack ps, SubmitNodeCollector out, int light) {
        Minecraft mc = Minecraft.getInstance();
        mc.getItemModelResolver().updateForTopItem(STATE, stack(), ItemDisplayContext.NONE, mc.level, mc.player, 0);
        STATE.submit(ps, out, light, OverlayTexture.NO_OVERLAY, 0);
        mc.getItemModelResolver().updateForTopItem(BACK, backStack(), ItemDisplayContext.NONE, mc.level, mc.player, 0);
        ps.pushPose();
        ps.translate(0, 0, -1 / 32F - 0.002F);   // the item is 1/16 thick, so its back face is 1/32 behind the centre
        ps.rotateDegrees(com.mojang.math.Axis.YP, 180.0F);
        ps.scale(1, 1, 0.02F);
        BACK.submit(ps, out, light, OverlayTexture.NO_OVERLAY, 0);
        ps.popPose();
    }
}
