package dev.p01t3rphone;

import net.minecraft.resources.Identifier;

/** The phone's drawn textures (assets/p01t3rphone/textures/ui). "_accent" masks are tinted with the accent colour. */
final class Tex {
    private Tex() {
    }

    private static Identifier ui(String name) {
        return Identifier.fromNamespaceAndPath("p01t3rphone", "textures/ui/" + name + ".png");
    }

    static final Identifier CHAT_APP = ui("chat_app"), PHOTOS_APP = ui("photos_app"), SETTINGS_APP = ui("settings_app");
    static final Identifier FOLDER = ui("folder");   // a folder on the home screen: its background
    static final Identifier DISPLAY = ui("display_icon"), WALLPAPER = ui("wallpaper_icon"), NOTIFICATIONS = ui("notifications_icon"),
            GENERAL = ui("general_icon"), CONTROLS = ui("controls_icon"), ABOUT = ui("about_icon");
    static final Identifier CHECK_EMPTY = ui("checkbox_empty"), CHECK_FILL = ui("checkbox_fill"), CHECK_FILL_ACCENT = ui("checkbox_fill_accent");
    static final Identifier SWATCH_ACCENT = ui("accent_color_template_accent");
    static final Identifier DARK_MODE = ui("dark_mode"), DARK_MODE_ACCENT = ui("dark_mode_accent");
    static final Identifier LIGHT_MODE = ui("light_mode"), LIGHT_MODE_ACCENT = ui("light_mode_accent");
    static final Identifier BATTERY = ui("battery_icon"), BRIGHTNESS = ui("brightness_icon");
    static final Identifier BUBBLE = ui("chat_bubble"), ACCENT_SELECT = ui("accent_color_select"), PHOTO = ui("photo");
    static final Identifier SEND = ui("send"), TOGGLE_ON = ui("toggleon"), TOGGLE_OFF = ui("toggleoff");
    static final Identifier NOTIFICATION = ui("notification_icon"), ONLINE = ui("online_icon"), OFFLINE = ui("offline_icon");
    static final Identifier SCROLL_BAR = ui("scroll_bar");
    static final Identifier CONTACTS_APP = ui("contacts_app"), FRIENDS = ui("friends_icon"), CAMERA_APP = ui("camera_app");
    static final Identifier CALC_APP = ui("calculator_app"), NOTES_APP = ui("notes_app"), PHONE_APP = ui("phone_app"), APP_OUTLINE = ui("app_outline");
    static final Identifier ARROW_LEFT = ui("arrowleft"), ARROW_RIGHT = ui("arrowright"), SMALL_ARROW_LEFT = ui("smallarrowleft"), SMALL_ARROW_RIGHT = ui("smallarrowright");
    static final Identifier CALC_BUTTON = ui("calculator_button_template"), LOCK = ui("lock"), NEW_NOTE = ui("new_note");
    static final Identifier SLIDER = ui("slider"), SLIDER_BUTTON = ui("slider_button");
    static final Identifier VC_ADD = ui("voicechatadd"), VC_CALL = ui("voicechatcall"), VC_HANGUP = ui("voicechathangup"),
            VC_MUTE = ui("voicechatmute"), VC_MUTED = ui("voicechatmuted");
    static final Identifier PAINT_APP = ui("paint_app"), PAINT_PEN = ui("paint_pen"), PAINT_FILL = ui("paint_fill"),
            PAINT_ERASE = ui("paint_erase"), PAINT_UNDO = ui("paint_undo");
    static final Identifier TAKE_PHOTO = ui("take_photo"), FLIP_CAMERA = ui("flip_camera");
    static final Identifier ROUND_FILL = ui("rounded_box_fill"), ROUND_OUTLINE = ui("rounded_box_outline");
    static final Identifier SNAKE_APP = ui("snake_app");
    static final Identifier SCREEN_TIME = ui("screentime_icon");
    static final Identifier STORE_APP = ui("appstore_app"), MINEFINDER_APP = ui("minefinder_app"), TETRIS_APP = ui("tetris_app"),
            FLAPPY_APP = ui("flappy_app"), PONG_APP = ui("pong_app"), CROSSY_APP = ui("crossy_app");
    static final Identifier PHOTO_SHARE = ui("photo_share"), PHOTO_COPY = ui("photo_copy"), PHOTO_WALLPAPER = ui("photo_wallpaper"),
            PHOTO_DELETE = ui("photo_delete");
    static final Identifier SPOTIFY_APP = ui("spotify_app"), CRAFTMINE_APP = ui("craftmine_app"), SP_PLAY = ui("sp_play"), SP_PAUSE = ui("sp_pause"),
            SP_NEXT = ui("sp_next"), SP_PREV = ui("sp_prev"), SP_SHUFFLE = ui("sp_shuffle"), SP_REPEAT = ui("sp_repeat"),
            SP_REPEAT_ONE = ui("sp_repeat_one"), SP_NOTE = ui("sp_note");
    static final Identifier TOOLTIP_BACKGROUND = ui("tooltip_background"), TOOLTIP_FRAME = ui("tooltip_frame");
    static final Identifier SP_NOTE_ACCENT = ui("sp_note_accent");
    static final Identifier MAPS_APP = ui("maps_app");
    static final Identifier COMPASS_APP = ui("compass_app"), HEALTH_APP = ui("health_app"), SERVER_APP = ui("server_app"), CLOCK_APP = ui("clock_app"), CHESS_APP = ui("chess_app"), BROWSER_APP = ui("browser_app"), BROWSER_TABS = ui("browser_tabs"), BROWSER_RELOAD = ui("browser_reload"),
            BROWSER_STOP = ui("browser_stop"), BROWSER_BOOKMARK = ui("browser_bookmark"), CC_ROTATE = ui("cc_rotate"), CC_DARK = ui("cc_dark"),
            CC_LIGHT = ui("cc_light"), VOLUME = ui("volume_icon");
    static final Identifier CONNECT4_APP = ui("connect4_app"), TICTACTOE_APP = ui("tictactoe_app"), GAME_DISC = ui("game_disc"),
            TTT_X = ui("ttt_x"), TTT_O = ui("ttt_o"), GAME_HOLE = ui("game_hole");
    /** Notes' checklist boxes (white, tinted). */
    static final Identifier NOTE_BOX_EMPTY = ui("checkboxempty"), NOTE_BOX_FULL = ui("checkboxfull");
}
