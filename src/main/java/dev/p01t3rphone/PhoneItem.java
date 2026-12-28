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
    /** The detailed 32x32 phone, for the one in your own hands (first person). */
    public static final Identifier HAND_MODEL = Identifier.fromNamespaceAndPath("p01t3rphone", "phone_hand");
    /** The same with the silent switch flipped (red), while notifications are off. */
    public static final Identifier HAND_SILENCED_MODEL = Identifier.fromNamespaceAndPath("p01t3rphone", "phone_hand_silenced");
    private static ItemStack stack, back, hand, handSilenced;
    private static final ItemStackRenderState STATE = new ItemStackRenderState(), BACK = new ItemStackRenderState(), HAND = new ItemStackRenderState();

    private PhoneItem() {
    }

    public static ItemStack stack() {
        if (stack == null) {
            stack = new ItemStack(Items.PAPER);
            stack.set(DataComponents.ITEM_MODEL, MODEL);
        }
        return stack;
    }

    private static ItemStack handStack() {
        if (PhoneConfig.silent) {
            if (handSilenced == null) {
                handSilenced = new ItemStack(Items.PAPER);
                handSilenced.set(DataComponents.ITEM_MODEL, HAND_SILENCED_MODEL);
            }
            return handSilenced;
        }
        if (hand == null) {
            hand = new ItemStack(Items.PAPER);
            hand.set(DataComponents.ITEM_MODEL, HAND_MODEL);
        }
        return hand;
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
        submit(ps, out, light, false);
    }

    /** {@code firstPerson}: the detailed phone_hand model (in your own hands) instead of the plain one. */
    public static void submit(PoseStack ps, SubmitNodeCollector out, int light, boolean firstPerson) {
        Minecraft mc = Minecraft.getInstance();
        ItemStackRenderState front = firstPerson ? HAND : STATE;
        mc.getItemModelResolver().updateForTopItem(front, firstPerson ? handStack() : stack(), ItemDisplayContext.NONE, mc.level, mc.player, 0);
        front.submit(ps, out, light, OverlayTexture.NO_OVERLAY, 0);
        if (firstPerson) return;   // phone_hand has its own sides; the back's outline would stick out past them as dark lines
        mc.getItemModelResolver().updateForTopItem(BACK, backStack(), ItemDisplayContext.NONE, mc.level, mc.player, 0);
        ps.pushPose();
        ps.translate(0, 0, -1 / 32F - 0.002F);   // the item is 1/16 thick, so its back face is 1/32 behind the centre
        ps.rotateDegrees(com.mojang.math.Axis.YP, 180.0F);
        ps.scale(1, 1, 0.02F);
        BACK.submit(ps, out, light, OverlayTexture.NO_OVERLAY, 0);
        ps.popPose();
    }
}
