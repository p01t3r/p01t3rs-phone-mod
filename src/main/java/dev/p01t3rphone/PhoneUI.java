package dev.p01t3rphone;

import com.mojang.blaze3d.platform.InputConstants;
import dev.p01t3rphone.EssentialBridge.Chat;
import dev.p01t3rphone.EssentialBridge.Msg;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.resources.Identifier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringUtil;
import net.minecraft.util.Util;

/**
 * The phone's screen: home, the chat app (list + a chat) and the settings app ({@link SettingsApp}).
 * Sizes are in phone pixels; the screen is W x H, which depends on the Display Zoom setting.
 * Clicks use the areas registered while drawing the last frame, so what you click is what you see.
 */
final class PhoneUI {
    /** Screen size in phone pixels at 100% text size: the 6x10 texel screen of the texture. */
    private static final int BASE_W = 102;
    static int W = 102, H = 170;
    /** Settings as currently applied; a slider being dragged only takes effect on release, so the screen doesn't jump under the mouse. */
    static int appliedText = 100, appliedSize = 100;

    enum Page { HOME, LIST, CHAT, SETTINGS, PHOTOS, CALC, NOTES, CALLS, CONTACTS, CAMERA, PAINT, GROUP, SNAKE, TETRIS, FLAPPY, PONG, CROSSY, STORE, MINEFINDER, SPOTIFY, CRAFTMINE, MAPS, COMPASS, HEALTH, SERVER, CLOCK, CHESS, BROWSER, CONNECT4, TICTACTOE, ADDON }

    static final int RED = 0xFFE0333F;
    private static final int MAX_INPUT = 500;
    private static final float BIG_EMOJI = 32;
    private static final int EMOJI_LINE = 14;   // a bubble line with emojis in it   // a message of just emojis
    private static boolean emojiPicker;          // the emoji grid open above the chat box
    private static float pickerScroll, pickerMax;

    static Page page = Page.HOME;
    static Addons.AddonApp addon;   // the add-on app that Page.ADDON shows
    static long chatId = -1;
    static UUID pendingFriend;                    // chat open with a friend that has no channel yet
    private static String pendingSend;            // first message, sent once the channel exists
    private static long pendingAt;
    private static float listScroll, chatScroll;  // chatScroll counts up from the newest message
    static final TextField input = new TextField(false, MAX_INPUT);   // the chat box
    static TextField field;          // text being typed into, or null

    static {
        input.onEnter = PhoneUI::send;
    }
    static boolean focused;
    private static final Map<String, String> drafts = new HashMap<>();
    private static List<Msg> messages = List.of();
    private static Msg selected, replyTo, editing;   // message chosen by holding / right-clicking it; reply or edit in progress
    private static boolean confirmDelete;
    private record BubbleHit(float x0, float y0, float x1, float y1, Msg m) {
    }
    private static List<BubbleHit> bubbles = List.of();
    private static long lastMarked = -1, openedAt, lastForcedRead;
    private static final Map<String, List<String>> wrapCache = new HashMap<>();
    private static final Object INPUT_OWNER = new Object();

    /** Clickable areas of the last frame. */
    private static List<Canvas.Hit> hits = List.of(), rightHits = List.of();
    private static Canvas.Gesture active;   // the press being held
    private static boolean settingsChanged;

    /** Mouse position on the screen in phone pixels (NaN when off the phone); raw values may lie outside the screen. */
    static float mx = Float.NaN, my = Float.NaN, rawX = Float.NaN, rawY = Float.NaN;

    private PhoneUI() {
    }

    /** Called before each frame: picks the screen size for the text size setting. */
    static void updateSize() {
        if (active == null) {
            appliedText = Math.max(75, Math.min(100, PhoneConfig.textScale));
            appliedSize = Math.max(50, Math.min(150, PhoneConfig.size));
        }
        int shortSide = Math.round(BASE_W * 100F / (appliedText * 0.65F));   // 100% text is what used to be 65%
        int longSide = Math.round(shortSide * (float) HeldRender.SCREEN_TY / HeldRender.SCREEN_TX);   // the screen is 14 x 24 texels
        int w = Phone.landscape() ? longSide : shortSide;
        if (w != W) wrapCache.clear();
        W = w;
        H = Phone.landscape() ? shortSide : longSide;
    }

    // ------------------------------------------------------------------ state

    static void tick(boolean visible) {
        if (visible && !LockScreen.locked && VoiceBridge.incoming == null) Banners.opened(page);
        EssentialBridge.viewing = visible && page == Page.CHAT && chatId >= 0 && !LockScreen.locked ? chatId : -1;
        if (openWhenReady >= 0) {
            for (Chat c : EssentialBridge.chats) {
                if (c.id() == openWhenReady) {
                    openWhenReady = -1;
                    openChat(c);
                    break;
                }
            }
        }
        if (page != Page.CHAT) return;
        if (chatId < 0 && pendingFriend != null) {
            // waiting for Essential to make the DM channel
            for (Chat c : EssentialBridge.chats) {
                if (c.id() >= 0 && pendingFriend.equals(c.with())) {
                    String text = pendingSend;
                    UUID f = pendingFriend;
                    String typed = input.get();   // the next message, started while the chat was being made
                    openChat(c);
                    drafts.remove(key(-1, f));
                    if (!typed.isEmpty()) input.set(typed);
                    if (text != null) EssentialBridge.send(c.id(), text);
                    return;
                }
            }
            if (pendingSend != null && Util.getMillis() - pendingAt > 10_000) {
                // no channel came back: put the text back so nothing is lost
                if (input.text.length() == 0) input.set(pendingSend);
                pendingSend = null;
            }
            return;
        }
        if (chat() == null && EssentialBridge.status == EssentialBridge.Status.READY) {
            open(Page.LIST);
            return;
        }
        messages = EssentialBridge.messages(chatId);
        Chat here = chat();
        long newest = Math.max(messages.isEmpty() ? -1 : messages.get(messages.size() - 1).id(), here == null ? -1 : here.lastId());
        if (visible && newest > 0) {   // anything arriving while it's open is read too
            long last = newest;
            if (last != lastMarked) {
                lastMarked = last;
                EssentialBridge.markRead(chatId, last);
            } else {
                Chat open = chat();
                if (open != null && open.unread() > 0 && Util.getMillis() - lastForcedRead > 2000) {   // still counted as unread
                    lastForcedRead = Util.getMillis();
                    EssentialBridge.forceRead(chatId, last);
                }
            }
        }
    }

    static Chat chat() {
        for (Chat c : EssentialBridge.chats) {
            if (chatId >= 0 ? c.id() == chatId : c.id() < 0 && Objects.equals(c.with(), pendingFriend)) return c;
        }
        return null;
    }

    private static String key(long id, UUID friend) {
        return id >= 0 ? "c" + id : "f" + friend;
    }

    static void openAddon(Addons.AddonApp a) {
        if (!HomeScreen.installed(a.id)) return;
        if (page == Page.ADDON && addon != a) open(Page.HOME);
        addon = a;
        open(Page.ADDON);
    }

    static void open(Page p) {
        if (p == Page.ADDON && addon == null) {   // from a notification
            for (Addons.AddonApp a : Addons.LIST) if (addon == null && HomeScreen.installed(a.id)) addon = a;
            if (addon == null) p = Page.HOME;
        }
        if (page == Page.ADDON && p != Page.ADDON && addon != null) addon.closed();
        if (page == Page.CHAT) drafts.put(key(chatId, pendingFriend), editing != null && p != Page.PHOTOS ? "" : input.get());   // an edit isn't a draft
        if (page == Page.NOTES && p != Page.NOTES) NotesApp.close();
        if (page == Page.PAINT && p != Page.PAINT) PaintApp.close();
        if (page == Page.PHOTOS && p != Page.PHOTOS) MarkupEditor.close();
        if (GameKit.isGame(page) && p != page) GameKit.left(page);
        if (page == Page.MINEFINDER && p != Page.MINEFINDER) MineFinder.left();
        setFocus(false);
        boolean fromChatToPhotos = page == Page.CHAT && p == Page.PHOTOS;
        boolean backToChat = page == Page.PHOTOS && p == Page.CHAT && (chatId >= 0 || pendingFriend != null);
        if (p == Page.LIST && page == Page.HOME) chatSearch.set("");   // fresh search each time the app opens
        page = p;
        listScroll = 0;
        if (backToChat) {
            input.set(drafts.getOrDefault(key(chatId, pendingFriend), ""));
            return;
        }
        if (p != Page.CHAT && !fromChatToPhotos) {
            if (pendingSend != null) drafts.put(key(-1, pendingFriend), pendingSend);   // left before the chat was made: kept as a draft
            chatId = -1;
            pendingFriend = null;
            pendingSend = null;
            messages = List.of();
        }
        if (p == Page.SETTINGS) SettingsApp.reset();
        if (p != Page.HOME) HomeScreen.reset();
        if (p != Page.SETTINGS) Phone.rebinding = null;
        if (p == Page.PHOTOS) PhotosApp.open(-1);
        if (p == Page.NOTES) NotesApp.reset();
        if (p == Page.PAINT) PaintApp.reset();
        if (GameKit.isGame(p)) GameKit.opened(p);
        if (p == Page.STORE) AppStore.reset();
        if (p == Page.SPOTIFY) SpotifyApp.reset();
        if (p == Page.MAPS) MapsApp.reset();
        if (p == Page.COMPASS) CompassApp.reset();
        if (p == Page.HEALTH) HealthApp.reset();
        if (p == Page.SERVER) ServerApp.reset();
        if (p == Page.CLOCK) ClockApp.reset();
        if (p == Page.CHESS) ChessApp.reset();
        if (p == Page.BROWSER) BrowserApp.reset();
        if (p == Page.MINEFINDER) MineFinder.reset();
        if (p == Page.CALLS) CallsApp.reset();
        if (p == Page.CONTACTS) ContactsApp.reset();
        if (p == Page.ADDON) addon.opened();
    }

    static void openChat(Chat c) {
        emojiPicker = false;
        open(Page.CHAT);
        chatId = c.id();
        pendingFriend = c.id() < 0 ? c.with() : null;
        pendingSend = null;
        chatScroll = 0;
        lastMarked = -1;
        openedAt = Util.getMillis();
        input.set(drafts.getOrDefault(key(chatId, pendingFriend), ""));
        selected = replyTo = editing = null;
        String early = chatId >= 0 && !c.group() ? drafts.remove(key(-1, c.with())) : null;   // typed before this chat existed
        if (early != null && input.get().isEmpty()) input.set(early);
        messages = chatId >= 0 ? EssentialBridge.messages(chatId) : List.of();
        Images.retryFailed();   // pictures that didn't load last time get another go
        if (chatId >= 0 && messages.size() < 20) EssentialBridge.requestRecent(chatId);
        if (chatId >= 0 && c.lastId() > 0) EssentialBridge.markRead(chatId, c.lastId());   // opening a chat reads it
        focus(input);   // ready to type straight away
    }

    static void focus(TextField f) {
        field = f;
        setFocus(true);
    }

    static void unfocus() {
        setFocus(false);
    }

    /** The press that's happening is on a text box: don't let it end typing. */
    static void keepFocus() {
        keepFocus = true;
    }

    static void setFocus(boolean f) {
        if (f && field == null) field = input;
        if (!f) field = null;
        if (f == focused) return;
        focused = f;
        Minecraft mc = Minecraft.getInstance();
        if (f) {
            KeyMapping.releaseAll();   // stop walking etc. while typing
            mc.textInputManager().startTextInput(INPUT_OWNER);
        } else if (mc.gui.screen() == null) {
            mc.textInputManager().stopTextInput(INPUT_OWNER);
            KeyMapping.setAll();   // keys still held down (W...) work again straight away
        }
        // with a screen open (the chat box) text input stays on, so the chat box keeps receiving typing
    }

    /** Grabbing the mouse (look key) goes through setScreen(null), which turns text input off; turn it back on. */
    static void restartTextInput() {
        if (focused) Minecraft.getInstance().textInputManager().startTextInput(INPUT_OWNER);
    }

    static void settingsChanged() {
        settingsChanged = true;
    }

    // ------------------------------------------------------------------ drawing

    // going home or unlocking: the old screen slides up and away, uncovering the new one
    private static long slideAt;
    private static Page slideFrom;
    private static boolean slideLock;
    private static final float SLIDE_MS = 260;

    // opening an app from the home screen: it grows out of its icon
    private static long growAt;
    private static float growX, growY, growSize;
    private static final float GROW_MS = 230;

    /** The app being opened was tapped at this icon (its top left and size). */
    static void growFrom(float x, float y, float size) {
        growAt = Util.getMillis();
        growX = x;
        growY = y;
        growSize = size;
    }

    /** Start the slide: {@code from} (or the lock screen) moves up off the screen. */
    static void slideAway(Page from, boolean lockScreen) {
        slideAt = Util.getMillis();
        slideFrom = from;
        slideLock = lockScreen;
    }

    static void draw(Canvas c) {
        Theme.update();
        if (active != null && !Float.isNaN(rawX)) active.move(new float[]{rawX, rawY});
        float slide = slideAt == 0 ? 1 : (Util.getMillis() - slideAt) / SLIDE_MS;
        boolean sliding = slide < 1 && VoiceBridge.incoming == null && !LockScreen.locked;
        float off = sliding ? H * (1 - (float) Math.pow(1 - slide, 3)) : 0;   // quick, slowing at the end
        if (!sliding) slideAt = 0;
        if (sliding) c.outerClip(H - off, H);   // the new screen: only what's been uncovered
        if (VoiceBridge.incoming != null) CallsApp.draw(c);   // a call rings over any app, and over the lock screen
        else if (LockScreen.locked) LockScreen.draw(c);
        else {
            float grow = growAt == 0 ? 1 : (Util.getMillis() - growAt) / GROW_MS;
            if (grow < 1 && page != Page.HOME && !sliding) {
                // the home screen's wallpaper behind; the app from its icon's size and place to the whole screen
                Theme.paintWallpaper(c, W, H, false);
                float e = 1 - (float) Math.pow(1 - grow, 3);
                float s = growSize / W + (1 - growSize / W) * e;
                float x = growX * (1 - e), y = growY * (1 - e);
                Canvas app = c.scaled(x, y, s);
                drawPage(app, page);
                app.flush();
            } else {
                growAt = 0;
                drawPage(c, page);
            }
        }
        if (sliding) {   // the old one, moved up by how far it's gone (its taps don't count)
            Canvas old = c.shifted(-off, off, H);
            if (slideLock) LockScreen.draw(old);
            else drawPage(old, slideFrom);
            old.flush();
            c.outerClip(0, H);
        }
        if (VoiceBridge.incoming == null && !LockScreen.locked) {   // over every app
            Canvas cc = c.overlay(2.5F);   // clear of any pop-up an app has open, and its text
            ControlCentre.draw(cc);
            cc.flush();
        }
        Canvas note = c.overlay(3.5F);   // notifications drop down from the top of the screen, over everything
        Banners.drawOnPhone(note);
        note.flush();
        if (onHomeButton(rawX, rawY)) {   // light up the home button under the screen
            float[] b = homeButton();
            c.fillAnywhere(b[0], b[1], b[2], b[3], 0xFFB4B4B4, 1);
        }
        // the side buttons lit under the mouse (the silent switch's red is on the phone's own texture, phone_hand_silenced)
        Side hot = sideButtonAt(rawX, rawY);
        if (hot != null) {
            float[] b = switch (hot) {   // just the part that sticks out
                case SILENT -> texels(6, 5, 7, 6);
                case VOLUME_UP -> texels(6, 7, 7, 10);
                case VOLUME_DOWN -> texels(6, 11, 7, 14);
                case LOCK -> texels(25, 8, 26, 13);
            };
            c.fillAnywhere(Math.min(b[0], b[2]), Math.min(b[1], b[3]), Math.max(b[0], b[2]), Math.max(b[1], b[3]),
                    hot == Side.SILENT && PhoneConfig.silent ? 0xFFA0303A : 0xFFB4B4B4, 2);
        }
        float flash = PhoneShot.flash();
        if (flash > 0) {   // just took a screenshot
            Canvas f = c.overlay(4.5F);
            f.fill(0, 0, W, H, Math.round(flash * 200) << 24 | 0xFFFFFF, 1);
            f.flush();
        }
        hits = List.copyOf(c.hits);
        rightHits = List.copyOf(c.rightHits);
    }

    private static void drawPage(Canvas c, Page p) {
        switch (p) {
            case HOME -> HomeScreen.draw(c);
            case LIST -> drawList(c);
            case CHAT -> drawChat(c);
            case SETTINGS -> SettingsApp.draw(c);
            case PHOTOS -> PhotosApp.draw(c);
            case CALC -> CalcApp.draw(c);
            case NOTES -> NotesApp.draw(c);
            case CALLS -> CallsApp.draw(c);
            case CONTACTS -> ContactsApp.draw(c);
            case CAMERA -> CameraApp.draw(c);
            case PAINT -> PaintApp.draw(c);
            case GROUP -> GroupChat.draw(c);
            case SNAKE -> SnakeApp.draw(c);
            case TETRIS -> TetrisApp.draw(c);
            case FLAPPY -> FlappyApp.draw(c);
            case PONG -> PongApp.draw(c);
            case CROSSY -> CrossyApp.draw(c);
            case STORE -> AppStore.draw(c);
            case MINEFINDER -> MineFinder.draw(c);
            case SPOTIFY -> SpotifyApp.draw(c);
            case CRAFTMINE -> CraftMineApp.draw(c);
            case MAPS -> MapsApp.draw(c);
            case COMPASS -> CompassApp.draw(c);
            case HEALTH -> HealthApp.draw(c);
            case SERVER -> ServerApp.draw(c);
            case CLOCK -> ClockApp.draw(c);
            case CHESS -> ChessApp.draw(c);
            case BROWSER -> BrowserApp.draw(c);
            case CONNECT4 -> Connect4App.draw(c);
            case TICTACTOE -> TicTacToeApp.draw(c);
            case ADDON -> addon.draw(c);
        }
        if (GameKit.isGame(p) && p == page) GameKit.afterDraw(c);   // a game's banner shrinking away
    }

    /** A search box from y to y+13 across the screen, with a line under it at y+15. */
    static void searchBar(Canvas c, TextField f, float y) {
        float x0 = 4, y0 = y, x1 = W - 4, y1 = y + 13;
        boolean typing = field == f;
        c.round(x0, y0, x1, y1, 2, Theme.field, 2);   // over the page header, which reaches 2 pixels under it
        c.outline(x0, y0, x1, y1, typing ? Theme.accent : hover(x0, y0, x1, y1) ? Theme.mut : Theme.line, 3);
        f.drawLine(c, x0 + 5, y0 + 3, (int) (x1 - x0 - 10), typing, "Search", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        c.tap(x0, y0, x1, y1, p -> {
            keepFocus = true;
            focus(f);
            f.clickLine(p[0] - x0 - 5);
        });
        c.fill(0, y + 15, W, y + 16, Theme.line, 1);
    }

    static final TextField chatSearch = new TextField(false, 16);
    static long openWhenReady = -1;   // a chat being made (new group): open it once Essential lists it

    /** Height of the status bar (time, signal, battery) at the top of every screen. */
    static final int STATUS_H = 12;

    static boolean hover(float x0, float y0, float x1, float y1) {
        return mx >= x0 && mx < x1 && my >= y0 && my < y1;
    }

    static String clock() {
        return LocalTime.now().format(DateTimeFormatter.ofPattern(PhoneConfig.clock24 ? "HH:mm" : "h:mm", Locale.ENGLISH));
    }

    /** Time on the left, signal bars and a battery on the right, like a real status bar. */
    static void statusBar(Canvas c, int color) {
        c.text(clock(), 5, 3, color);
        c.tinted(Tex.BATTERY, W - 21, 3, 16, 8, color, 3);   // signal and battery
    }

    /** What the phone says after you do something ("Copied"...): a notification from the app you're in. */
    static void toast(String text) {
        Banners.feedback(HomeScreen.icon(appId()), ScreenTime.app(), text);
    }

    /** The home screen id of the app on the screen (its icon). */
    private static String appId() {
        if (LockScreen.locked || page == Page.HOME) return "settings";
        return switch (page) {
            case LIST, CHAT, GROUP -> "chat";
            case ADDON -> addon.id;
            default -> page.name().toLowerCase(java.util.Locale.ROOT);
        };
    }

    static boolean onHomeButton(float x, float y) {
        float[] b = homeButton();
        return x >= b[0] && x < b[2] && y >= b[1] && y < b[3];
    }

    /**
     * Where the home button is, in screen pixels (x0, y0, x1, y1): phone_hand.png texels x 14..17, y 28..29, under
     * the screen (texels x 9..22, y 3..26). Sideways it's to the right of the screen.
     */
    /** A spot on phone_hand.png (texels x0..x1, y0..y1) in screen pixels, like the home button. */
    static float[] texels(float x0, float y0, float x1, float y1) {
        float tx = HeldRender.SCREEN_TX, ty = HeldRender.SCREEN_TY;
        float a0 = (x0 - HeldRender.SCREEN_LEFT) / tx, a1 = (x1 - HeldRender.SCREEN_LEFT) / tx;
        float b0 = (y0 - HeldRender.SCREEN_TOP) / ty, b1 = (y1 - HeldRender.SCREEN_TOP) / ty;
        // sideways the phone's bottom is on the right, so its left edge is at the bottom
        return Phone.landscape() ? new float[]{b0 * W, (1 - a1) * H, b1 * W, (1 - a0) * H} : new float[]{a0 * W, b0 * H, a1 * W, b1 * H};
    }

    /** The side buttons: left top (notifications on/off), left middle and bottom (volume, for later), right (lock). */
    enum Side { SILENT, VOLUME_UP, VOLUME_DOWN, LOCK }

    private static float[] sideButton(Side s) {
        return switch (s) {   // phone_hand.png: 1 texel wide, the left ones at x 6, the right one at x 25
            case SILENT -> texels(5.5F, 4.5F, 7, 6.5F);   // phone_hand.png: left x 6 at y 5 (silent), 7..9 (up), 11..13 (down)
            case VOLUME_UP -> texels(5.5F, 6.5F, 7, 10.5F);
            case VOLUME_DOWN -> texels(5.5F, 10.5F, 7, 14.5F);
            case LOCK -> texels(25, 7.5F, 26.5F, 13.5F);   // right x 25 at y 8..12
        };
    }

    /** The side button at (x, y) in screen pixels, or null. */
    static Side sideButtonAt(float x, float y) {
        if (Float.isNaN(x)) return null;
        for (Side s : Side.values()) {
            float[] b = sideButton(s);
            if (x >= Math.min(b[0], b[2]) && x < Math.max(b[0], b[2]) && y >= Math.min(b[1], b[3]) && y < Math.max(b[1], b[3])) return s;
        }
        return null;
    }

    static void pressSide(Side s) {
        clickSound();
        switch (s) {
            case SILENT -> {   // notifications on / off (the button turns maroon while they're off)
                PhoneConfig.silent = !PhoneConfig.silent;
                PhoneConfig.save();
                Banners.system(Tex.NOTIFICATION, "Silent Mode", PhoneConfig.silent ? "On" : "Off");   // the phone's switch, not the app on screen
            }
            case LOCK -> PhoneShot.lockDown();   // locks when let go; held 2 s takes a screenshot instead
            case VOLUME_UP -> ControlCentre.volumeStep(1);
            case VOLUME_DOWN -> ControlCentre.volumeStep(-1);
        }
    }

    static float[] homeButton() {
        return texels(14, 28, 18, 30);
    }

    static void home() {
        clickSound();
        if (LockScreen.locked) {
            LockScreen.unlock();
            return;
        }
        setFocus(false);
        if (ControlCentre.isOpen()) {   // the home button puts Control Centre away first
            ControlCentre.close();
            return;
        }
        if (page == Page.HOME) {   // home button on the home screen: closes a folder, leaves edit mode, or back to the first page
            if (!HomeScreen.back()) HomeScreen.firstPage();
            return;
        }
        slideAway(page, false);   // the app slides up, uncovering the home screen
        open(Page.HOME);
    }

    static FormattedCharSequence bold(String s) {
        return Component.literal(s).withStyle(ChatFormatting.BOLD).getVisualOrderText();
    }

    static String fit(Canvas c, String s, float room) {
        if (c.width(s) <= room) return s;
        String dots = "..";
        int end = s.length();
        while (end > 0 && c.width(s.substring(0, end) + dots) > room) end--;
        return s.substring(0, end) + dots;
    }

    static List<String> wrap(String text, int width) {
        return wrap(text, width, false);
    }

    /** Lines that fit {@code width}, measured in bold when {@code bold} (bold is a pixel wider per letter). */
    static List<String> wrap(String text, int width, boolean bold) {
        String k = width + (bold ? "b|" : "|") + text;
        List<String> cached = wrapCache.get(k);
        if (cached != null) return cached;
        List<String> lines = new ArrayList<>();
        for (FormattedText ft : Minecraft.getInstance().font.getSplitter().splitLines(text, width, bold ? Style.EMPTY.withBold(true) : Style.EMPTY)) lines.add(Platform.P.plain(ft));
        if (lines.isEmpty()) lines.add("");
        if (wrapCache.size() > 2000) wrapCache.clear();
        wrapCache.put(k, lines);
        return lines;
    }

    /** Lines of a message with emojis in it, worked out once (it's asked for every frame). */
    private static List<String> wrapEmoji(Canvas c, String text, int width) {
        String k = "e" + width + "|" + text;
        List<String> lines = wrapCache.get(k);
        if (lines == null) {
            if (wrapCache.size() > 2000) wrapCache.clear();
            wrapCache.put(k, lines = Emoji.wrap(c, text, width, Emoji.BUBBLE));
        }
        return lines;
    }

    /**
     * App icon size in phone pixels. Icons are 16 icon-pixels and keep the same size on the phone whatever the
     * text size (smaller text means more phone pixels, so the icon takes more of them).
     */
    static float icon() {
        return 16F * Math.min(W, H) / BASE_W;   // same real size at every text size (its own pixel grid, drawn without snapping)
    }

    /** Minecraft's button click, for opening apps and the home button. */
    static void clickSound() {
        Sfx.play("ui.button.click", 1.0F, 0.25F);   // the game's own button volume
    }

    // ---- chat list

    private static void drawList(Canvas c) {
        int top = 46, bottom = H - 2, row = 22;
        listScroll = Math.round(listScroll);
        c.fill(0, 0, W, H, Theme.bg, 0);
        statusBar(c, Theme.txt);
        c.text(bold("Messages"), 5, 16, Theme.txt, 1);
        if (EssentialBridge.status == EssentialBridge.Status.READY) {   // new chat or group
            boolean nh = hover(W - 16, 12, W - 2, 28);
            c.tinted(Tex.NEW_NOTE, W - 13, 16, 8, 8, nh ? Theme.dark(Theme.accent) : Theme.accent, 3);
            c.hit(W - 17, 11, W, 28, p -> {
                open(Page.CONTACTS);
                ContactsApp.startPicker(-1, null);
            });
        }
        List<Chat> chats = EssentialBridge.chats;
        if (!chats.isEmpty() || !chatSearch.get().isEmpty()) {
            searchBar(c, chatSearch, 29);
            String q = chatSearch.get().trim().toLowerCase(Locale.ROOT);
            if (!q.isEmpty()) {
                List<Chat> found = new ArrayList<>();
                for (Chat ch : chats) if (ch.title().toLowerCase(Locale.ROOT).contains(q)) found.add(ch);
                chats = found;
                if (found.isEmpty()) c.text("No results", Math.round((W - c.width("No results")) / 2F), 70, Theme.mut);
            }
        } else {
            top = 30;
        }
        listScroll = Math.max(0, Math.min(listScroll, Math.max(0, chats.size() * row - (bottom - top))));
        if (chats.isEmpty() && chatSearch.get().isEmpty()) {
            String msg = EssentialBridge.status == EssentialBridge.Status.MISSING ? "Essential chat isn't available" : "No chats yet";
            List<String> lines = wrap(msg, W - 12);
            for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), (W - c.width(lines.get(i))) / 2F, 70 + i * 10, Theme.mut);
        }
        c.clip(top, bottom);
        float y = top - listScroll;
        for (Chat ch : chats) {
            if (y + row > top && y < bottom) {
                if (my >= top && my < bottom && hover(0, y, W, y + row)) c.round(2, y, W - 2, y + row - 1, 1, Theme.hover, 1);
                c.face(People.skin(ch.face()), 4, y + 3, 16, 2);
                if (!ch.group()) {   // online / offline badge on the face's corner
                    Boolean on = EssentialBridge.online(ch.with());
                    if (on != null) c.image(on ? Tex.ONLINE : Tex.OFFLINE, 15, y, 8, 8, 4);   // top right of the head
                }
                float room = W - 27 - (ch.unread() > 0 ? 10 : 0);
                c.text(fit(c, ch.title(), room), 24, y + 2, Theme.txt);
                boolean empty = ch.preview().isEmpty();
                String preview = empty ? (ch.id() < 0 ? "Say hi" : "No messages yet") : ch.preview();
                Emoji.drawFit(c, preview, 24, y + 12, room, ch.unread() > 0 ? Theme.txt : empty ? Theme.fnt : Theme.mut);
                if (ch.unread() > 0) c.image(Tex.NOTIFICATION, W - 11, y + 7, 8, 8, 4);
                c.fill(24, y + row - 1, W - 3, y + row, Theme.line, 2);
                c.hit(0, y, W, y + row, p -> openChat(ch));
            }
            y += row;
        }
        c.noClip();
        scrollbar(c, top, bottom, listScroll, Math.max(0, chats.size() * row - (bottom - top)), v -> listScroll = v);
    }

    // ---- one chat

    static void backButton(Canvas c, String label, Runnable action) {
        float w = 10 + (label == null ? 0 : c.width(label) + 2);
        boolean hot = hover(0, 12, w + 4, 30);
        int color = hot ? Theme.dark(Theme.accent) : Theme.accent;
        c.tinted(Tex.ARROW_LEFT, 2, 17, 8, 8, color, 3);   // bottom lined up with the text's
        if (label != null) c.text(label, 11, 18, color);
        c.hit(0, 12, Math.max(22, w + 4), 31, p -> action.run());
    }

    private static void drawChat(Canvas c) {
        if (selected != null && !messages.contains(selected)) selected = null;   // deleted meanwhile
        boolean bar = selected == null && (replyTo != null || editing != null);
        int msgTop = 33, msgBottom = selected != null ? H - 33 : bar ? H - 31 : H - 20, inY0 = H - 17, inY1 = H - 3;
        List<BubbleHit> hits = new ArrayList<>();
        c.fill(0, 0, W, H, Theme.bg, 0);
        statusBar(c, Theme.txt);
        Chat ch = chat();
        backButton(c, null, () -> open(Page.LIST));
        if (ch != null) {
            c.face(People.skin(ch.face()), 12, 14, 16, 2);
            float room = W - 32;
            if (ch.group()) {   // tap the name for the group's info
                boolean gh = hover(24, 12, W, 31);
                c.text(fit(c, ch.title(), room), 30, 14, gh ? Theme.accent : Theme.txt);
                String sub = ch.members().size() + " members";
                c.text(sub, 30, 23, Theme.mut);
                c.tinted(Tex.SMALL_ARROW_RIGHT, 31 + c.width(sub), 23, 8, 8, Theme.mut, 3);
                long gid = ch.id();
                c.hit(24, 12, W, 31, p -> GroupChat.open(gid));
            } else {
                Boolean on = EssentialBridge.online(ch.with());
                String state = on == null ? "" : on ? " online" : "";
                String name = fit(c, ch.title(), room - c.width(state));
                c.text(name, 30, 18, Theme.txt);
                if (!state.isEmpty()) c.text(state, 30 + c.width(name), 18, 0xFF4FC22A);
            }
        }
        c.fill(0, 31, W, 32, Theme.line, 1);
        chatScroll = Math.round(chatScroll);

        // messages, laid out from the bottom up
        int textW = W - 26;
        record Block(Msg m, List<String> lines, String label, float h, String under, String quote, String status, MineFinder.Tag mf, List<Identifier> big) {
        }
        List<Block> blocks = new ArrayList<>(messages.size());
        float total = 0;
        for (int i = 0; i < messages.size(); i++) {
            Msg m = messages.get(i);
            MineFinder.Tag mf = MineFinder.parse(m.text());
            if (mf != null) {   // MineFinder: a short status line, or a request bubble with buttons
                String st = MineFinder.statusLine(m, mf);
                if (st != null) {
                    if (!st.isEmpty()) {
                        blocks.add(new Block(m, List.of(), null, 13, null, null, st, mf, null));
                        total += 13;
                    }
                    continue;
                }
                List<String> lines = wrap(MineFinder.requestText(m), textW);
                float h = lines.size() * 9 + 5 + 3 + (MineFinder.requestButtons(mf) != null ? 16 : 0);
                blocks.add(new Block(m, lines, null, h, null, null, null, mf, null));
                total += h;
                continue;
            }
            String label = null;
            if (ch != null && ch.group() && !m.mine() && (i == 0 || !Objects.equals(messages.get(i - 1).sender(), m.sender()))) {
                label = People.name(m.sender());
            }
            List<Identifier> big = m.media().isEmpty() ? Emoji.big(m.text()) : null;   // just 1-3 emojis: big, no bubble
            boolean emo = big == null && Emoji.has(m.text());   // emojis in the text: taller lines, so they're bigger
            List<String> lines = !m.media().isEmpty() || big != null ? List.of()
                    : emo ? wrapEmoji(c, m.text(), textW) : wrap(m.text().isEmpty() ? " " : m.text(), textW);
            float body = big != null ? BIG_EMOJI + 2 : m.media().isEmpty() ? lines.size() * (emo ? EMOJI_LINE : 9) + 5 : picturesHeight(m);
            String under = m.edited() ? "Edited" : null;
            String quote = m.replyTo() >= 0 ? quoteOf(m.replyTo()) : null;
            float h = body + (label != null ? 10 : 0) + (quote != null ? 10 : 0) + 3 + (under != null ? 11 : 0);
            blocks.add(new Block(m, lines, label, h, under, quote, null, null, big));
            total += h;
        }
        float view = msgBottom - msgTop;
        float max = Math.max(0, total - view + 3);
        chatScroll = Math.max(0, Math.min(chatScroll, max));
        if (chatId >= 0 && !messages.isEmpty() && chatScroll >= max - 4 && Util.getMillis() - openedAt > 500) {
            History.wantOlder(chatId, messages.get(0).id());
        }
        if (messages.isEmpty()) {
            String s = EssentialBridge.status == EssentialBridge.Status.MISSING ? "Essential chat isn't available"
                    : pendingSend != null ? "Starting chat..." : chatId < 0 ? "Say hi!" : "No messages yet";
            List<String> lines = wrap(s, W - 12);
            for (int i = 0; i < lines.size(); i++) c.text(lines.get(i), (W - c.width(lines.get(i))) / 2F, H / 2F + i * 10, Theme.mut);
        }
        c.clip(msgTop, msgBottom);
        float bottom = msgBottom - 3 + chatScroll;
        for (int i = blocks.size() - 1; i >= 0; i--) {
            Block b = blocks.get(i);
            float top = bottom - b.h + 3;
            if (bottom < msgTop) break;
            if (top < msgBottom && b.status != null) {   // MineFinder status line
                String st = fit(c, b.status, W - 10);
                c.text(st, (W - c.width(st)) / 2F, top + 1, Theme.mut);
            } else if (top < msgBottom && b.mf != null) {   // MineFinder request: bubble, then Accept / Decline / Open
                int bw = 0;
                for (String l : b.lines) bw = Math.max(bw, c.width(l));
                bw += 8;
                float bh = b.lines.size() * 9 + 5, y = top;
                float x0 = b.m.mine() ? W - 4 - bw : 4;
                c.tinted(Tex.BUBBLE, x0, y, bw, bh, b.m.mine() ? Theme.bubble : Theme.card, 1);
                int ink = b.m.mine() ? Theme.onAccent : Theme.txt;
                for (int l = 0; l < b.lines.size(); l++) c.text(b.lines.get(l), x0 + 4, y + 3 + l * 9, ink);
                String[] btns = MineFinder.requestButtons(b.mf);
                if (btns != null) {
                    float by = y + bh + 2, bx = b.m.mine() ? W - 4 : 4;
                    for (int k = 0; k < btns.length; k++) {
                        String l = btns[k];
                        float w = c.width(l) + 10;
                        float x = b.m.mine() ? bx - w : bx;
                        boolean primary = k == 0, hot = hover(x, by, x + w, by + 12);
                        c.round(x, by, x + w, by + 12, 2, primary ? (hot ? Theme.dark(Theme.accent) : Theme.accent) : hot ? Theme.hover : Theme.card, 2);
                        c.text(l, x + 5, by + 2, primary ? 0xFFFFFFFF : Theme.txt);
                        String id = b.mf.id();
                        boolean chess = b.mf.app().equals("ch");
                        Addons.AddonApp add = Addons.byId(b.mf.app());
                        c.hit(x, by, x + w, by + 12, p -> {
                            if (chess) ChessOnline.button(id, l);
                            else if (add != null) add.chatButton(id, l);
                            else MineFinder.button(id, l);
                        });
                        bx = b.m.mine() ? x - 3 : x + w + 3;
                    }
                }
            } else if (top < msgBottom) {
                float y = top;
                if (b.label != null) {
                    if (b.m.sender() != null) c.face(People.skin(b.m.sender()), 5, y - 0.5F, 8, 2);   // their head beside the name
                    c.text(fit(c, b.label, W - 20), 15, y, Theme.mut);
                    y += 10;
                }
                if (b.under != null) {   // "Edited", 1px under the bubble or picture frame
                    c.text(b.under, b.m.mine() ? W - 4 - c.width(b.under) : 4, bottom - 9, Theme.mut);
                }
                if (b.quote != null) {   // the message this one replies to
                    String q = fit(c, b.quote, W - 16);
                    float qw = Emoji.has(b.quote) ? Math.min(W - 16, Emoji.width(c, b.quote)) : c.width(q);
                    float qx = b.m.mine() ? W - 6 - qw : 8;
                    c.fill(qx - 3, y, qx - 2, y + 8, Theme.accent, 2);
                    Emoji.drawFit(c, b.quote, qx, y, W - 16, Theme.mut);   // emojis as pictures
                    y += 10;
                }
                if (!b.m.media().isEmpty()) {
                    float ph = picturesHeight(b.m), pw = pictureWidth();
                    float px0 = b.m.mine() ? W - 4 - pw : 4;
                    if (b.m.equals(selected)) c.outline(px0 - 2, y - 2, px0 + pw + 2, y + ph + 2, Theme.accent, 3);
                    hits.add(new BubbleHit(px0, y, px0 + pw, y + ph, b.m));
                    drawPictures(c, b.m, y);
                    holdToSelect(c, px0, y, px0 + pw, y + ph, b.m);
                    bottom = top - 3;
                    continue;
                }
                if (b.big != null) {   // just emojis: big, no bubble
                    float ew = b.big.size() * (BIG_EMOJI + 2) - 2, ex = b.m.mine() ? W - 4 - ew : 4;
                    if (b.m.equals(selected)) c.outline(ex - 2, y - 1, ex + ew + 2, y + BIG_EMOJI + 1, Theme.accent, 2);
                    c.exact(true);
                    for (int k = 0; k < b.big.size(); k++) c.image(b.big.get(k), ex + k * (BIG_EMOJI + 2), y, BIG_EMOJI, BIG_EMOJI, 2);
                    c.exact(false);
                    hits.add(new BubbleHit(ex, y, ex + ew, y + BIG_EMOJI, b.m));
                    holdToSelect(c, ex, y, ex + ew, y + BIG_EMOJI, b.m, null);
                    bottom = top - 3;
                    continue;
                }
                boolean emojis = Emoji.has(b.m.text());
                int bw = 0;
                for (String l : b.lines) bw = Math.max(bw, emojis ? (int) Math.ceil(Emoji.width(c, l, Emoji.BUBBLE)) : c.width(l));
                bw += 8;
                float bh = b.lines.size() * (emojis ? EMOJI_LINE : 9) + 5;
                float x0 = b.m.mine() ? W - 4 - bw : 4;
                int bubble = b.m.mine() ? Theme.bubble : Theme.card;
                // the bubble texture stretched to fit: corners kept, edges and middle stretched
                c.tinted(Tex.BUBBLE, x0, y, bw, bh, bubble, 1);   // the bubble texture stretched to fit
                if (b.m.equals(selected)) c.outline(x0 - 1, y - 1, x0 + bw + 1, y + bh + 1, Theme.accent, 2);
                int ink = b.m.mine() ? Theme.onAccent : Theme.txt;
                List<int[]> links = Links.find(b.m.text());
                if (emojis) for (int l = 0; l < b.lines.size(); l++)   // :name: as pictures
                    Emoji.draw(c, b.lines.get(l), x0 + 4, y + 3 + l * EMOJI_LINE + (EMOJI_LINE - 9) / 2F + 1, ink, Emoji.BUBBLE);
                else if (links.isEmpty()) for (int l = 0; l < b.lines.size(); l++) c.text(b.lines.get(l), x0 + 4, y + 3 + l * 9, ink);
                else {   // web links underlined; tap one to open it in Browser
                    int[] starts = Links.starts(b.m.text(), b.lines);
                    int link = b.m.mine() ? Theme.onAccent : Theme.accent;
                    for (int l = 0; l < b.lines.size(); l++) Links.line(c, b.lines.get(l), starts[l], links, x0 + 4, y + 3 + l * 9, ink, link);
                }
                if (!emojis && b.m.text().indexOf('@') >= 0) {   // @mentions of members: a chip behind the name (stronger when it's you)
                    Chat here = chat();
                    List<int[]> ms = here != null && here.group() ? Mentions.find(b.m.text(), here.members()) : List.of();
                    if (!ms.isEmpty()) {
                        int[] starts = Links.starts(b.m.text(), b.lines);
                        String meAt = EssentialBridge.me != null ? "@" + People.name(EssentialBridge.me) : null;
                        for (int l = 0; l < b.lines.size(); l++) {
                            String line = b.lines.get(l);
                            for (int[] r : ms) {
                                int a0 = Math.max(0, r[0] - starts[l]), a1 = Math.min(line.length(), r[1] - starts[l]);
                                if (a1 <= a0) continue;
                                float mx = x0 + 4 + c.width(line.substring(0, a0)), mw = c.width(line.substring(a0, a1));
                                boolean you = b.m.text().substring(r[0], r[1]).equalsIgnoreCase(meAt);
                                int chip = you ? (b.m.mine() ? 0x66FFFFFF : (Theme.accent & 0xFFFFFF) | 0x99000000) : (ink & 0xFFFFFF) | 0x2E000000;
                                c.fill(mx - 1, y + 2 + l * 9, mx + mw + 1, y + 11 + l * 9, chip, 2);
                            }
                        }
                    }
                }
                hits.add(new BubbleHit(x0, y, x0 + bw, y + bh, b.m));
                holdToSelect(c, x0, y, x0 + bw, y + bh, b.m, links.isEmpty() ? null : b.lines);
            }
            bottom = top - 3;
        }
        c.noClip();
        bubbles = hits;
        final float maxScroll = max;
        scrollbar(c, msgTop, msgBottom, maxScroll - chatScroll, maxScroll, v -> chatScroll = maxScroll - v);
        if (selected != null) {   // tap anywhere in the messages to put the actions away
            c.hit(0, msgTop, W - 5, msgBottom, p -> {
                if (bubbleAt(p[0], p[1]) == null) selected = null;
            });
            actions(c);
            return;
        }
        if (bar) {   // replying to / editing a message
            float by = H - 30;
            c.fill(0, by - 1, W, by, Theme.line, 1);
            String what = editing != null ? "Editing message" : "Reply to " + (replyTo.mine() ? "yourself" : People.name(replyTo.sender())) + ": " + replyTo.text();
            c.fill(4, by + 2, 5, by + 10, Theme.accent, 2);
            c.text(fit(c, what, W - 20), 8, by + 2, Theme.mut);
            boolean xh = hover(W - 12, by, W, by + 11);
            c.text("x", W - 9, by + 1, xh ? Theme.txt : Theme.mut);
            c.hit(W - 13, by - 1, W, by + 11, p -> {
                if (editing != null) input.set("");
                replyTo = editing = null;
            });
        }

        // input row: photo button, text box, send button
        float bx0 = chatId >= 0 ? 17 : 3, bx1 = W - 17;
        if (chatId >= 0) {
            boolean ph = hover(2, inY0, 15, inY1);
            c.tinted(Tex.PHOTO, 4, inY0 + 3, 8, 8, ph ? Theme.dark(Theme.accent) : Theme.accent, 3);
            c.hit(1, inY0 - 1, 16, inY1 + 1, p -> {
                long id = chatId;
                open(Page.PHOTOS);
                PhotosApp.open(id);
            });
        }
        boolean inHot = hover(bx0, inY0, bx1, inY1);
        c.round(bx0, inY0, bx1, inY1, 2, Theme.field, 1);
        c.outline(bx0, inY0, bx1, inY1, field == input ? Theme.accent : inHot ? Theme.mut : Theme.line, 2);
        float tx = bx0 + 5;
        int avail = (int) (bx1 - bx0 - 10 - (Emoji.all().isEmpty() ? 0 : 11));
        boolean typing = field == input;
        input.drawLine(c, tx, inY0 + 3, avail, typing, "Message", Theme.txt, Theme.fnt, Canvas.lerp(Theme.field, Theme.accent, 0.55F));
        final float boxX = tx;
        c.tap(bx0, inY0, bx1, inY1, p -> {
            keepFocus = true;
            focus(input);
            input.clickLine(p[0] - boxX);
        });
        if (!Emoji.all().isEmpty()) {   // the emoji button, inside the box on the right: opens the picker
            float ex = bx1 - 12, ey = inY0 + 2;
            boolean eh = hover(ex - 1, inY0, bx1, inY1);
            Identifier face = Emoji.all().values().iterator().next();
            c.exact(true);
            c.image(face, ex, ey, 9, 9, 3);
            c.exact(false);
            if (eh || emojiPicker) c.outline(ex - 1, ey - 1, ex + 10, ey + 10, emojiPicker ? Theme.accent : Theme.mut, 4);
            c.hit(ex - 1, inY0, bx1, inY1, p -> {
                keepFocus = true;
                emojiPicker = !emojiPicker;
                pickerScroll = 0;
                focus(input);
            });
        }
        if (emojiPicker && !Emoji.all().isEmpty()) emojiPicker(c, bx0, bx1, inY0);
        // typing ":lo": matching emojis to pick from, above the box
        String emojiTyped = typing && !emojiPicker ? Emoji.typing(input) : null;
        List<String> emojiMatches = emojiTyped != null ? Emoji.suggest(emojiTyped) : List.of();
        if (!emojiMatches.isEmpty()) {
            Canvas o = c.overlay(0.8F);
            float rh = 22, py1 = inY0 - 2, py0 = py1 - emojiMatches.size() * rh - 2;   // emojis twice their old size
            o.round(bx0, py0, bx1, py1, 2, Theme.card, 1);
            o.outline(bx0, py0, bx1, py1, Theme.line, 2);
            float ry = py0 + 1;
            for (String n : emojiMatches) {
                if (hover(bx0, ry, bx1, ry + rh)) o.fill(bx0 + 1, ry, bx1 - 1, ry + rh, Theme.hover, 2);
                o.exact(true);
                o.image(Emoji.get(n), bx0 + 3, ry + 2, 18, 18, 3);
                o.exact(false);
                o.text(fit(o, ":" + n + ":", bx1 - bx0 - 27), bx0 + 24, ry + 7, Theme.txt);
                o.hit(bx0, ry, bx1, ry + rh, p -> {
                    keepFocus = true;
                    Emoji.complete(input, n);
                });
                ry += rh;
            }
            o.flush();
        }
        // typing @ in a group: its members to pick from, above the box
        Chat here = typing ? chat() : null;
        if (here != null && here.group()) {
            List<UUID> who = Mentions.suggest(here, Mentions.typing(input));
            if (!who.isEmpty()) {
                Canvas o = c.overlay(0.8F);   // in front of the bubbles and their text
                float rh = 13, py1 = inY0 - 2, py0 = py1 - who.size() * rh - 2;
                o.round(bx0, py0, bx1, py1, 2, Theme.card, 1);
                o.outline(bx0, py0, bx1, py1, Theme.line, 2);
                float ry = py0 + 1;
                for (UUID u : who) {
                    boolean h = hover(bx0, ry, bx1, ry + rh);
                    if (h) o.fill(bx0 + 1, ry, bx1 - 1, ry + rh, Theme.hover, 2);
                    o.face(People.skin(u), bx0 + 3, ry + 2.5F, 8, 3);
                    o.text(fit(o, "@" + People.name(u), bx1 - bx0 - 18), bx0 + 14, ry + 3, Theme.txt);
                    o.hit(bx0, ry, bx1, ry + rh, p -> {
                        keepFocus = true;
                        Mentions.complete(input, u);
                    });
                    ry += rh;
                }
                o.flush();
            }
        }
        // send: a round button with an up arrow, dimmed while there's nothing to send
        boolean canSend = !input.get().isBlank();
        boolean sh = canSend && hover(W - 15, inY0, W - 2, inY1);
        // send: your 8x8 button as drawn (a little darker under the mouse, dimmed while there's nothing to send)
        c.tinted(Tex.SEND, W - 12, inY0 + 3, 8, 8, canSend ? (sh ? 0xFFD0D0D0 : 0xFFFFFFFF) : 0xFF8A8A8A, 3);
        c.gesture(W - 16, inY0 - 1, W, inY1 + 1, new Canvas.Gesture() {
            @Override
            public void press(float[] p) {
                keepFocus = field == input;
            }

            @Override
            public void release(float[] p) {
                if (p != null && p[0] >= W - 16 && p[1] >= inY0 - 1 && p[1] < inY1 + 1) send();
            }
        });
    }

    /** "Name: text" of the message a reply points at (or a stand-in if it isn't loaded). */
    private static String quoteOf(long id) {
        for (Msg m : messages) {
            if (m.id() == id) {
                String who = m.mine() ? "You" : People.name(m.sender());
                String t = m.media().isEmpty() ? m.text() : "Picture";
                return who + ": " + t.replace('\n', ' ');
            }
        }
        return "Earlier message";
    }

    private static Msg bubbleAt(float x, float y) {
        for (BubbleHit b : bubbles) if (x >= b.x0 && x < b.x1 && y >= b.y0 && y < b.y1) return b.m;
        return null;
    }

    private static void select(Msg m) {
        selected = m;
        confirmDelete = false;
        setFocus(false);
        clickSound();
    }

    /** Hold a message (about half a second, without moving) to get its actions, like a real phone. */
    private static void holdToSelect(Canvas c, float x0, float y0, float x1, float y1, Msg m) {
        holdToSelect(c, x0, y0, x1, y1, m, null);
    }

    /** {@code lines}: the message's wrapped text when it has links (a quick tap on one opens it). */
    private static void holdToSelect(Canvas c, float x0, float y0, float x1, float y1, Msg m, List<String> lines) {
        c.gesture(x0, y0, x1, y1, new Canvas.Gesture() {
            long at;
            float px, py;
            boolean moved, fired;

            @Override
            public void press(float[] p) {
                at = Util.getMillis();
                px = p[0];
                py = p[1];
                moved = fired = false;
            }

            @Override
            public void move(float[] p) {
                if (Math.abs(p[0] - px) > 2 || Math.abs(p[1] - py) > 2) moved = true;
                if (!fired && !moved && Util.getMillis() - at >= 450) {
                    fired = true;
                    select(m);
                }
            }

            @Override
            public void release(float[] p) {
                if (!fired && lines != null && p != null && !moved) {   // a quick tap on a link opens it
                    List<int[]> found = Links.find(m.text());
                    String url;
                    if (Emoji.has(m.text())) {   // emojis move the words about: a tap anywhere on it opens its (first) link
                        url = found.isEmpty() ? null : m.text().substring(found.get(0)[0], found.get(0)[1]);
                        if (url != null && url.regionMatches(true, 0, "www.", 0, 4)) url = "https://" + url;
                    } else url = Links.at(m.text(), lines, found, x0 + 4, y0 + 3, p[0], p[1]);
                    if (url != null) {
                        BrowserApp.openLink(url);
                        return;
                    }
                }
                if (!fired && !m.media().isEmpty() && p != null && !moved) {   // a quick tap on a picture opens it
                    float yy = y0;
                    for (String id : m.media()) {
                        float h = pictureHeight(id);
                        if (p[1] < yy + h + 2) {
                            open(Page.PHOTOS);
                            PhotosApp.viewRemote(id);
                            return;
                        }
                        yy += h + 2;
                    }
                }
            }
        });
    }

    /** Reply / Copy / Edit / Delete for the chosen message, where the message box usually is. */
    private static void actions(Canvas c) {
        Msg m = selected;
        float y0 = H - 32;
        c.fill(0, y0, W, y0 + 1, Theme.line, 1);
        List<String> labels = new ArrayList<>();
        labels.add("Reply");
        if (!m.text().isEmpty() && m.media().isEmpty()) labels.add("Copy");
        if (m.mine() && m.plain()) labels.add("Edit");
        if (m.mine()) labels.add(confirmDelete ? "Sure?" : "Delete");
        for (int i = 0; i < labels.size(); i++) {
            String l = labels.get(i);
            float x = i % 2 == 0 ? 6 : W / 2F + 2, y = y0 + 4 + (i / 2) * 14;
            boolean danger = l.equals("Delete") || l.equals("Sure?");
            int color = danger ? 0xFFE0333F : Theme.accent;
            float x1 = i % 2 == 0 ? W / 2F : W - 2;
            boolean hot = hover(x - 3, y - 2, x1, y + 11);
            c.text(l, x, y, hot ? Theme.dark(color) : color);
            c.hit(x - 3, y - 2, x1, y + 11, p -> {
                switch (l) {
                    case "Reply" -> {
                        replyTo = m;
                        editing = null;
                        selected = null;
                        focus(input);
                    }
                    case "Copy" -> {
                        Minecraft.getInstance().keyboardHandler.setClipboard(m.text());
                        toast("Copied");
                        selected = null;
                    }
                    case "Edit" -> {
                        editing = m;
                        replyTo = null;
                        selected = null;
                        input.set(m.text());
                        focus(input);
                    }
                    case "Delete" -> confirmDelete = true;
                    default -> {   // "Sure?"
                        EssentialBridge.deleteMessage(chatId, m.id());
                        selected = null;
                        confirmDelete = false;
                    }
                }
            });
        }
    }

    /**
     * A thin scroll bar on the right edge for a list that scrolls ({@code max} > 0); drag it to scroll.
     * {@code scroll} counts from the top of the list.
     */
    static void scrollbar(Canvas c, float top, float bottom, float scroll, float max, java.util.function.Consumer<Float> set) {
        if (max <= 0.5F || bottom - top < 12) return;
        float track = bottom - top - 2;
        float thumb = Math.max(8, track * track / (track + max));
        float y = Math.round(top + 1 + (track - thumb) * Math.max(0, Math.min(1, scroll / max)));
        // your 4x8 scroll bar exactly as drawn, ends kept and the middle stretched
        float y1 = y + Math.round(thumb);
        c.slice(Tex.SCROLL_BAR, 4, 8, 0, 0, 4, 8, 1, 1, 1, 1, W - 4, y, W, y1, 1, -1, 8);
        float thumbH = thumb;
        c.drag(W - 5, top, W, bottom, p -> {
            float f = (p[1] - top - 1 - thumbH / 2) / Math.max(1, track - thumbH);
            set.accept(Math.round(Math.max(0, Math.min(1, f)) * max) * 1F);
        });
    }

    private static float pictureWidth() {
        return Math.min(W - 30, 72);
    }

    private static float pictureHeight(String mediaId) {
        float w = pictureWidth();
        Images.Tex t = Images.remote(mediaId, Images.CHAT);
        float h = t == null ? w * 0.6F : w * t.h() / (float) t.w();
        return Math.max(12, Math.min(h, w * 1.4F));
    }

    private static float picturesHeight(Msg m) {
        float h = 0;
        for (String id : m.media()) h += pictureHeight(id) + 2;
        return h - 2;
    }

    /** Pictures in a chat: rounded-off thumbnails, tap one to see it full screen. */
    private static void drawPictures(Canvas c, Msg m, float y) {
        float w = pictureWidth();
        float x0 = m.mine() ? W - 4 - w : 4;
        for (String id : m.media()) {
            float h = pictureHeight(id);
            Images.Tex t = Images.remote(id, Images.CHAT);
            c.tinted(Tex.BUBBLE, x0 - 1, y - 1, w + 2, h + 2, m.mine() ? Theme.bubble : Theme.card, 1);
            if (t != null) {
                c.image(t.id(), x0, y, x0 + w, y + h, 0, 0, 1, 1, 2);
            } else {
                String s = Images.failed("m" + Images.CHAT + ":" + id) ? "Picture" : "Loading...";
                c.text(fit(c, s, w - 4), x0 + (w - c.width(fit(c, s, w - 4))) / 2, y + h / 2 - 4, m.mine() ? Theme.onAccent : Theme.mut);
            }
            y += h + 2;
        }
    }

    // ------------------------------------------------------------------ input

    private static boolean keepFocus;

    /** Left button pressed with the cursor on the screen at phone pixels (x, y). */
    static void press(float x, float y, int button) {
        if (button == InputConstants.MOUSE_BUTTON_RIGHT && page == Page.CHAT && !LockScreen.locked) {   // right-click a message: its actions
            Msg m = bubbleAt(x, y);
            if (m != null) select(m);
            return;
        }
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) {   // right-click spots (removing a wallpaper...)
            for (int i = rightHits.size() - 1; i >= 0; i--) {
                Canvas.Hit h = rightHits.get(i);
                if (!h.contains(x, y)) continue;
                active = h.gesture();   // so it can be dragged too
                active.press(new float[]{x, y});
                saveIfChanged();
                break;
            }
            return;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return;
        keepFocus = false;
        for (int i = hits.size() - 1; i >= 0; i--) {   // last drawn is on top
            Canvas.Hit h = hits.get(i);
            if (!h.contains(x, y)) continue;
            active = h.gesture();
            active.press(new float[]{x, y});
            break;
        }
        if (!keepFocus) setFocus(false);   // clicking anything but the text box ends typing
    }

    /** Mouse button let go; {@code p} is where on the phone (null if off it). */
    static void release(float[] p) {
        Canvas.Gesture g = active;
        active = null;
        if (g != null) {
            g.release(p);
            saveIfChanged();
        }
    }

    static boolean pressing() {
        return active != null;
    }

    static void saveIfChanged() {
        if (settingsChanged && active == null) {
            settingsChanged = false;
            PhoneConfig.save();
        }
    }

    static void clickOutside() {
        setFocus(false);
    }

    static void scroll(double amount) {
        switch (page) {
            case LIST -> listScroll -= (float) amount * 11;
            case CHAT -> {
                if (emojiPicker && my >= pickerTop && my <= pickerBottom) pickerScroll = Math.max(0, Math.min(pickerMax, pickerScroll - (float) amount * 22));
                else chatScroll += (float) amount * 11;
            }
            case SETTINGS -> SettingsApp.scroll(amount);
            case PHOTOS -> PhotosApp.scroll(amount);
            case NOTES -> NotesApp.scroll(amount);
            case CALLS -> CallsApp.scroll(amount);
            case CONTACTS -> ContactsApp.scroll(amount);
            case GROUP -> GroupChat.scroll(amount);
            case STORE -> AppStore.scroll(amount);
            case MINEFINDER -> MineFinder.scroll(amount);
            case CHESS -> ChessApp.scroll(amount);
            case CRAFTMINE -> CraftMineApp.scroll(amount);
            case CAMERA -> CameraApp.scroll(amount);
            case MAPS -> MapsApp.scroll(amount);
            case SERVER -> ServerApp.scroll(amount);
            case CLOCK -> ClockApp.scroll(amount);
            case PAINT -> PaintApp.scroll(amount);
            case BROWSER -> BrowserApp.scroll(amount);
            case ADDON -> addon.scroll(amount);
            default -> {
            }
        }
    }

    /** A key while a text box is focused. */
    static void key(KeyEvent e) {
        if (field == GameKit.KEYS) GameKit.key(e);   // the open game has the keyboard
        else if (field == BrowserApp.KEYS) BrowserApp.key(e);   // the web page has it
        else if (field != null) field.key(e);
    }

    static void typed(int codepoint) {
        if (field == BrowserApp.KEYS) BrowserApp.typed(codepoint);
        else if (field != null && field != GameKit.KEYS) field.typed(codepoint);
    }

    static void send() {
        String text = input.get().trim();
        if (text.isEmpty()) return;
        Emoji.sent(text);
        emojiPicker = false;
        if (editing != null) {
            if (chatId >= 0 && !text.equals(editing.text())) EssentialBridge.editMessage(chatId, editing.id(), text);
            editing = null;
            input.set("");
            return;
        }
        if (replyTo != null && chatId >= 0) {
            if (EssentialBridge.sendReply(chatId, text, replyTo.id())) {
                replyTo = null;
                input.set("");
                chatScroll = 0;
                drafts.remove(key(chatId, null));
            }
            return;
        }
        if (chatId < 0) {
            if (pendingFriend == null || pendingSend != null) return;
            // first message to this friend: Essential makes the channel, then it's sent (see tick)
            pendingSend = text;
            pendingAt = Util.getMillis();
            EssentialBridge.createDm(pendingFriend);
            input.set("");
            return;
        }
        if (EssentialBridge.send(chatId, text)) {
            input.set("");
            chatScroll = 0;
            drafts.remove(key(chatId, null));
        }
    }

    /** The emoji picker above the chat box: recent ones first, then all of them; tap one to put it in. */
    private static void emojiPicker(Canvas c0, float x0, float x1, float inY0) {
        Canvas c = c0.overlay(0.8F);
        float cell = 22, pad = 3;   // emojis twice their old size
        int cols = Math.max(1, (int) ((x1 - x0 - 2 * pad) / cell));
        List<String> recent = Emoji.recent();
        List<String> names = new ArrayList<>(Emoji.all().keySet());
        int recentRows = recent.isEmpty() ? 0 : (Math.min(recent.size(), cols) + cols - 1) / cols;
        int rows = (names.size() + cols - 1) / cols;
        float contentH = (recentRows > 0 ? 9 + recentRows * cell + 3 : 0) + 9 + rows * cell;
        float ph = Math.min(contentH + 2 * pad, Math.max(40, inY0 - 40)), py1 = inY0 - 2, py0 = py1 - ph;
        pickerMax = Math.max(0, contentH + 2 * pad - ph);
        pickerScroll = Math.max(0, Math.min(pickerMax, pickerScroll));
        c.round(x0, py0, x1, py1, 2, Theme.card, 1);
        c.outline(x0, py0, x1, py1, Theme.line, 2);
        c.hit(x0, py0, x1, py1, p -> keepFocus = true);   // between emojis: nothing (the box stays focused)
        c.clip(py0 + 1, py1 - 1);
        float y = py0 + pad - Math.round(pickerScroll);
        float gx = Math.round(x0 + (x1 - x0 - cols * cell) / 2);
        String hovered = null;
        for (int section = 0; section < 2; section++) {
            List<String> list = section == 0 ? (recent.size() > cols ? recent.subList(0, cols) : recent) : names;
            if (list.isEmpty()) continue;
            c.text(section == 0 ? "Recent" : "All", x0 + pad + 1, y, Theme.mut);
            y += 9;
            for (int i = 0; i < list.size(); i++) {
                String n = list.get(i);
                float ex = gx + (i % cols) * cell, ey = y + (i / cols) * cell;
                boolean hot = hover(ex, ey, ex + cell, ey + cell) && my >= py0 && my <= py1;
                if (hot) {
                    c.round(ex, ey, ex + cell, ey + cell, 2, Theme.hover, 2);
                    hovered = n;
                }
                c.exact(true);
                c.image(Emoji.get(n), ex + 2, ey + 2, 18, 18, 3);
                c.exact(false);
                if (ey + cell > py0 && ey < py1) c.hit(ex, Math.max(ey, py0), ex + cell, Math.min(ey + cell, py1), p -> {
                    keepFocus = true;
                    Emoji.insert(input, n);
                });
            }
            y += ((list.size() + cols - 1) / cols) * cell + 3;
        }
        c.noClip();
        if (hovered != null) {   // its name, just above the picker
            String t = ":" + hovered + ":";
            c.round(x0, py0 - 12, x0 + c.width(t) + 6, py0 - 1, 2, Theme.card, 1);
            c.text(t, x0 + 3, py0 - 10, Theme.txt);
        }
        pickerTop = py0;
        pickerBottom = py1;
        c.flush();
    }

    private static float pickerTop = -1, pickerBottom = -1;

    /** Essential's server didn't take a message: say why, and put it back in the box to fix. */
    static void sendFailed(long channel, String text, String why) {
        if (MineFinder.parse(text) != null) return;   // the apps' own behind-the-scenes messages
        boolean link = !Links.find(text).isEmpty();
        toast(why != null ? "Not sent: " + why : link ? "Not sent: Essential blocks links" : "Message not sent");
        if (page == Page.CHAT && chatId == channel) {
            if (input.get().isEmpty()) input.set(text);
        } else if (drafts.getOrDefault(key(channel, null), "").isEmpty()) drafts.put(key(channel, null), text);   // you've left that chat: waiting in its box
    }

    /** Leaving the world: drop anything tied to it. */
    static void reset() {
        setFocus(false);
        active = null;
        saveIfChanged();
        ControlCentre.close();
        EssentialBridge.viewing = -1;
        replyTo = editing = selected = null;
        NotesApp.close();
        PaintApp.close();
        VoiceBridge.reset();
        LockScreen.locked = false;
        page = Page.HOME;
        HomeScreen.reset();
        chatId = -1;
        pendingFriend = null;
        pendingSend = null;
        messages = List.of();
        hits = List.of();
        rightHits = List.of();
        mx = my = rawX = rawY = Float.NaN;
    }
}
