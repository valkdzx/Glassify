<div align="center">

# Glassify

**A liquid-glass Dynamic Island for Minecraft that shows and controls the music you're already playing.**

[![Minecraft](https://img.shields.io/badge/Minecraft-26.2-62B47A?style=for-the-badge&logo=minecraft&logoColor=white)](https://github.com/valkdzx/Glassify)
[![Fabric](https://img.shields.io/badge/Loader-Fabric-DBD0B4?style=for-the-badge)](https://github.com/valkdzx/Glassify)
[![Java](https://img.shields.io/badge/Java-25-E76F00?style=for-the-badge&logo=openjdk&logoColor=white)](https://github.com/valkdzx/Glassify)
[![License: MIT](https://img.shields.io/badge/License-MIT-3DA639?style=for-the-badge)](https://github.com/valkdzx/Glassify/blob/master/LICENSE)

[![Platforms](https://img.shields.io/badge/Platforms-Windows%20%7C%20macOS%20%7C%20Linux-555?style=flat-square)](https://github.com/valkdzx/Glassify)
[![Also for](https://img.shields.io/badge/Also%20for-1.21.11%20%7C%2026.1.2%20%7C%2026.3%20%7C%2026.4-555?style=flat-square)](https://github.com/valkdzx/Glassify/tree/master/versions)
[![Modrinth](https://img.shields.io/modrinth/dt/zjU97zBj?style=flat-square&logo=modrinth&label=Modrinth)](https://modrinth.com/mod/zjU97zBj)

[Features](#features) •
[Platform support](#platform-support) •
[Installation](#installation) •
[Building](#building) •
[Configuration](#configuration) •
[How it works](#how-it-works) •
[License](#license)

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

**Modrinth:** [modrinth.com/mod/zjU97zBj](https://modrinth.com/mod/zjU97zBj).

**Manual:**

1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) and put it in your `mods` folder.
3. Drop the Glassify jar for your version into `mods`.
4. *(Optional)* Add [ModMenu](https://modrinth.com/mod/modmenu) to open the settings from the mods list.

Press **M** in game to show or hide the island. Every other key is in *Controls → Glassify*.

> [!TIP]
> Playback controls work out of the box. The Spotify library and the like button need your own free Spotify app:
> follow the step-by-step guide inside the game (**Set up Spotify** in the library, or **Spotify app…** in the settings).

## Building

Requires JDK 25 (JDK 21 is enough for the 1.21.11 port).

```bash
git clone https://github.com/valkdzx/Glassify.git
cd Glassify
./gradlew build
```

The main sources target Minecraft **26.2**. Ports for **1.21.11**, **26.1.2**, **26.3** and **26.4** are generated from
the same sources with the renames in `versions/<version>/replacements.txt` (a port replaces whole files from its own
`src/main/java` where renames aren't enough), and every jar ends up in `build/libs`.

```bash
./gradlew :versions:26.3:build      # one port only
./gradlew runClient                 # dev client
```

Publishing to Modrinth needs a token in `MODRINTH_TOKEN`:

```bash
./gradlew modrinth                  # uploads every version's jar
./gradlew modrinthSyncBody          # replaces the Modrinth description with MODRINTH.md
```

## Configuration

Open the settings from ModMenu or from the player screen (`/glassify` opens the player). A few highlights:

| Option | What it does |
| :-- | :-- |
| `sourceApp` | Which player app to follow (Spotify by default). |
| `glassRefraction`, `glassBlur`, `glassTint`, `glassDispersion`, `glassRim`, `glassShadow` | The look of the glass. |
| `islandPosition`, `islandFreePlace`, `islandDrop`, `islandScale` | Where the island sits and how big it is. |
| `islandLyrics`, `islandProgress`, `islandCover` | What the compact island shows. |
| `equalizerGain` | Visualizer sensitivity, 50% to 200%. |
| `equalizerColorMode` | Visualizer colour: `cover` (from the artwork), `white`, or `custom`. |
| `nowPlayingToast`, `toastOnTrackChange` | Pop-ups when a track starts. |
| `animationSpeed`, `guiSize` | Overall animation speed and UI size. |
| `updateChecks` | Ask Modrinth once per launch whether a newer version is out. |

## How it works

- **Windows**: talks to the System Media Transport Controls through raw WinRT vtable calls over JNA, with no native
  helper or extra library. The visualizer uses WASAPI **process loopback**, so it hears only the player.
- **Linux**: reads players over **MPRIS** on D-Bus, and captures the player's own stream with `parec` or `pw-record`.
- **macOS**: drives Spotify and Apple Music through **AppleScript**.
- **Spectrum**: a small FFT turns the samples into 16 log-spaced bands from 50 Hz to 14 kHz, with slow automatic gain.
- **Lyrics** come from LRCLIB, **Spotify** data from the Web API with your own app, and **Yandex Music** controls
  from Ynison.
- **Rendering**: the island is a custom core shader drawing liquid glass over a blurred copy of the frame.

## Credits

- [Inter](https://github.com/rsms/inter) by The Inter Project Authors, under the SIL Open Font License 1.1
  ([license](src/main/resources/assets/glassify/font/inter_license.txt)).
- [LRCLIB](https://lrclib.net) for synced lyrics.
- [dbus-java](https://github.com/hypfvieh/dbus-java) for MPRIS on Linux.

## License

Glassify is released under the [MIT License](LICENSE).

<div align="center">

Made by [valkdz](https://github.com/valkdzx)

</div>
