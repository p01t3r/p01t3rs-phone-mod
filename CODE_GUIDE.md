# Reading the code

A map of the source, for anyone who wants to look around or change something. You don't need any of this to use the mod.

This guide describes version **1.64.1**, the version in this repository. Almost every file also starts with a comment that says what it does.

## Start here

Read these four in order and the rest makes sense:

1. [Phone](src/main/java/dev/p01t3rphone/Phone.java): where the mod starts. Keys, taking the phone out, the mouse, and `endTick`, which runs 20 times a second and tells every other part to do its work.
2. [HeldRender](src/main/java/dev/p01t3rphone/HeldRender.java): draws the phone in your hands, and works out where on its screen the mouse is.
3. [PhoneUI](src/main/java/dev/p01t3rphone/PhoneUI.java): what's on the screen. Knows which app is open, draws it, and passes on clicks and typing. The Chat app is in here too.
4. [CompassApp](src/main/java/dev/p01t3rphone/CompassApp.java): a small app from start to finish. Every other app is built the same way.

## How a frame is drawn

```
Minecraft draws your hands
  -> FirstPersonRendererMixin   the phone instead of the items
  -> HeldRender                 the phone itself
  -> PhoneUI.draw               the lock screen, a call, or the open app
  -> SomethingApp.draw(Canvas)  that app's screen
```

- **[Canvas](src/main/java/dev/p01t3rphone/Canvas.java)** is what apps draw on: `fill`, `text`, `image`, `round` and so on. Positions are in *phone pixels*, from the top left of the screen. `PhoneUI.W` and `PhoneUI.H` are the screen's size.
- **Clicks:** an app calls `c.hit(x0, y0, x1, y1, action)` while it draws. A click uses the areas from the last frame drawn, so what you click is what you see.
- The last number in most drawing calls is the **layer**. Higher layers are in front.

## Where things are

| Folder | What's in it |
|---|---|
| `src/main/java/dev/p01t3rphone` | the phone and its apps |
| `.../mixin` | the hooks into Minecraft |
| `src/main/java/dev/p01t3rearth` | Minecraft Earth, an app that's still being made |
| `.../compat` | settings screens for Mod Menu and Cloth Config, getting along with other mods, and choosing hooks for the game's version |
| `.../essentialmixin` | the one hook into Essential |
| `src/v263`, `src/v264` | the few parts that differ between Minecraft 26.3 and 26.4 |
| `src/main/resources` | pictures, the phone's models, key names, and `fabric.mod.json` |

## Every file

### The phone

| File | What it does |
|---|---|
| [Phone](src/main/java/dev/p01t3rphone/Phone.java) | start-up, keys, mouse, and the 20-times-a-second tick |
| [PhoneUI](src/main/java/dev/p01t3rphone/PhoneUI.java) | the open app, clicks, typing, scrolling, and the Chat app |
| [HomeScreen](src/main/java/dev/p01t3rphone/HomeScreen.java) | app icons, pages, folders, edit mode, and the list of all apps (`APPS`) |
| [AppStore](src/main/java/dev/p01t3rphone/AppStore.java), [DevLock](src/main/java/dev/p01t3rphone/DevLock.java) | adding and removing apps, and the dev password for ones still being made |
| [Addons](src/main/java/dev/p01t3rphone/Addons.java) | lets other mods add apps to the phone |
| [HomeBlur](src/main/java/dev/p01t3rphone/HomeBlur.java) | the blurred home screen behind an open folder |
| [LockScreen](src/main/java/dev/p01t3rphone/LockScreen.java), [ControlCentre](src/main/java/dev/p01t3rphone/ControlCentre.java), [Banners](src/main/java/dev/p01t3rphone/Banners.java) | lock screen, the pull-down panel, notifications |
| [SettingsApp](src/main/java/dev/p01t3rphone/SettingsApp.java), [PhoneConfig](src/main/java/dev/p01t3rphone/PhoneConfig.java) | the Settings app, and the settings themselves (loading and saving) |
| [SaveFile](src/main/java/dev/p01t3rphone/SaveFile.java) | writes save files safely, so a crash can't leave half a file |
| [Theme](src/main/java/dev/p01t3rphone/Theme.java) | colours and wallpapers |
| [ScreenTime](src/main/java/dev/p01t3rphone/ScreenTime.java) | how long the phone has been out |
| [PhoneShot](src/main/java/dev/p01t3rphone/PhoneShot.java) | screenshots of the phone's screen |

### Drawing

| File | What it does |
|---|---|
| [Canvas](src/main/java/dev/p01t3rphone/Canvas.java) | drawing on the phone's screen |
| [HeldRender](src/main/java/dev/p01t3rphone/HeldRender.java), [PhoneItem](src/main/java/dev/p01t3rphone/PhoneItem.java) | the phone in your hands |
| [PhoneLayer](src/main/java/dev/p01t3rphone/PhoneLayer.java), [PhoneHolder](src/main/java/dev/p01t3rphone/PhoneHolder.java) | the phone in third person, and on other players |
| [TextField](src/main/java/dev/p01t3rphone/TextField.java) | text boxes |
| [Markdown](src/main/java/dev/p01t3rphone/Markdown.java) | formatted notes |
| [Emoji](src/main/java/dev/p01t3rphone/Emoji.java) | `:name:` emojis in chat |
| [Tex](src/main/java/dev/p01t3rphone/Tex.java), [Images](src/main/java/dev/p01t3rphone/Images.java) | the phone's own textures, and loading photos and chat pictures |
| [Sfx](src/main/java/dev/p01t3rphone/Sfx.java) | sounds |
| [Platform](src/main/java/dev/p01t3rphone/Platform.java) | one set of methods for the things 26.3 and 26.4 do differently |

### Chat, friends and calls

| File | What it does |
|---|---|
| [EssentialBridge](src/main/java/dev/p01t3rphone/EssentialBridge.java) | everything that talks to Essential: chats, messages, friends |
| [VoiceBridge](src/main/java/dev/p01t3rphone/VoiceBridge.java) | everything that talks to Simple Voice Chat: calls, PINs, groups |
| [CallsApp](src/main/java/dev/p01t3rphone/CallsApp.java), [ContactsApp](src/main/java/dev/p01t3rphone/ContactsApp.java), [GroupChat](src/main/java/dev/p01t3rphone/GroupChat.java) | the Phone and Contacts apps, and a group's info page |
| [People](src/main/java/dev/p01t3rphone/People.java) | names and skins, looked up once each |
| [History](src/main/java/dev/p01t3rphone/History.java) | loads older messages slowly, so Essential isn't flooded |
| [Mentions](src/main/java/dev/p01t3rphone/Mentions.java), [Links](src/main/java/dev/p01t3rphone/Links.java) | @names and web links in messages |
| [Seen](src/main/java/dev/p01t3rphone/Seen.java) | remembers who has the phone mod |

### Apps

| File | What it does |
|---|---|
| [CameraApp](src/main/java/dev/p01t3rphone/CameraApp.java), [CameraPreview](src/main/java/dev/p01t3rphone/CameraPreview.java), [BackCameraView](src/main/java/dev/p01t3rphone/BackCameraView.java) | Camera: taking photos, the live view, and the live view with shaders on |
| [SelfiePreview](src/main/java/dev/p01t3rphone/SelfiePreview.java), [SelfieWorld](src/main/java/dev/p01t3rphone/SelfieWorld.java) | the selfie camera: you, and the world around you |
| [PhotosApp](src/main/java/dev/p01t3rphone/PhotosApp.java), [MarkupEditor](src/main/java/dev/p01t3rphone/MarkupEditor.java) | Photos, and drawing on a photo |
| [ImageClipboard](src/main/java/dev/p01t3rphone/ImageClipboard.java), [FilePicker](src/main/java/dev/p01t3rphone/FilePicker.java) | copying a picture to the computer, and the "open a file" window |
| [NotesApp](src/main/java/dev/p01t3rphone/NotesApp.java), [CalcApp](src/main/java/dev/p01t3rphone/CalcApp.java), [ClockApp](src/main/java/dev/p01t3rphone/ClockApp.java), [CompassApp](src/main/java/dev/p01t3rphone/CompassApp.java), [HealthApp](src/main/java/dev/p01t3rphone/HealthApp.java) | one file each |
| [PaintApp](src/main/java/dev/p01t3rphone/PaintApp.java), [MapArt](src/main/java/dev/p01t3rphone/MapArt.java) | Paint, and Map Art mode |
| [MapsApp](src/main/java/dev/p01t3rphone/MapsApp.java), [MapData](src/main/java/dev/p01t3rphone/MapData.java), [MapWaypoints](src/main/java/dev/p01t3rphone/MapWaypoints.java), [VoxyMap](src/main/java/dev/p01t3rphone/VoxyMap.java) | Maps: the screen, the map itself, waypoints, and areas saved by Voxy |
| [BrowserApp](src/main/java/dev/p01t3rphone/BrowserApp.java) | Browser (needs MCEF Modern) |
| [SpotifyApp](src/main/java/dev/p01t3rphone/SpotifyApp.java), [SpotifyBridge](src/main/java/dev/p01t3rphone/SpotifyBridge.java) | Spotify: the screen, and controlling the Spotify app on your computer |
| [ServerApp](src/main/java/dev/p01t3rphone/ServerApp.java), [Sidebar](src/main/java/dev/p01t3rphone/Sidebar.java) | the scoreboard, who's online, join alerts, switching worlds and servers; and hiding the game's own scoreboard |
| [MineFinder](src/main/java/dev/p01t3rphone/MineFinder.java), [MineFinderQuestions](src/main/java/dev/p01t3rphone/MineFinderQuestions.java) | MineFinder, and its questions |

### Games

| File | What it does |
|---|---|
| [GameKit](src/main/java/dev/p01t3rphone/GameKit.java) | shared by the games: keyboard, pixel screen, best scores, timing |
| [SnakeApp](src/main/java/dev/p01t3rphone/SnakeApp.java), [TetrisApp](src/main/java/dev/p01t3rphone/TetrisApp.java), [FlappyApp](src/main/java/dev/p01t3rphone/FlappyApp.java), [PongApp](src/main/java/dev/p01t3rphone/PongApp.java), [CrossyApp](src/main/java/dev/p01t3rphone/CrossyApp.java) | one file each |
| [BoardGames](src/main/java/dev/p01t3rphone/BoardGames.java), [Connect4App](src/main/java/dev/p01t3rphone/Connect4App.java), [TicTacToeApp](src/main/java/dev/p01t3rphone/TicTacToeApp.java) | Connect 4 and Tic Tac Toe, and what they share |
| [ChessApp](src/main/java/dev/p01t3rphone/ChessApp.java), [ChessGame](src/main/java/dev/p01t3rphone/ChessGame.java), [ChessAI](src/main/java/dev/p01t3rphone/ChessAI.java), [ChessOnline](src/main/java/dev/p01t3rphone/ChessOnline.java) | Chess: the screen, the rules, the computer player, and playing a friend |
| [CraftMineApp](src/main/java/dev/p01t3rphone/CraftMineApp.java), [MiniWorld](src/main/java/dev/p01t3rphone/MiniWorld.java), [MiniView](src/main/java/dev/p01t3rphone/MiniView.java), [CraftMineIcons](src/main/java/dev/p01t3rphone/CraftMineIcons.java) | CraftMine: the game, its world, its 3D view, and its block icons |

### Minecraft Earth (`p01t3rearth`)

Still being made. It's off unless the app is on the phone, which needs the dev password.

| File | What it does |
|---|---|
| [Earth](src/main/java/dev/p01t3rearth/Earth.java) | start-up, and what runs while the app is on |
| [Spawns](src/main/java/dev/p01t3rearth/Spawns.java) | which wild mobs appear, and where |
| [World](src/main/java/dev/p01t3rearth/World.java), [Model](src/main/java/dev/p01t3rearth/Model.java) | drawing mobs in the world |
| [Battle](src/main/java/dev/p01t3rearth/Battle.java) | battles |
| [Mon](src/main/java/dev/p01t3rearth/Mon.java), [Dex](src/main/java/dev/p01t3rearth/Dex.java) | one mob you own, and the list of every mob, type and move |
| [Player](src/main/java/dev/p01t3rearth/Player.java), [Items](src/main/java/dev/p01t3rearth/Items.java) | levels, party, bag and daily limits, and what the items do |
| [Pc](src/main/java/dev/p01t3rearth/Pc.java) | the PC screen on beacons |
| [Trade](src/main/java/dev/p01t3rearth/Trade.java) | one trade with a friend |
| [Save](src/main/java/dev/p01t3rearth/Save.java) | the save file |
| [LevelRendererMixin](src/main/java/dev/p01t3rearth/mixin/LevelRendererMixin.java), [SelfieWorldMixin](src/main/java/dev/p01t3rearth/mixin/SelfieWorldMixin.java), [MinecraftMixin](src/main/java/dev/p01t3rearth/mixin/MinecraftMixin.java) | drawing mobs, and right-clicking them |
| [EarthApp](src/main/java/dev/p01t3rphone/EarthApp.java), [EarthTrades](src/main/java/dev/p01t3rphone/EarthTrades.java) | its screens on the phone, and trading through Essential DMs |

### Hooks into Minecraft (`mixin`)

A mixin adds a little code to one of the game's own classes. An "Invoker" or "Accessor" adds nothing; it only lets the phone reach something the game keeps private.

### Your hands and the phone

| File | What it does |
|---|---|
| [FirstPersonRendererMixin](src/main/java/dev/p01t3rphone/mixin/FirstPersonRendererMixin.java), [ArmItemInvoker](src/main/java/dev/p01t3rphone/mixin/ArmItemInvoker.java) | the phone instead of the items in your hands |
| [AvatarRendererMixin](src/main/java/dev/p01t3rphone/mixin/AvatarRendererMixin.java), [PlayerModelMixin](src/main/java/dev/p01t3rphone/mixin/PlayerModelMixin.java), [AvatarRenderStateMixin](src/main/java/dev/p01t3rphone/mixin/AvatarRenderStateMixin.java), [LivingEntityRendererInvoker](src/main/java/dev/p01t3rphone/mixin/LivingEntityRendererInvoker.java) | holding it in third person |
| [OptionsMixin](src/main/java/dev/p01t3rphone/mixin/OptionsMixin.java), [AvatarAccessor](src/main/java/dev/p01t3rphone/mixin/AvatarAccessor.java) | tells other players' phones that you're holding yours |
| [PlayerTabOverlayMixin](src/main/java/dev/p01t3rphone/mixin/PlayerTabOverlayMixin.java) | the phone icon in the tab list |

### Input, camera and chat

| File | What it does |
|---|---|
| [MouseHandlerMixin](src/main/java/dev/p01t3rphone/mixin/MouseHandlerMixin.java), [MouseHandlerAccessor](src/main/java/dev/p01t3rphone/mixin/MouseHandlerAccessor.java), [KeyboardHandlerMixin](src/main/java/dev/p01t3rphone/mixin/KeyboardHandlerMixin.java) | clicks, scrolling and typing go to the phone |
| [CameraMixin](src/main/java/dev/p01t3rphone/mixin/CameraMixin.java), [CameraFovMixin](src/main/java/dev/p01t3rphone/mixin/CameraFovMixin.java) | the selfie view, and zoom |
| [GameRendererMixin](src/main/java/dev/p01t3rphone/mixin/GameRendererMixin.java), [GameRendererInvoker](src/main/java/dev/p01t3rphone/mixin/GameRendererInvoker.java) | where the screen is, so clicks land in the right place |
| [GuiRendererMixin](src/main/java/dev/p01t3rphone/mixin/GuiRendererMixin.java), [PipAccessor](src/main/java/dev/p01t3rphone/mixin/PipAccessor.java) | drawing the selfie preview |
| [LevelRendererMixin](src/main/java/dev/p01t3rphone/mixin/LevelRendererMixin.java), [HudShotMixin](src/main/java/dev/p01t3rphone/mixin/HudShotMixin.java), [HudAccessor](src/main/java/dev/p01t3rphone/mixin/HudAccessor.java) | hiding the block outline and the HUD when needed |
| [MinecraftMixin](src/main/java/dev/p01t3rphone/mixin/MinecraftMixin.java) | no pause menu when you tab out with the phone in hand |
| [ChatListenerMixin](src/main/java/dev/p01t3rphone/mixin/ChatListenerMixin.java), [ChatComponentMixin](src/main/java/dev/p01t3rphone/mixin/ChatComponentMixin.java) | spots voice chat invites in chat |
| [ScoreboardMixin](src/main/java/dev/p01t3rphone/mixin/ScoreboardMixin.java) | hides the scoreboard at the side when Show Sidebar is off |
| [EssentialNotifyMixin](src/main/java/dev/p01t3rphone/essentialmixin/EssentialNotifyMixin.java) | turns off Essential's own message pop-up |

### Settings screens and other mods (`compat`)

| File | What it does |
|---|---|
| [EssentialHook](src/main/java/dev/p01t3rphone/compat/EssentialHook.java) | switches on the hook into Essential, which loads later than other mods |
| [FirstPersonModelCompat](src/main/java/dev/p01t3rphone/compat/FirstPersonModelCompat.java), [PunchyCompat](src/main/java/dev/p01t3rphone/compat/PunchyCompat.java) | keep those two mods from drawing over the phone |
| [PhoneClothScreen](src/main/java/dev/p01t3rphone/compat/PhoneClothScreen.java), [PhoneClothFactory](src/main/java/dev/p01t3rphone/compat/PhoneClothFactory.java), [PhoneModMenu](src/main/java/dev/p01t3rphone/compat/PhoneModMenu.java) | the settings screen, and Mod Menu's button for it |
| [PhoneMixinPlugin](src/main/java/dev/p01t3rphone/compat/PhoneMixinPlugin.java) | picks the hooks for the version that's running |

### The parts for each version

| File | What it does |
|---|---|
| Platform ([26.3](src/v263/java/dev/p01t3rphone/v263/Platform263.java), [26.4](src/v264/java/dev/p01t3rphone/v264/Platform264.java)) | textures, HUD drawing, sounds and text for that version |
| FirstPersonMapMixin ([26.3](src/v263/java/dev/p01t3rphone/mixin/v263/FirstPersonMapMixin.java), [26.4](src/v264/java/dev/p01t3rphone/mixin/v264/FirstPersonMapMixin.java)) | the phone drawn where a held map would be |
| FirstPersonRendererInvoker ([26.3](src/v263/java/dev/p01t3rphone/mixin/v263/FirstPersonRendererInvoker.java), [26.4](src/v264/java/dev/p01t3rphone/mixin/v264/FirstPersonRendererInvoker.java)) | reaches the game's map-holding hands |
| HudMixin ([26.3](src/v263/java/dev/p01t3rphone/mixin/v263/HudMixin.java), [26.4](src/v264/java/dev/p01t3rphone/mixin/v264/HudMixin.java)) | the phone icon and notifications on the HUD |

## Things that look odd until you know why

**Other mods are reached by reflection.** Essential, Simple Voice Chat, MCEF, Xaero's, wWaypoints and Voxy are looked up by name while the game runs. The mod works without them, and none of their code is in here. If one of them changes, that part of the phone stops working and the game carries on. This all lives in files ending in `Bridge`, plus `BrowserApp`, `MapWaypoints` and `VoxyMap`.

**Nothing needs a server plugin.** Three things are shared between players, each a different way:

| What | How |
|---|---|
| "I'm holding my phone" | a spare bit in the skin-layer settings, which servers already pass on (`Phone.HOLD_BIT`) |
| MineFinder answers and chess moves | an Essential DM |
| Calls | a private Simple Voice Chat group, with its PIN sent by `/msg` |

**`{chess}` and `{minefinder}` messages.** Those DMs end in Braille characters. Each one stands for one letter or number of a short code, like `mv:123456789:4:12280` (a chess move). Braille is used because Essential's word filter used to star out parts of the plain codes. The phone shows a button or a short line instead. `MineFinder.sys` writes them and `MineFinder.parse` reads them, for both apps.

**One jar for two versions.** `Platform` lists what differs, `Platform263` and `Platform264` do it, and `Platform.P` is whichever one fits the running game. If something works on one version only, look there first.

**Main thread and other threads.** Drawing and game data stay on the game's main thread. Slow work (pictures, saving, Spotify, chess thinking) runs on another one, and comes back with `Minecraft.getInstance().execute(...)`.

## Files the phone saves

All in the `config` folder, and all start with `p01t3rphone`:

| File | What's in it |
|---|---|
| `p01t3rphone.properties` | settings, home screen layout, best scores |
| `_notes.json`, `_paint.png`, `_paint_colours.txt` | notes, the current drawing, recent colours |
| `_chess.json`, `_games.json`, `_craftmine.dat` | saved games |
| `_chess_online.properties`, `_minefinder.properties` | games and comparisons with friends |
| `_screentime.json`, `_health.json` | screen time and health numbers |
| `_browser.json` | tabs, bookmarks and history |
| `_maps` (folder) | the map and the phone's own waypoints |
| `_spotify` (folder) | cover art |
| `p01t3rearth` (folder) | Minecraft Earth saves |
| `_seen.txt`, `_emoji_recent.txt` | players with the mod, recent emojis |

Photos go in the normal `screenshots` folder.

## What goes online

- **Essential** and **Simple Voice Chat**: chats and calls, through those mods.
- **Minecraft's own services**: player names and skins.
- **Essential's picture server**: pictures in chats.
- **Spotify's picture server**: cover art, on Mac and Linux.
- **Browser**: the pages you open.

The mod has no server of its own and never reads your login.
