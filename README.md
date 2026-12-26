# p01t3r's Phone

**An Essential phone for your daily Minecraft needs.**

A client-side Fabric mod for Minecraft Java 26.3 that puts a working phone in your hands. Press **0** and hold it like a map, then click around its screen with your mouse. Chat with your Essential friends, call people over Simple Voice Chat, take photos, write notes and more. You never have to leave the game.

This repository holds the source of **version 1.24.2**.

## Features

**Holding the phone**
- Press **0** to take it out or put it away, then click the screen with your mouse.
- **Look Around** (Left Alt) turns the camera while you hold it. In F5 the camera turns freely.
- In F5 you hold the phone in both hands. Other players with the mod see you holding it too, using a spare bit in the skin-layer settings, so nothing is needed on the server.
- It puts itself away when you press a hotbar key, take damage, die or go into spectator.
- While you hold it, clicks don't reach the world, scrolling doesn't change the hotbar, and the crosshair is hidden (you can turn that off).
- **Esc** always opens the pause menu.

**Screen**
- **Status bar:** time, signal and battery. Click it to lock the phone.
- **Home button:** the two pixels under the screen.
- **Lock screen:** clock, date, unread chats and incoming calls.
- **Home screen:** 4 apps per row. Hold an app to enter edit mode, then drag apps to rearrange them.
- **Notification banners:** pop-ups for new messages and calls, plus a badge on the HUD phone icon.

**Apps**
- **Chat** (uses [Essential](https://essential.gg)):
  - all your DMs and groups, with online status and unread badges
  - search, pictures, and sending screenshots
  - reply, edit, copy and delete messages
- **Contacts:**
  - friends, players on your server who have Essential, friend requests and blocked players
  - start a DM or a group chat
- **Phone** (uses [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat)):
  - call players; each call makes a private group with a 4-digit PIN that's sent by `/msg`
  - incoming calls ring, even with the phone put away
  - join open or PIN-locked voice groups, invite people into a call, mute and hang up
- **Camera:** square photos with a live view, saved with your screenshots.
- **Photos:** view your screenshots, zoom and pan, and share them to a chat.
- **Notes:** multi-line notes that save automatically.
- **Calculator.**
- **Settings:**
  - appearance (light or dark, accent colour, brightness, text size, size in hand)
  - wallpaper, notifications and controls
  - Essential's own friend settings

## Requirements

- Minecraft Java **26.3**
- [Fabric Loader](https://fabricmc.net/) 0.17 or newer
- [Fabric API](https://modrinth.com/mod/fabric-api)
- [Cloth Config](https://modrinth.com/mod/cloth-config)
- Optional:
  - [Mod Menu](https://modrinth.com/mod/modmenu), to open the settings from the mod list
  - [Essential](https://essential.gg), for chat, contacts and online status
  - [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat), for calls

## Building

Building uses Gradle with Fabric Loom (the non-remapping `net.fabricmc.fabric-loom` plugin, since 26.3 is unobfuscated):

```
gradle build
```

The jar ends up in `build/libs/`. Versions are set in `gradle.properties`. Make sure they match the newest Fabric API, Cloth Config and Mod Menu builds for 26.3.

## Notes

- This mod is not affiliated with Essential, Simple Voice Chat or Mojang. It talks to Essential and Simple Voice Chat only through reflection at runtime, and contains none of their code.
- All textures are by p01t3r.

## License

[MIT](LICENSE) © 2026 p01t3r
