<div align="center">

**A liquid-glass Dynamic Island for Minecraft that shows and controls the music you're already playing.**

[![Platforms](https://img.shields.io/badge/Platforms-Windows%20%7C%20macOS%20%7C%20Linux-555?style=flat-square)](https://github.com/valkdzx/Glassify#platform-support)
[![Source](https://img.shields.io/badge/Source-GitHub-555?style=flat-square&logo=github)](https://github.com/valkdzx/Glassify)
[![License: MIT](https://img.shields.io/badge/License-MIT-3DA639?style=flat-square)](https://github.com/valkdzx/Glassify/blob/master/LICENSE)

</div>

---

Glassify is a client-side Fabric mod that puts a small glass "island" at the edge of your screen. It reads whatever your
system's media player is playing (Spotify, Yandex Music, Apple Music, a browser tab, anything that reports to the OS)
and shows the track, cover, lyrics and a live audio visualizer without you ever alt-tabbing out of the game.
Hover it to expand, open the full player, or browse your Spotify library right in Minecraft.

## Features

- **Dynamic Island HUD**: a compact pill that expands on hover, drops in from the screen edge and can be placed anywhere.
- **Liquid glass**: real refraction, blur, dispersion, rim light and shadow, all tunable.
- **Now playing from your OS**: no accounts needed to see and control what's playing.
- **Full controls**: play/pause, next, previous, seek, shuffle, repeat and per-app volume, with key bindings for each.
- **Album covers**, with the accent colour taken from the artwork.
- **Synced lyrics** from [LRCLIB](https://lrclib.net), in the island and in a dedicated lyrics panel.
- **Audio visualizer**: a 16-band spectrum of the player's own sound, never Minecraft's.
- **Spotify library**: liked songs, playlists, albums, search, the like button and "Up next", using your own Spotify app.
- **Yandex Music**: shuffle, repeat and next through Ynison, the app's own remote protocol.
- **Now-playing toasts** on track change, and a mini player in the pause menu.
- **Plays nice**: moves the boss bars and Jade's tooltip out of the island's way, with a ModMenu settings entry.
- **Localized** in English and Russian.

## Platform support

| Feature                        | Windows | macOS | Linux |
| :----------------------------- | :-----: | :---: | :---: |
| Now playing & controls         | ✅ any player (SMTC) | ⚠️ Spotify & Apple Music | ✅ any player (MPRIS) |
| Album covers                   | ✅ | ✅ | ✅ |
| Synced lyrics                  | ✅ | ✅ | ✅ |
| Player volume                  | ✅ | ✅ | ✅ |
| Audio visualizer (equalizer)   | ✅ | ❌ | ⚠️ needs `pulseaudio-utils` or `pipewire-bin` |
| Spotify library                | ✅ | ✅ | ✅ |

Tested on Windows, macOS Tahoe 26 and Ubuntu/Debian.

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) and put it in your `mods` folder.
3. Drop the Glassify jar for your version into `mods`.
4. *(Optional)* Add [ModMenu](https://modrinth.com/mod/modmenu) to open the settings from the mods list.

Press **M** in game to show or hide the island. Every other key is in *Controls → Glassify*.
Open the settings from ModMenu or from the player screen (`/glassify` opens the player).

> Playback controls work out of the box. The Spotify library and the like button need your own free Spotify app:
> follow the step-by-step guide inside the game (**Set up Spotify** in the library, or **Spotify app…** in the settings).

## Privacy

Glassify reads what's playing from your operating system and never sends it anywhere on its own. It goes online only for:

- **Lyrics**: the track's title, artist and album are looked up on [LRCLIB](https://lrclib.net).
- **Covers and library pictures**: downloaded from the music service that serves them.
- **Spotify**, only if you connect it: your library, search and the like button go through the Spotify Web API with
  your own Spotify app.
- **Yandex Music**, only if you log in: shuffle, repeat and next go through Yandex's own Ynison service.

Logins are stored only on your computer, in the Minecraft config folder.

## How it works

- **Windows**: talks to the System Media Transport Controls through raw WinRT calls over JNA, with no native helper.
  The visualizer uses WASAPI **process loopback**, so it hears only the player.
- **Linux**: reads players over **MPRIS** on D-Bus, and captures the player's own stream with `parec` or `pw-record`.
- **macOS**: drives Spotify and Apple Music through **AppleScript**.
- **Rendering**: the island is a custom core shader drawing liquid glass over a blurred copy of the frame.

Source code, building instructions and the full settings list are on [GitHub](https://github.com/valkdzx/Glassify).

## Credits

- [Inter](https://github.com/rsms/inter) by The Inter Project Authors, under the SIL Open Font License 1.1.
- [LRCLIB](https://lrclib.net) for synced lyrics.
- [dbus-java](https://github.com/hypfvieh/dbus-java) for MPRIS on Linux.

Glassify is released under the [MIT License](https://github.com/valkdzx/Glassify/blob/master/LICENSE).
