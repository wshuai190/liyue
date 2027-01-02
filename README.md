<div align="center">

<img src="desktop/src/main/resources/icon.png" width="96" alt="Liyue icon"/>

# Liyue

**One music player for your phone and your computer.**<br/>
Android · iOS · Windows · macOS · Linux

[![Release](https://img.shields.io/github/v/release/wshuai190/liyue?label=release&color=3DDC84)](https://github.com/wshuai190/liyue/releases/latest)
[![Licence](https://img.shields.io/github/license/wshuai190/liyue?color=blue)](LICENSE)
[![Android](https://github.com/wshuai190/liyue/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/android.yml)
[![Desktop](https://github.com/wshuai190/liyue/actions/workflows/desktop.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/desktop.yml)
[![iOS](https://github.com/wshuai190/liyue/actions/workflows/ios.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/ios.yml)

**English** | [简体中文](README_ZH.md)

<img src="docs/screenshots/en/desktop-library.png" width="82%" alt="The library with synced lyrics, on a computer"/>
<br/><br/>

<img src="docs/screenshots/en/android-home.png" width="20%" alt="Search page with recently played songs, on Android"/>
<img src="docs/screenshots/en/android-library.png" width="20%" alt="Library, on Android"/>
<img src="docs/screenshots/en/android-menu.png" width="20%" alt="The menu of a song, on Android"/>
<img src="docs/screenshots/en/android-player.png" width="20%" alt="Now playing, on Android"/>

</div>

Liyue (里乐, *lǐ yuè*) is a free and open-source music player. Type the name of a song and it plays. Press download and it is yours offline, with the right title, artist, cover and lyrics. There is no account to create, nothing to set up, and no advertising.

## Download

| Platform | Requires | Download |
|---|---|---|
| **Android** | 8.0 or later, arm64 | [APK](https://github.com/wshuai190/liyue/releases/latest) |
| **iOS** (beta) | 16 or later, sideloading | [Unsigned IPA](https://github.com/wshuai190/liyue/releases/download/ios-v1.2.0/Liyue-iOS-1.2.0-unsigned.ipa) |
| **Windows** | 10 or later, x64 | [Installer](https://github.com/wshuai190/liyue/releases/download/desktop-v1.2.3/Liyue-Desktop-1.2.3-Windows-x64.msi) · [Portable ZIP](https://github.com/wshuai190/liyue/releases/download/desktop-v1.2.3/Liyue-Desktop-1.2.3-Windows-x64-portable.zip) |
| **macOS** | 12 or later | [Apple silicon](https://github.com/wshuai190/liyue/releases/download/desktop-v1.2.3/Liyue-Desktop-1.2.3-macOS-AppleSilicon.dmg) · [Intel](https://github.com/wshuai190/liyue/releases/download/desktop-v1.2.3/Liyue-Desktop-1.2.3-macOS-Intel.dmg) |
| **Linux** | Debian or Ubuntu, x64 | [DEB](https://github.com/wshuai190/liyue/releases/download/desktop-v1.2.3/Liyue-Desktop-1.2.3-Linux-x64.deb) |

The apps are not signed with a paid developer certificate, so each system asks for confirmation once. See [Installation](#installation).

## Features

### Find and play

- **Search that understands songs.** Results are ranked by relevance. Full episodes, compilations and talk clips move down; live, karaoke and cover versions are labelled.
- **Instant playback.** Results play at once, without downloading first. What you have heard is kept in a cache and plays again offline.
- **Radio.** An endless stream of new songs, chosen from the artists and shows you listen to, without repeats for 30 days.
- **Several sources.** YouTube, Bilibili and SoundCloud are searched together. When YouTube refuses your network, Liyue uses the same recording from one of the others.
- **Your playlists from other services.** Paste a link to a playlist, album or song of NetEase Cloud Music, QQ Music, Kugou, Kuwo, Migu, Qishui, Apple Music, Spotify, TIDAL or Deezer. Liyue reads the names and plays or saves each song from a site where it can be heard for free.
- **A menu for every song.** Press and hold a song anywhere to play it next, queue it, save it, share it or find more by the same artist.

### Keep

- **Downloads that arrive tidy.** Liyue works out song, artist, show and version from messy video titles, then names, tags and files each download.
- **Original quality.** Songs are saved as the source has them, in M4A with cover and tags, and are not compressed a second time. MP3 and MP4 video up to 4K are there when you want them.
- **No duplicates.** The same song is recognised under different titles. Bulk download skips what you already have.

### Listen

- **Synced lyrics** that follow the song line by line, with alternatives to choose from and timing you can adjust.
- **Equalizer, playback speed and sleep timer.**
- **Playlists, favourites and automatic lists** such as most played and not played lately.
- **Listening statistics**, worked out on your device.
- **Media keys, headset buttons and the system's own player controls.**

<p align="center">
<img src="docs/screenshots/en/desktop-sound.png" width="48%" alt="Equalizer, speed and sleep timer"/>
<img src="docs/screenshots/en/desktop-stats.png" width="48%" alt="Listening statistics"/>
</p>

### What each app has

| | Android | Desktop | iOS |
|---|:---:|:---:|:---:|
| Search, instant playback, radio, charts | ✓ | ✓ | ✓ |
| Lyrics, queue, speed, sleep timer | ✓ | ✓ | ✓ |
| Library, playlists, favourites | ✓ | ✓ | ✓ |
| System media controls | ✓ | ✓ | ✓ |
| English and Chinese interface | ✓ | ✓ | ✓ |
| Downloads | M4A, MP3, MP4 | M4A, MP3, MP4 | M4A |
| Equalizer, bulk download, statistics | ✓ | ✓ | ✓ |
| Automatic filing, web search, backup | ✓ | ✓ | – |
| Optional AI features | ✓ | Library filter, lyric translation | – |
| Tag editor, home-screen widget | ✓ | – | – |

## Installation

<details>
<summary><b>Android</b></summary>

Open the APK and allow your browser to install unknown apps when asked. Play Protect may warn about an unknown developer; choose *More details → Install anyway*. Later versions install over the old one and keep your data.
</details>

<details>
<summary><b>iOS</b></summary>

Sign and install the IPA with your own Apple ID, using [AltStore](https://altstore.io) or [Sideloadly](https://sideloadly.io). Apps signed with a free Apple ID must be signed again every 7 days; your data is kept. Songs are visible in the Files app.
</details>

<details>
<summary><b>Windows</b></summary>

If SmartScreen appears, choose *More info → Run anyway*. The portable ZIP needs no installation: extract it and run `Liyue.exe`.
</details>

<details>
<summary><b>macOS</b></summary>

Drag Liyue to Applications and open it. macOS says that “Apple could not verify Liyue is free of malware”. This means the app has not been sent to Apple for review, which needs a paid developer account; nothing was found in it. Choose *Done*, then go to *System Settings → Privacy & Security*, scroll down and choose *Open Anyway*. This is needed once.
</details>

<details>
<summary><b>Linux</b></summary>

```bash
sudo apt install libpulse0 libxcb-shm0 ./Liyue-Desktop-1.2.3-Linux-x64.deb
```
</details>

### Desktop shortcuts

| Key | Action |
|---|---|
| Media keys, headset buttons | Play, pause, previous, next, also while the window is in the background |
| Space | Play or pause |
| ← / → | Back or forward 10 seconds |
| Ctrl or ⌘ + ← / → | Previous or next song |
| Ctrl or ⌘ + ↑ / ↓ | Volume |

## Configuration

Liyue works without any setup. Everything here is optional and found in Settings.

| Setting | Default | Notes |
|---|---|---|
| Language | System | English or Chinese |
| Audio format (Android, desktop) | Original, M4A | Space saver: M4A at about half the size. Or MP3 at 128 to 320 kbps, for devices that cannot play M4A |
| MP4 video (Android, desktop) | 1080p | Up to 4K, when the source offers it |
| Music folder (desktop) | `Music/Liyue` | Any music you put there joins the library |
| Even out loudness | Off | EBU R128 normalisation while downloading |
| [Keenable](https://keenable.ai) key | None | Web search uses the free public endpoint; a personal key unlocks more search modes on Android |
| AI service | Off | Any OpenAI-compatible endpoint |

API keys are stored encrypted. Android keeps the encryption key in the system keystore. The desktop app keeps it in a file that only your user account can read.

## Building from source

```bash
git clone https://github.com/wshuai190/liyue.git
```

| App | Requires | Commands |
|---|---|---|
| Android | JDK 17, Android SDK 35 | `cd android && ./gradlew testReleaseUnitTest assembleRelease` |
| Desktop | JDK 21 | `cd desktop && ./gradlew run`<br/>Installers: `packageDmg`, `packageMsi`, `packageDeb` |
| iOS | Xcode, [XcodeGen](https://github.com/yonaskolb/XcodeGen) | `cd ios && xcodegen generate && open Liyue.xcodeproj` |

Sign the Android APK with your own key before installing it. The builds download what they include and check its SHA-256 hash: yt-dlp and QuickJS from their official releases, and a small FFmpeg made by [`engine/ffmpeg/build.sh`](engine/ffmpeg/build.sh) from [this repository's releases](https://github.com/wshuai190/liyue/releases/tag/engine-3).

### Tests

| App | Command | Covers |
|---|---|---|
| Android | `./gradlew testReleaseUnitTest` | Ranking, song recognition, lyrics, library, backups |
| Android, on a device | `./gradlew connectedDebugAndroidTest` | The real app: tabs, playback, background, playlists, settings, language |
| Desktop | `./gradlew test` | The shared logic, plus the real window: playback, seeking, video, playlists, language |
| iOS | `swift test` in `ios/LiyueCore` | Core logic; UI tests run in CI |

## Architecture

```mermaid
flowchart TB
    subgraph Shared["Shared Kotlin code"]
        S["Search and ranking"]
        R["Song recognition"]
        Q["Download queue"]
        L["Lyrics · Radio · Statistics"]
    end
    A["Android app<br/>Jetpack Compose · Media3"] --> Shared
    D["Desktop app<br/>Compose Multiplatform · FFmpeg audio"] --> Shared
    Shared --> E["yt-dlp · FFmpeg"]
    I["iOS app<br/>SwiftUI · AVFoundation"] --> C["LiyueCore (Swift)"] --> Y["YouTubeKit"]
```

| Folder | Contents |
|---|---|
| [`android/`](android/) | Android app, and the Kotlin code shared with the desktop app |
| [`desktop/`](desktop/) | Desktop app. It compiles the shared files directly; small stand-ins replace the few Android classes they use |
| [`ios/`](ios/) | iOS app and the `LiyueCore` Swift package |

## Privacy

Liyue only contacts a service when you use the feature that needs it:

- **Search and playback**: the search words go to the search service, and audio comes from the site you play from.
- **Lyrics**: the song and artist names go to LRCLIB or NetEase Cloud Music.
- **Charts and catalogue**: read from Apple's public endpoints.
- **AI**: the text needed for your request goes to the service you configured, and only if you configured one.
- **Engine updates**: Android and desktop check for a new yt-dlp once a day.

## Contributing

Issues and pull requests are welcome. Please keep each change focused, add tests for new logic, and make sure the tests of the app you changed pass. Changes to shared Kotlin files need both the Android and desktop tests.

## Disclaimer

Liyue is intended for personal and educational use. It does not host or distribute any music; all content comes from third-party sites that the user chooses to access. You are responsible for following the law and the terms of those sites, and for only saving content you have the right to keep. Please support the artists.

## Acknowledgements

The Android app grew out of [hyperdargo/MusicDownloader](https://github.com/hyperdargo/MusicDownloader) ([original README](docs/UPSTREAM_README.md)). Its design was informed by [NeriPlayer](https://github.com/cwuom/NeriPlayer), [Metrolist](https://github.com/MetrolistGroup/Metrolist), [SimpMusic](https://github.com/maxrave-dev/SimpMusic), [Spotube](https://github.com/team-spotube/spotube), [OuterTune](https://github.com/OuterTune/OuterTune), [Retro Music Player](https://github.com/RetroMusicPlayer/RetroMusicPlayer) and [Nuclear](https://github.com/nukeop/nuclear).

Liyue is built on [yt-dlp](https://github.com/yt-dlp/yt-dlp), [FFmpeg](https://ffmpeg.org), [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), [YouTubeKit](https://github.com/alexeichhorn/YouTubeKit), [AndroidX Media3](https://github.com/androidx/media), [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform), [LRCLIB](https://lrclib.net) and [Keenable](https://keenable.ai). It includes adapted code from [MusicLake](https://github.com/caiyonglong/MusicLake) and character tables from [OpenCC](https://github.com/BYVoid/OpenCC), both under Apache-2.0. Licence texts are in [`android/app/src/main/assets/credits/`](android/app/src/main/assets/credits/); programs shipped with the desktop app are listed in [`desktop/THIRD_PARTY.md`](desktop/THIRD_PARTY.md).

## Licence

[MIT](LICENSE)
