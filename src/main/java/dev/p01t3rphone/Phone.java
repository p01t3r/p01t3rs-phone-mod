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
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Phone implements ClientModInitializer {
    public static final String ID = "p01t3rphone";
    public static final Logger LOG = LoggerFactory.getLogger(ID);
    private static final int RED = 0xFFD8263E;

    public static KeyMapping holdKey, lookKey, landscapeKey, handKey, playKey;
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
    private static boolean lookOn;                // Look Around switched on (when it's a toggle)
    private static boolean playMode;              // Play mode switched on (see playing())
    private static double savedX, savedY;          // cursor position to put back after looking around
    private static int refreshTimer;
    private static boolean putAwayNextTick;
    private static int lastHurtTime;

    @Override
    public void onInitializeClient() {
        PhoneConfig.load();
        dev.p01t3rphone.compat.EssentialHook.apply();
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
        holdKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.hold", InputConstants.KEY_0, cat));
        lookKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.look", InputConstants.KEY_LALT, cat));
        landscapeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.landscape", InputConstants.KEY_MINUS, cat));
        handKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.hand", InputConstants.KEY_EQUALS, cat));
        playKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.p01t3rphone.play", InputConstants.KEY_GRAVE, cat));
        ClientTickEvents.START_CLIENT_TICK.register(Phone::startTick);
        ClientTickEvents.END_CLIENT_TICK.register(Phone::endTick);
        VoiceBridge.init();
        dev.p01t3rphone.compat.PunchyCompat.init();
        dev.p01t3rphone.compat.FirstPersonModelCompat.init();
        // MineFinder's clickable chat lines
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> d.register(
                net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("minefinder")
                        .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("accept")
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .executes(c -> mineFinder(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "id"), true))))
                        .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("open")
                                .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .executes(c -> mineFinder(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "id"), false))))));
    }

    private static int mineFinder(String id, boolean accept) {
        Minecraft.getInstance().execute(() -> MineFinder.fromChat(id, accept));   // after the chat screen is done with the click
        return 1;
    }

    /** Take the phone out (closing chat or a menu) and open an app. */
    static void show(PhoneUI.Page p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.gui.screen() != null) mc.gui.setScreen(null);
        if (!held && mc.player.isAlive() && !mc.player.isSpectator()) takeOut(mc);
        if (PhoneUI.page != p) PhoneUI.open(p);
    }

    // ------------------------------------------------------------------ holding

    private static void takeOut(Minecraft mc) {
        playHandBack();
        held = true;
        // clicks go to the phone from now on; let go of anything the mouse was holding down
        mc.options.keyAttack.setDown(false);
        mc.options.keyUse.setDown(false);
        mc.options.keyPickItem.setDown(false);
        lookGrab = false;
        lookOn = false;
        playMode = false;
        if (lookKey != null) while (lookKey.consumeClick()) {   // presses from before don't count
        }
        if (playKey != null) while (playKey.consumeClick()) {
        }
        LockScreen.locked = PhoneConfig.lockScreen;
        // nothing takes the keyboard or mouse by itself here: you can walk around with the phone out straight away
        // (a game or CraftMine gets them when you open it, or click into it)
        craftGrab = false;
        if (mc.gui.screen() == null && mc.options.getCameraType().isFirstPerson()) mc.mouseHandler.releaseMouse();
    }

    /** Put the phone away now (before leaving a world from the Server app). */
    static void putAwayNow() {
        if (held) putAwayFor(Minecraft.getInstance());
    }

    private static int handBefore = -1;   // which hand(s) held it before tuck(), or -1
    private static boolean tucked;

    /** An app that can't be left right now (a Minecraft Earth battle): into the off hand with Play mode on, not away. */
    private static void tuck(Minecraft mc) {
        offHand(mc);
        tucked = playMode = true;
        lookOn = false;
        PhoneUI.setFocus(false);
        PhoneUI.release(null);
    }

    /** Holds it in the off hand until untuck(). */
    private static void offHand(Minecraft mc) {
        if (!held) playHandBack();
        if (inOffHand()) return;
        if (handBefore < 0) handBefore = PhoneConfig.hand;
        int off = offSide(mc);
        if (held) HeldRender.swapHand(off);
        else PhoneConfig.hand = off;
    }

    /** That app is done: back to how the phone was held (or away, if that's what was asked for). */
    static void untuck() {
        boolean away = held && tucked && playMode;
        tucked = false;
        if (handBefore >= 0) {
            if (away || !held || Minecraft.getInstance().player == null) {
                PhoneConfig.hand = handBefore;
                PhoneConfig.save();
            } else HeldRender.swapHand(handBefore);
        }
        handBefore = -1;
        if (away) putAwayFor(Minecraft.getInstance());
    }

    /** Take the phone out in the off hand, unlocked and with the cursor, on an add-on's app: it and the world both in view. */
    static void showAddon(Addons.AddonApp a) {
        offHand(Minecraft.getInstance());
        PhoneUI.openAddon(a);
        show(PhoneUI.Page.ADDON);
        LockScreen.locked = false;
        playMode = false;
    }

    private static void putAway(Minecraft mc) {
        if (Addons.busy() && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()) tuck(mc);
        else putAwayFor(mc);
    }

    private static void putAwayFor(Minecraft mc) {
        held = false;
        craftGrab = false;
        if (GameKit.isGame(PhoneUI.page)) GameKit.left(PhoneUI.page);   // closing the phone ends the game
        rebinding = null;
        lookGrab = false;
        lookOn = false;
        playMode = false;
        if (lookKey != null) while (lookKey.consumeClick()) {   // presses from before don't count
        }
        if (playKey != null) while (playKey.consumeClick()) {
        }
        PhoneUI.setFocus(false);
        ControlCentre.close();
        PhoneUI.release(null);
        PhoneUI.mx = PhoneUI.my = Float.NaN;
        if (mc.gui.screen() == null && mc.gui.overlay() == null && mc.isWindowActive()) mc.mouseHandler.grabMouse();
    }

    private static void leaveWorld() {
        playHandBack();
        ScreenTime.save();
        MapData.leave();
        ServerApp.leave();
        BrowserApp.closeAll();
        HealthApp.leave();
        held = false;
        sharing = false;
        anim = prevAnim = 0;
        lookGrab = false;
        lookOn = false;
        playMode = false;
        if (lookKey != null) while (lookKey.consumeClick()) {   // presses from before don't count
        }
        if (playKey != null) while (playKey.consumeClick()) {
        }
        PhoneUI.reset();
        Banners.reset();
        CameraApp.reset();
        History.clear();
        People.clear();
    }

    private static void startTick(Minecraft mc) {
        if (!held || mc.player == null || playing()) return;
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
        while (landscapeKey.consumeClick()) {   // sideways and back (not in CraftMine, which stays sideways)
            if (held && PhoneUI.page == PhoneUI.Page.CRAFTMINE && !LockScreen.locked) {
                PhoneUI.toast("CraftMine stays sideways");
                continue;
            }
            PhoneConfig.landscape = !PhoneConfig.landscape;
            PhoneConfig.save();
        }
        while (handKey.consumeClick()) {   // left hand, both hands, right hand
            if (held && anim >= 1) HeldRender.swapHand((HeldRender.handAfterSwap() + 1) % 3);   // with the dip down and back up
            else {
                PhoneConfig.hand = (PhoneConfig.hand + 1) % 3;
                PhoneConfig.save();
            }
        }
        // taking damage puts the phone away (the hurt animation restarting means a new hit)
        boolean hurt = mc.player.hurtTime > lastHurtTime;
        lastHurtTime = mc.player.hurtTime;
        if (held && (!canHold || putAwayNextTick || hurt && !playing())) putAway(mc);   // Play mode keeps it through hits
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

        if (--refreshTimer <= 0) {   // the chat list: 4 times a second with the phone out (twice in Lite mode), else once a second
            EssentialBridge.refresh();
            refreshTimer = held ? (PhoneConfig.lite ? 10 : 5) : 20;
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
        PhoneShot.tick();
        MineFinder.tick();
        ChessOnline.tick();
        Seen.tick(mc);
        if (HomeScreen.installed("maps")) MapData.tick(mc);   // Maps: draw in what's around you
        BrowserApp.tick(held && PhoneUI.page == PhoneUI.Page.BROWSER && !LockScreen.locked);   // pages pause when not on show
        ServerApp.tick(mc);   // who joined (how long people have been on; pings if Server is installed)
        if (HomeScreen.installed("health")) HealthApp.tick(mc);
        if (HomeScreen.installed("clock")) ClockApp.tick(mc);
        if (HomeScreen.installed("chess")) ChessApp.tick();   // the phone's move, even with the app closed   // the timer rings with the phone away too
        PhoneUI.tick(held && anim >= 1 && mc.gui.screen() == null);
    }

    /** Cursor free while holding the phone; the look key (or third person, where the phone isn't on screen) grabs it again so the camera turns. */
    private static boolean craftGrab;   // we grabbed the mouse for CraftMine

    private static void manageMouse(Minecraft mc) {
        MouseHandler mouse = mc.mouseHandler;
        while (playKey.consumeClick()) {
            playMode = !playMode;
            if (playMode && !toOffHand()) {   // held some other way: into the off hand for now
                playHand = HeldRender.handAfterSwap();
                HeldRender.swapHand(offSide(mc));
            } else if (!playMode && playHand >= 0) {   // and back to how it was held
                HeldRender.swapHand(playHand);
                playHand = -1;
            }
            lookOn = false;   // back from Play: the cursor, not Look Around
            PhoneUI.setFocus(false);
            PhoneUI.release(null);
        }
        if (playMode && !toOffHand()) {   // changed hands: how it's held now is how it stays
            playMode = false;
            playHand = -1;
        }
        if (playing()) {   // the game as normal: mouse grabbed, the cursor back where it was when this ends
            while (lookKey.consumeClick()) {
            }
            if (!mouse.isMouseGrabbed() && mc.isWindowActive() && mc.gui.screen() == null) {
                savedX = Phone.mouseX();
                savedY = Phone.mouseY();
                mouse.grabMouse();
                lookGrab = mouse.isMouseGrabbed();
            }
            craftGrab = false;
            return;
        }
        if (CraftMineApp.wantsMouse()) {   // CraftMine: the mouse looks around in the phone's world
            if (!mouse.isMouseGrabbed() && mc.isWindowActive()) {
                if (!craftGrab) {
                    savedX = Phone.mouseX();
                    savedY = Phone.mouseY();
                }
                mouse.grabMouse();
                craftGrab = mouse.isMouseGrabbed();
            }
            return;
        }
        if (craftGrab) {   // let go: the cursor comes back where it was
            craftGrab = false;
            if (mouse.isMouseGrabbed()) {
                MouseHandlerAccessor a = (MouseHandlerAccessor) mouse;
                a.p01t3rphone$setGrabbed(false);
                a.p01t3rphone$setX(savedX);
                a.p01t3rphone$setY(savedY);
                InputConstants.releaseMouse(mc.getWindow(), savedX, savedY);
            }
            return;
        }
        if (PhoneConfig.lookToggle) {
            while (lookKey.consumeClick()) lookOn = !lookOn;   // press: on; press again: off
        } else {
            while (lookKey.consumeClick()) {
            }
            lookOn = false;
        }
        boolean look = (PhoneConfig.lookToggle ? lookOn : lookKey.isDown()) || !mc.options.getCameraType().isFirstPerson();
        if (look) {
            if (!mouse.isMouseGrabbed() && mc.isWindowActive()) {
                savedX = Phone.mouseX();
                savedY = Phone.mouseY();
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
        return held && mc.player != null && mc.gui.screen() == null && mc.gui.overlay() == null && !playing();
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

    /** Where the pointer is, in window pixels (the same on every game version). */
    static double mouseX() {
        return ((MouseHandlerAccessor) Minecraft.getInstance().mouseHandler).p01t3rphone$x();
    }

    static double mouseY() {
        return ((MouseHandlerAccessor) Minecraft.getInstance().mouseHandler).p01t3rphone$y();
    }

    /** Left, middle or right (in 26.3 these are 1, 2 and 3; side buttons are 4 and up). */
    /**
     * Play mode: the phone stays out in the off hand, and everything else is the game as normal (mouse turns the view,
     * clicks and keys go to the game). The Play key switches it on and off; the cursor comes back when it's off.
     */
    public static boolean playing() {
        return held && playMode && toOffHand();
    }

    private static int playHand = -1;   // how the phone was held before Play mode moved it to the off hand, or -1

    private static int offSide(Minecraft mc) {
        return mc.options.mainHand().get() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 0 : 2;
    }

    /** In the off hand, or on its way there. */
    private static boolean toOffHand() {
        return HeldRender.handAfterSwap() == offSide(Minecraft.getInstance());
    }

    /** Put away in Play mode: next time it's held the way it was before. */
    private static void playHandBack() {
        if (playHand < 0) return;
        PhoneConfig.hand = playHand;
        PhoneConfig.save();
        playHand = -1;
    }

    private static boolean mainButton(int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_MIDDLE || button == InputConstants.MOUSE_BUTTON_RIGHT;
    }

    public static boolean onMouseButton(int button, boolean pressed) {
        Minecraft mc = Minecraft.getInstance();
        if (rebinding != null && usable() && button != InputConstants.MOUSE_BUTTON_LEFT) {
            // Settings > Controls: any mouse button but the left (that one still clicks the phone) becomes the key
            if (pressed) {
                rebinding.setKey(InputConstants.Type.MOUSE.getOrCreate(button));
                KeyMapping.resetMapping();
                mc.options.save();
                rebinding = null;
            }
            return true;
        }
        if (pressed && button == InputConstants.MOUSE_BUTTON_LEFT && onHudIcon(mc)) {
            // clicking the HUD phone: takes the phone out, or puts it away if it's already out
            // (closing the chat box or inventory it was clicked in)
            if (mc.gui.screen() != null) mc.gui.screen().onClose();
            if (held) putAway(mc);
            else if (mc.player != null && !mc.player.isSpectator() && mc.player.isAlive()) takeOut(mc);
            return true;
        }
        if (mainButton(button) && active() && mc.mouseHandler.isMouseGrabbed() && CraftMineApp.wantsMouse()) {   // CraftMine: break, place, pick
            CraftMineApp.mouse(button, pressed);
            return true;
        }
        if (pressed && active() && hotbarKey(InputConstants.Type.MOUSE.getOrCreate(button))) {
            if (!inOffHand()) putAwayNextTick = true;   // a hotbar slot bound to a mouse button: let the game switch slots, phone goes away
            return false;
        }
        // side buttons and the like belong to whatever they're bound to (voice chat, other mods...), unless that's
        // attacking, using or picking a block
        if (!mainButton(button) && !gameAction(InputConstants.Type.MOUSE.getOrCreate(button))) {
            if (active() && !mc.mouseHandler.isMouseGrabbed() && mc.gui.screen() == null) {
                // with the cursor free the game would only grab the mouse on this click: work the key binding (voice
                // chat's unmute, other mods' keys) the way it would with the mouse grabbed
                InputConstants.Key key = InputConstants.Type.MOUSE.getOrCreate(button);
                KeyMapping.set(key, pressed);
                if (pressed) KeyMapping.click(key);
                return true;
            }
            return false;
        }
        if (!pressed && button == InputConstants.MOUSE_BUTTON_LEFT && PhoneShot.lockUp()) return true;   // the lock button let go
        if (!pressed && PhoneUI.pressing()) {   // always finish a press, even if the phone went away meanwhile
            float[] p = mc.mouseHandler.isMouseGrabbed() ? null : HeldRender.toPhone(Phone.mouseX(), Phone.mouseY());
            PhoneUI.release(p);
            if (chatOpen()) return true;
        }
        if (chatOpen()) {
            // with the chat box open, only clicks on the phone belong to it; the rest go to the chat
            if (!pressed) return false;
            float[] p = HeldRender.toPhone(Phone.mouseX(), Phone.mouseY());
            if (HeldRender.onScreen(p)) {
                PhoneUI.press(p[0], p[1], button);
                return true;
            }
            if (p != null && PhoneUI.onHomeButton(p[0], p[1])) {
                PhoneUI.home();
                return true;
            }
            if (p != null && button == InputConstants.MOUSE_BUTTON_LEFT && PhoneUI.sideButtonAt(p[0], p[1]) != null) {
                PhoneUI.pressSide(PhoneUI.sideButtonAt(p[0], p[1]));
                return true;
            }
            PhoneUI.clickOutside();
            return false;
        }
        if (!active()) return false;
        if (pressed && !mc.mouseHandler.isMouseGrabbed()) {
            float[] p = HeldRender.toPhone(Phone.mouseX(), Phone.mouseY());
            if (HeldRender.onScreen(p)) PhoneUI.press(p[0], p[1], button);
            else if (p != null && PhoneUI.onHomeButton(p[0], p[1])) PhoneUI.home();
            else if (p != null && button == InputConstants.MOUSE_BUTTON_LEFT && PhoneUI.sideButtonAt(p[0], p[1]) != null)
                PhoneUI.pressSide(PhoneUI.sideButtonAt(p[0], p[1]));
            else PhoneUI.clickOutside();
        }
        return true;   // never attack, use or grab the mouse while holding the phone
    }

    public static boolean onScroll(double amount) {
        if (chatOpen()) {   // over the phone: scroll the phone; elsewhere: scroll the chat
            Minecraft mc = Minecraft.getInstance();
            if (!HeldRender.onScreen(HeldRender.toPhone(Phone.mouseX(), Phone.mouseY())) || amount == 0) return false;
            PhoneUI.scroll(Math.signum(amount) * Math.min(3, Math.abs(amount)));
            return true;
        }
        if (!active()) return false;
        if (!Minecraft.getInstance().mouseHandler.isMouseGrabbed() && amount != 0) PhoneUI.scroll(Math.signum(amount) * Math.min(3, Math.abs(amount)));
        else if (CraftMineApp.wantsMouse() && amount != 0) CraftMineApp.scroll(amount);   // the hotbar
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
        if (e.isEscape() && action == InputConstants.PRESS && active() && CraftMineApp.wantsMouse()) {   // CraftMine: Esc frees the mouse
            CraftMineApp.unlock();
            return true;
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
            if (lookKey.matches(e) || playKey.matches(e)) return false;                 // can still look around / switch to Play while typing
            if (PhoneUI.field == GameKit.KEYS && (holdKey.matches(e) || handKey.matches(e))) return false;   // a game never types: these still work
            if (e.key() >= InputConstants.KEY_F1 && e.key() <= InputConstants.KEY_F12) return false;   // screenshots, fullscreen...
            if (action != InputConstants.RELEASE) PhoneUI.key(e);
            else if (PhoneUI.field == BrowserApp.KEYS) BrowserApp.keyUp(e);
            return true;
        }
        if (action == InputConstants.PRESS) {
            // picking a hotbar slot puts the phone away (the slot change itself still happens as normal), unless the
            // phone's in your off hand: then the main hand stays free for the hotbar
            if (hotbarKey(InputConstants.getKey(e)) && !inOffHand()) putAwayNextTick = true;
        }
        return false;
    }

    /** The phone in one hand, the off one (the left, for a right-handed player): the main hand is free. */
    public static boolean inOffHand() {
        var one = HeldRender.oneHand();
        return one != null && one != Minecraft.getInstance().options.mainHand().get();
    }

    /** Is the mouse over the HUD phone icon while the chat box is open? (Only there: not in inventories.) */
    private static boolean onHudIcon(Minecraft mc) {
        var screen = mc.gui.screen();
        if (mc.player == null || !PhoneConfig.hudIcon) return false;
        if (!(screen instanceof net.minecraft.client.gui.screens.ChatScreen)) return false;
        var w = mc.getWindow();
        double gx = Phone.mouseX() * w.getGuiScaledWidth() / w.getScreenWidth();
        double gy = Phone.mouseY() * w.getGuiScaledHeight() / w.getScreenHeight();
        int x = w.getGuiScaledWidth() / 2 - 8, y = w.getGuiScaledHeight() - 54;   // same place drawHud puts it
        return gx >= x && gx < x + 16 && gy >= y && gy < y + 16;
    }

    /** Is this key one of the hotbar slot keys, as bound in the game's Controls? */
    private static boolean gameAction(InputConstants.Key key) {
        var o = Minecraft.getInstance().options;
        return o.keyAttack.matches(key) || o.keyUse.matches(key) || o.keyPickItem.matches(key);
    }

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

    /** Sideways? CraftMine is always sideways (until the phone's locked); otherwise as set. */
    public static boolean landscape() {
        return PhoneUI.page == PhoneUI.Page.CRAFTMINE && !LockScreen.locked || PhoneConfig.landscape;
    }

    public static boolean held() {
        return held;
    }

    public static boolean hideCrosshair() {
        return held && PhoneConfig.hideCrosshair && !playing();   // Play mode: crosshair and block outline as normal
    }

    // ------------------------------------------------------------------ HUD

    /** The phone above the XP number, with a dot when there are unread messages. Whole pixels, lined up with the hotbar. */
    public static void drawHud(GuiGraphicsExtractor g) {
        Banners.draw(g);
        if (!PhoneConfig.hudIcon) return;
        int x = g.guiWidth() / 2 - 8, y = g.guiHeight() - 54;
        Platform.P.blit(g, HeldRender.PHONE_TEX, x, y, 0f, 0f, 16, 16, 16, 16, 16, 16);
        if (PhoneConfig.unreadDot && !held && (EssentialBridge.unreadTotal > 0 || VoiceBridge.incoming != null)) {
            Platform.P.blit(g, Tex.NOTIFICATION, x + 10, y - 2, 0f, 0f, 8, 8, 8, 8, 8, 8);   // badge on the phone's top-right corner
        }
    }
}
