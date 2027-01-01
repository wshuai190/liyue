<div align="center">

<img src="desktop/src/main/resources/icon.png" width="96" alt="Liyue icon"/>

# Liyue

**A free, open-source music player for Android, iOS, Windows, macOS and Linux.**<br/>
Search online, play instantly, keep songs offline.

[![Licence](https://img.shields.io/github/license/wshuai190/liyue?color=blue)](LICENSE)
[![Desktop](https://github.com/wshuai190/liyue/actions/workflows/desktop.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/desktop.yml)
[![iOS](https://github.com/wshuai190/liyue/actions/workflows/ios.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/ios.yml)
![Platforms](https://img.shields.io/badge/platforms-Android%20%7C%20iOS%20%7C%20Windows%20%7C%20macOS%20%7C%20Linux-lightgrey)

**English** | [简体中文](README_ZH.md)

<img src="docs/screenshots/desktop-home.png" width="76%" alt="Liyue on the desktop"/>

<img src="docs/screenshots/home.png" width="18%" alt="Discover on Android"/>
<img src="docs/screenshots/player.png" width="18%" alt="Player on Android"/>
<img src="docs/screenshots/lyrics.png" width="18%" alt="Lyrics on Android"/>
<img src="docs/screenshots/works.png" width="18%" alt="Songs by show on Android"/>

</div>

## Download

| Platform | Requires | Download |
|---|---|---|
| **Android** | 8.0 or later, arm64 | [APK](https://github.com/wshuai190/liyue/releases/latest) |
| **iOS** (beta) | 16 or later, sideloading | [Unsigned IPA](https://github.com/wshuai190/liyue/releases/download/ios-v1.0.0/Liyue-iOS-1.0.0-unsigned.ipa) |
| **Windows** | 10 or later, x64 | [Installer](https://github.com/wshuai190/liyue/releases/download/desktop-v1.1.0/Liyue-Desktop-1.1.0-Windows-x64.msi) · [Portable ZIP](https://github.com/wshuai190/liyue/releases/download/desktop-v1.1.0/Liyue-Desktop-1.1.0-Windows-x64-portable.zip) |
| **macOS** | 12 or later | [Apple silicon](https://github.com/wshuai190/liyue/releases/download/desktop-v1.1.0/Liyue-Desktop-1.1.0-macOS-AppleSilicon.dmg) · [Intel](https://github.com/wshuai190/liyue/releases/download/desktop-v1.1.0/Liyue-Desktop-1.1.0-macOS-Intel.dmg) |
| **Linux** | Debian or Ubuntu, x64 | [DEB](https://github.com/wshuai190/liyue/releases/download/desktop-v1.1.0/Liyue-Desktop-1.1.0-Linux-x64.deb) |

The apps are not signed with a paid developer certificate, so each system asks for confirmation once. See [Installation](#installation).

## Features

| | Android | Desktop | iOS |
|---|:---:|:---:|:---:|
| Online search, instant playback, playback cache | ✓ | ✓ | ✓ |
| Offline downloads | MP3, MP4 video | MP3, MP4 video | M4A |
| Radio based on your listening, charts | ✓ | ✓ | ✓ |
| Synced lyrics, queue, speed, sleep timer | ✓ | ✓ | ✓ |
| Library, playlists, favourites | ✓ | ✓ | ✓ |
| Automatic categories and filing | ✓ | ✓ | – |
| Equalizer | ✓ | ✓ | – |
| Bulk download, web search | ✓ | ✓ | – |
| Listening statistics, backup and restore | ✓ | ✓ | – |
| Optional AI features | ✓ | Library filter, lyric translation | – |
| Background playback, media keys and system media controls | ✓ | ✓ | ✓ |
| Tag editor, home-screen widget | ✓ | – | – |
| English and Chinese interface | ✓ | ✓ | ✓ |

**Search that understands songs.** Results are ranked by relevance. Full episodes, compilations and talk clips are moved down; live, karaoke and cover versions are labelled.

**A library that files itself.** Liyue reads the song, artist, show and version from messy video titles. It uses them for tags, folders, duplicate detection and lyrics.

**A second source.** When YouTube refuses your network, the Android and desktop apps look for the same recording on Bilibili and use that instead.

**Radio.** Radio keeps choosing new songs from the artists and shows you listen to, without repeating any for 30 days.

**Private by design.** No account, ads, analytics or crash reporting. Your data stays on your device.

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

Drag Liyue to Applications and open it. If macOS blocks it, go to *System Settings → Privacy & Security* and choose *Open Anyway*.
</details>

<details>
<summary><b>Linux</b></summary>

```bash
sudo apt install libpulse0 libxcb-shm0 ./Liyue-Desktop-1.1.0-Linux-x64.deb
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
| MP3 quality | 192 kbps | |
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
| Android | JDK 17, Android SDK 35 | `cd android && VERSION_CODE=1 ./gradlew testReleaseUnitTest assembleRelease` |
| Desktop | JDK 21 | `cd desktop && ./gradlew run`<br/>Installers: `packageDmg`, `packageMsi`, `packageDeb` |
| iOS | Xcode, [XcodeGen](https://github.com/yonaskolb/XcodeGen) | `cd ios && xcodegen generate && open Liyue.xcodeproj` |

Sign the Android APK with your own key before installing it. The desktop build downloads yt-dlp, FFmpeg and QuickJS from their official releases and checks their SHA-256 hashes.

### Tests

| App | Command | Covers |
|---|---|---|
| Android | `./gradlew testReleaseUnitTest` | Ranking, song recognition, lyrics, library, backups |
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
