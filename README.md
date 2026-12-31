# p01t3r's Phone

**An Essential phone for your daily Minecraft needs.**

A client-side Fabric mod for Minecraft Java 26.3 and 26.4 (one jar for both) that puts a working phone in your hands. Press **0** and hold it like a map, then click around its screen with your mouse. Chat with your Essential friends, call people over Simple Voice Chat, take photos, write notes and more. You never have to leave the game.

This repository holds the source of **version 1.64.0**.

## Features

**Holding the phone**
- Press **0** to take it out or put it away, then click the screen with your mouse.
- **Look Around** (Left Alt) turns the camera while you hold it (hold the key, or set it to toggle). In F5 the camera turns freely.
- **-** turns the phone sideways (landscape). **=** switches between left hand, both hands and right hand.
- In F5 you hold the phone in both hands, with a small typing animation. Other players with the mod see you holding it too, using a spare bit in the skin-layer settings, so nothing is needed on the server.
- It puts itself away when you press a hotbar key, take damage, die or go into spectator.
- While you hold it, clicks don't reach the world, scrolling doesn't change the hotbar, and the crosshair is hidden (you can turn that off).
- **Play Mode** (\`): with the phone in your off hand, play as normal (look, mine, use items, pick hotbar slots) and press again for the cursor.
- **Esc** always opens the pause menu.

**Screen**
- **Status bar:** time, signal and battery. Tap or pull it down for **Control Centre**: Silent, Rotate, Dark, Lock, brightness and volume.
- **Side buttons:** silent switch, volume up and down, lock. Hold lock for 1 second to screenshot the phone's screen.
- **Home button:** the button under the screen.
- **Lock screen:** clock, date, unread chats, notifications and incoming calls.
- **Home screen:** pages of apps. Hold an app to enter edit mode, then drag apps to rearrange them, or onto each other to make folders. More apps in the **App Store**.
- **Notifications:** slide in at a corner of the game screen you pick, or drop from the top of the phone's screen while it's out. Your choice of note block sound. Silent mode keeps them on the lock screen only. Essential's own message pop-ups stay quiet; the phone's notifications replace them.

**Apps**
- **Chat** (uses [Essential](https://essential.gg)):
  - all your DMs and groups, with online status and unread badges
  - search, pictures, and sending screenshots
  - reply, edit, copy and delete messages
  - @mentions in group chats, custom emojis, and players' heads by their names
- **Contacts:**
  - friends, players on your server who have Essential, friend requests and blocked players
  - start a DM or a group chat (also from the **+** in Chat)
  - group info: rename, mute, see members, add or remove people, or leave
- **Phone** (uses [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat)):
  - call players; each call makes a private group with a 4-digit PIN that's sent by `/msg`
  - incoming calls ring, even with the phone put away
  - join open or PIN-locked voice groups, invite people into a call, mute and hang up
- **Camera:** square photos with a live view and up to 15x zoom, saved with your screenshots. The selfie camera shows you, mirrored, in front of the world around you (real block textures, out to 64 blocks), with a selfie stick up to 4 blocks out; drag the picture to frame a group selfie.
- **Photos:** view your screenshots, zoom and pan; copy, share to a chat, set as wallpaper or delete; draw on them.
- **Notes:** notes that save automatically, with checklists and Markdown; import .md and .txt files.
- **Paint:** pixel art on a 16, 32 or 64 grid with a full colour wheel, zoom and pan; import old pixel art; Map Art mode (128x128 in carpet colours, saved as a .litematic); recent colours.
- **Browser:** real websites with tabs, bookmarks and history (needs MCEF Modern).
- **Maps:** a live map with waypoints from Xaero's or wWaypoints, and Voxy's chunks loaded in the background.
- **Spotify:** what's playing, with controls and cover art.
- **Compass, Health, Clock** (timer and stopwatch), **Server** (the scoreboard, who's online, ping, playtime, join and leave alerts, switching worlds and servers), **MineFinder** and the **Calculator**.
- **Games:** Snake, Tetris, Flappy Bird, Pong (3 levels), Crossy Road, CraftMine (a little Minecraft), Chess (against the phone or a friend), Connect 4 and Tic Tac Toe.
- **Add-ons:** other mods can add their own apps, which show up on the phone by themselves.
- **Settings:**
  - appearance (light or dark, accent colour, brightness, text size, size in hand)
  - wallpapers, including your own photos (add with +, right-click to remove)
  - landscape and which hand holds it
  - notifications and controls
  - Lite Mode for slower computers
  - screen time: real-world time with the phone out, by hour, by day and by app
  - Essential's own friend settings

## Requirements

- Minecraft Java **26.3** or **26.4**
- [Fabric Loader](https://fabricmc.net/) 0.17 or newer
- [Fabric API](https://modrinth.com/mod/fabric-api)
- [Cloth Config](https://modrinth.com/mod/cloth-config)
- Optional:
  - [Mod Menu](https://modrinth.com/mod/modmenu), to open the settings from the mod list
  - [Essential](https://essential.gg), for chat, contacts and online status
  - [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat), for calls
  - [MCEF Modern](https://modrinth.com/project/mcef-modern), for the Browser
  - Xaero's Minimap / wWaypoints and Voxy, for Maps

## Building

Building uses Gradle with Fabric Loom (the non-remapping `net.fabricmc.fabric-loom` plugin, since 26.3 is unobfuscated):

```
gradle build
```

The jar ends up in `build/libs/`. Versions are set in `gradle.properties`. Make sure they match the newest Fabric API, Cloth Config and Mod Menu builds for 26.3. Build with JDK 25 (it reads 26.4's classes); the jar targets Java 21.

The code is in three parts: `src/main` runs on both versions, `src/v263` and `src/v264` hold the few pieces that differ, and the mod picks the right one when the game starts. Loom builds the first two against 26.3. The 26.4 part is compiled against 26.4.1's own jars: set `mc264_classpath` in `gradle.properties` (or pass `-Pmc264_classpath=...`) to the 26.4.1 client jar and its libraries. Without it the jar only runs on 26.3.

## Reading the code

New here? [CODE_GUIDE.md](CODE_GUIDE.md) explains where to start and what every file does.

## Notes

- This mod is not affiliated with Essential, Simple Voice Chat, MCEF Modern, Xaero, Voxy, Spotify or Mojang. It talks to other mods only through reflection at runtime (and one optional, safely skipped hook into Essential's message notifications), and contains none of their code.
- All textures are by p01t3r.

## License

[MIT](LICENSE) © 2026 p01t3r

## Credits

- Emojis by Nokli and Kudzus
