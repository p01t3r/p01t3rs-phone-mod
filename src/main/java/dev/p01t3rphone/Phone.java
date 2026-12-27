package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import dev.p01t3rphone.mixin.MouseHandlerAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Phone implements ClientModInitializer {
    public static final String ID = "p01t3rphone";
    public static final Logger LOG = LoggerFactory.getLogger(ID);
    private static final int RED = 0xFFD8263E;

    public static KeyMapping holdKey, lookKey, landscapeKey, handKey;
    /** A phone key waiting for its new key (Settings > Controls), or null. */
    public static KeyMapping rebinding;

    /** Phone out (true) or put away. */
    static boolean held;
    public static final int HOLD_BIT = 0x80;      // spare skin-layer bit: "holding the phone", seen by other players
    private static boolean sharing;               // what we last told the server
    /** Raise animation, 0 = away .. 1 = fully up. */
    static float anim, prevAnim;
    private static boolean inWorld;
    private static boolean lookGrab;              // we grabbed the mouse for looking around
    private static double savedX, savedY;          // cursor position to put back after looking around
    private static int refreshTimer;
    private static boolean putAwayNextTick;
    private static int lastHurtTime;

    @Override
    public void onInitializeClient() {
        PhoneConfig.load();
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
        holdKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.hold", InputConstants.KEY_0, cat));
        lookKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.look", InputConstants.KEY_LALT, cat));
        landscapeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.landscape", InputConstants.KEY_MINUS, cat));
        handKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.hand", InputConstants.KEY_EQUALS, cat));
        ClientTickEvents.START_CLIENT_TICK.register(Phone::startTick);
        ClientTickEvents.END_CLIENT_TICK.register(Phone::endTick);
        VoiceBridge.init();
    }

    // ------------------------------------------------------------------ holding

    private static void takeOut(Minecraft mc) {
        held = true;
        // clicks go to the phone from now on; let go of anything the mouse was holding down
        mc.options.keyAttack.setDown(false);
        mc.options.keyUse.setDown(false);
        mc.options.keyPickItem.setDown(false);
        lookGrab = false;
        LockScreen.locked = PhoneConfig.lockScreen;
        if (mc.gui.screen() == null && mc.options.getCameraType().isFirstPerson()) mc.mouseHandler.releaseMouse();
    }

    private static void putAway(Minecraft mc) {
        held = false;
        rebinding = null;
        lookGrab = false;
        PhoneUI.setFocus(false);
        PhoneUI.release(null);
        PhoneUI.mx = PhoneUI.my = Float.NaN;
        if (mc.gui.screen() == null && mc.gui.overlay() == null && mc.isWindowActive()) mc.mouseHandler.grabMouse();
    }

    private static void leaveWorld() {
        ScreenTime.save();
        held = false;
        sharing = false;
        anim = prevAnim = 0;
        lookGrab = false;
        PhoneUI.reset();
        Banners.reset();
        CameraApp.reset();
        History.clear();
        People.clear();
    }

    private static void startTick(Minecraft mc) {
        if (!held || mc.player == null) return;
        // a keyboard-bound attack/use must not reach the world either
        while (mc.options.keyAttack.consumeClick()) {
        }
        while (mc.options.keyUse.consumeClick()) {
        }
        while (mc.options.keyPickItem.consumeClick()) {
        }
        mc.options.keyAttack.setDown(false);
        mc.options.keyUse.setDown(false);
        mc.options.keyPickItem.setDown(false);
    }

    private static void endTick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            if (inWorld) leaveWorld();
            inWorld = false;
            return;
        }
        inWorld = true;
        ScreenTime.tick(held);   // real time with the phone out
        boolean canHold = !mc.player.isSpectator() && mc.player.isAlive();
        while (holdKey.consumeClick()) {
            if (held) putAway(mc);
            else if (canHold) takeOut(mc);
        }
        while (landscapeKey.consumeClick()) {   // sideways and back
            PhoneConfig.landscape = !PhoneConfig.landscape;
            PhoneConfig.save();
        }
        while (handKey.consumeClick()) {   // left hand, both hands, right hand
            PhoneConfig.hand = (PhoneConfig.hand + 1) % 3;
            PhoneConfig.save();
        }
        // taking damage puts the phone away (the hurt animation restarting means a new hit)
        boolean hurt = mc.player.hurtTime > lastHurtTime;
        lastHurtTime = mc.player.hurtTime;
        if (held && (!canHold || putAwayNextTick || hurt)) putAway(mc);
        putAwayNextTick = false;

        prevAnim = anim;
        anim = Math.max(0, Math.min(1, anim + (held ? 0.34F : -0.34F)));

        if (held) {
            if (mc.gui.screen() != null) {
                if (PhoneUI.focused && !(mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen)) PhoneUI.setFocus(false);   // a menu took the keyboard
                lookGrab = false;
            } else if (mc.gui.overlay() == null) {
                manageMouse(mc);
            }
        }

        if (held || --refreshTimer <= 0) {
            EssentialBridge.refresh();
            refreshTimer = 20;
        }
        // let other players' phones know (re-sent only when it changes)
        boolean share = held && canHold;
        if (share != sharing) {
            sharing = share;
            mc.options.broadcastOptions();
        }
        History.tick();
        VoiceBridge.tick();
        NotesApp.tick();
        CameraApp.tick();
        PhoneUI.tick(held && anim >= 1 && mc.gui.screen() == null);
    }

    /** Cursor free while holding the phone; the look key (or third person, where the phone isn't on screen) grabs it again so the camera turns. */
    private static void manageMouse(Minecraft mc) {
        MouseHandler mouse = mc.mouseHandler;
        boolean look = lookKey.isDown() || !mc.options.getCameraType().isFirstPerson();
        if (look) {
            if (!mouse.isMouseGrabbed() && mc.isWindowActive()) {
                savedX = mouse.xpos();
                savedY = mouse.ypos();
                mouse.grabMouse();
                lookGrab = mouse.isMouseGrabbed();
                PhoneUI.restartTextInput();
            }
        } else if (mouse.isMouseGrabbed()) {
            // closing a menu or alt-tabbing back grabs the mouse; holding the phone wants it free
            if (lookGrab) {
                MouseHandlerAccessor a = (MouseHandlerAccessor) mouse;
                a.p01t3rphone$setGrabbed(false);
                a.p01t3rphone$setX(savedX);
                a.p01t3rphone$setY(savedY);
                InputConstants.releaseMouse(mc.getWindow(), savedX, savedY);
            } else {
                mouse.releaseMouse();
            }
            lookGrab = false;
        }
    }

    // ------------------------------------------------------------------ input from mixins (true = swallow it)

    private static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        return held && mc.player != null && mc.gui.screen() == null && mc.gui.overlay() == null;
    }

    /** The chat box is open while holding the phone: the phone still takes clicks and typing aimed at it. */
    static boolean chatOpen() {
        Minecraft mc = Minecraft.getInstance();
        return held && mc.player != null && mc.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen && mc.gui.overlay() == null;
    }

    /** Can the mouse reach the phone right now (no menu in the way, or only the chat box)? */
    static boolean usable() {
        return active() || chatOpen();
    }

    public static boolean onMouseButton(int button, boolean pressed) {
        Minecraft mc = Minecraft.getInstance();
        if (pressed && button == InputConstants.MOUSE_BUTTON_LEFT && onHudIcon(mc)) {
            // clicking the HUD phone: takes the phone out, or puts it away if it's already out
            // (closing the chat box or inventory it was clicked in)
            if (mc.gui.screen() != null) mc.gui.screen().onClose();
            if (held) putAway(mc);
            else if (mc.player != null && !mc.player.isSpectator() && mc.player.isAlive()) takeOut(mc);
            return true;
        }
        if (pressed && active() && hotbarKey(InputConstants.Type.MOUSE.getOrCreate(button))) {
            putAwayNextTick = true;   // a hotbar slot bound to a mouse button: let the game switch slots, phone goes away
            return false;
        }
        if (!pressed && PhoneUI.pressing()) {   // always finish a press, even if the phone went away meanwhile
            float[] p = mc.mouseHandler.isMouseGrabbed() ? null : HeldRender.toPhone(mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
            PhoneUI.release(p);
            if (chatOpen()) return true;
        }
        if (chatOpen()) {
            // with the chat box open, only clicks on the phone belong to it; the rest go to the chat
            if (!pressed) return false;
            float[] p = HeldRender.toPhone(mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
            if (HeldRender.onScreen(p)) {
                PhoneUI.press(p[0], p[1], button);
                return true;
            }
            if (p != null && PhoneUI.onHomeButton(p[0], p[1])) {
                PhoneUI.home();
                return true;
            }
            PhoneUI.clickOutside();
            return false;
        }
        if (!active()) return false;
        if (pressed && !mc.mouseHandler.isMouseGrabbed()) {
            float[] p = HeldRender.toPhone(mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
            if (HeldRender.onScreen(p)) PhoneUI.press(p[0], p[1], button);
            else if (p != null && PhoneUI.onHomeButton(p[0], p[1])) PhoneUI.home();
            else PhoneUI.clickOutside();
        }
        return true;   // never attack, use or grab the mouse while holding the phone
    }

    public static boolean onScroll(double amount) {
        if (chatOpen()) {   // over the phone: scroll the phone; elsewhere: scroll the chat
            Minecraft mc = Minecraft.getInstance();
            if (!HeldRender.onScreen(HeldRender.toPhone(mc.mouseHandler.xpos(), mc.mouseHandler.ypos())) || amount == 0) return false;
            PhoneUI.scroll(Math.signum(amount) * Math.min(3, Math.abs(amount)));
            return true;
        }
        if (!active()) return false;
        if (!Minecraft.getInstance().mouseHandler.isMouseGrabbed() && amount != 0) PhoneUI.scroll(Math.signum(amount) * Math.min(3, Math.abs(amount)));
        return true;   // no hotbar scrolling while holding the phone
    }

    public static boolean onKey(KeyEvent e, int action) {
        if (rebinding != null && usable()) {   // Settings > Controls: this key press becomes the new key (Esc cancels)
            if (action == InputConstants.PRESS) {
                if (!e.isEscape()) {
                    Minecraft mc = Minecraft.getInstance();
                    rebinding.setKey(InputConstants.getKey(e));
                    KeyMapping.resetMapping();
                    mc.options.save();
                }
                rebinding = null;
            }
            return !e.isEscape();
        }
        if (e.isEscape()) {   // Esc is never the phone's: it stops typing, and the game still pauses (or closes the chat box)
            if (action == InputConstants.PRESS && PhoneUI.focused) PhoneUI.setFocus(false);
            return false;
        }
        if (chatOpen() && PhoneUI.focused) {   // typing into the phone while the chat box is open
            if (action != InputConstants.RELEASE) PhoneUI.key(e);
            return true;
        }
        if (!active()) return false;
        if (PhoneUI.focused) {
            if (lookKey.matches(e)) return false;                                       // can still look around while typing
            if (e.key() >= InputConstants.KEY_F1 && e.key() <= InputConstants.KEY_F12) return false;   // screenshots, fullscreen...
            if (action != InputConstants.RELEASE) PhoneUI.key(e);
            return true;
        }
        if (action == InputConstants.PRESS) {
            // picking a hotbar slot puts the phone away (the slot change itself still happens as normal)
            if (hotbarKey(InputConstants.getKey(e))) putAwayNextTick = true;
        }
        return false;
    }

    /** Is the mouse over the HUD phone icon while the chat box or an inventory is open? */
    private static boolean onHudIcon(Minecraft mc) {
        var screen = mc.gui.screen();
        if (mc.player == null || !PhoneConfig.hudIcon) return false;
        boolean freeCursor = screen == null && held && !mc.mouseHandler.isMouseGrabbed();   // phone out, cursor free
        if (!(freeCursor || screen instanceof net.minecraft.client.gui.screens.ChatScreen
                || screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)) return false;
        var w = mc.getWindow();
        double gx = mc.mouseHandler.xpos() * w.getGuiScaledWidth() / w.getScreenWidth();
        double gy = mc.mouseHandler.ypos() * w.getGuiScaledHeight() / w.getScreenHeight();
        int x = w.getGuiScaledWidth() / 2 - 8, y = w.getGuiScaledHeight() - 54;   // same place drawHud puts it
        return gx >= x && gx < x + 16 && gy >= y && gy < y + 16;
    }

    /** Is this key one of the hotbar slot keys, as bound in the game's Controls? */
    private static boolean hotbarKey(InputConstants.Key key) {
        for (KeyMapping k : Minecraft.getInstance().options.keyHotbarSlots) if (k.matches(key)) return true;
        return false;
    }

    public static boolean onChar(int codepoint) {
        if (!usable() || !PhoneUI.focused) return false;
        PhoneUI.typed(codepoint);
        return true;
    }

    public static boolean sharingHold() {
        return sharing;
    }

    public static boolean held() {
        return held;
    }

    public static boolean hideCrosshair() {
        return held && PhoneConfig.hideCrosshair;
    }

    // ------------------------------------------------------------------ HUD

    /** The phone above the XP number, with a dot when there are unread messages. Whole pixels, lined up with the hotbar. */
    public static void drawHud(GuiGraphicsExtractor g) {
        Banners.draw(g);
        if (!PhoneConfig.hudIcon) return;
        int x = g.guiWidth() / 2 - 8, y = g.guiHeight() - 54;
        g.blit(RenderPipelines.GUI_TEXTURED, HeldRender.PHONE_TEX, x, y, 0f, 0f, 16, 16, 16, 16, 16, 16);
        if (PhoneConfig.unreadDot && !held && (EssentialBridge.unreadTotal > 0 || VoiceBridge.incoming != null)) {
            g.blit(RenderPipelines.GUI_TEXTURED, Tex.NOTIFICATION, x + 10, y - 2, 0f, 0f, 8, 8, 8, 8, 8, 8);   // badge on the phone's top-right corner
        }
    }
}
