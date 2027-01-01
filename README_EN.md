<div align="center">

# Liyue 里乐

**An open-source music player for Android and iOS: online search, instant streaming, offline downloads and local library management**

[![Release](https://img.shields.io/github/v/release/wshuai190/liyue?label=release&color=1DB954)](../../releases/latest)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

[简体中文](README.md) | English

<img src="docs/screenshots/home.png" width="19%" alt="Discover"/>
<img src="docs/screenshots/player.png" width="19%" alt="Player"/>
<img src="docs/screenshots/lyrics.png" width="19%" alt="Lyrics"/>
<img src="docs/screenshots/works.png" width="19%" alt="Works"/>
<img src="docs/screenshots/equalizer.png" width="19%" alt="Equalizer"/>

</div>

## Overview

Liyue is a music app: the Android version is written in Kotlin with Jetpack Compose, the iOS version in SwiftUI. It combines online search, streaming, offline downloads and local library management in one app. It needs no account, has no ads or data collection, and keeps all personal data on the device. The interface is available in Chinese and English.

## Features

### Search and discovery

- **Search** by title or artist, re-ranked by relevance; full episodes, compilations and talk videos are demoted, and live, instrumental, cover and remix versions are labelled.
- **Streaming**: play a search result without downloading it, and optionally save it at the same time.
- **Discover page**: continue listening, picks for you, most played, a popular songs chart, and web search restricted to downloadable sites.
- **Endless radio**: keeps choosing songs based on the artists and works you play most, avoids repeats for 30 days, and lets you block a song or an artist.
- **Bulk download**: enter several keywords; a few tracks are picked for each, skipping songs already in the library.

### Playback

- Built on AndroidX Media3, with notification, lock screen, headset, Bluetooth and wearable controls.
- **Synced lyrics**: line highlighting, tap to seek, timing offset, alternative candidates, manual paste, translation lines.
- **Audio effects**: system equalizer with presets, bass boost, loudness gain, playback speed, silence skipping.
- **Queue**: drag to reorder, play next, remove with undo.
- **Sleep timer**: by duration or at the end of the current track; works in the background and with the screen off.
- **Playback cache**: 512 MB LRU; replays need no network.
- Home screen widget (4×1).

### Library

- **Automatic grouping** by type, work and artist; a work page gathers the opening, ending, theme and insert songs of one series or film.
- **Song identification and de-duplication**: titles are parsed into song, artist, work and version, used for de-duplication, lyric matching and tagging.
- Artist, album and folder grids; playlists and five smart playlists; listening statistics.
- Multi-select, several sort orders, tag editor, deletion through the system trash with undo.
- Downloads get clean ID3 tags and are filed into the matching folder.

### Data

- Export and restore backups (favourites, playlists, play history, search history); Android Auto Backup is supported.
- Imports playlist files (JSON) exported by other players.

## Installation

This section is for Android; see [iOS](#ios) for the iPhone version. Download the latest APK from [Releases](../../releases/latest).

| Requirement | |
|---|---|
| OS | Android 8.0 (API 26) or later |
| ABI | arm64-v8a |

On first launch the bundled yt-dlp updates itself, which needs a network connection and a short wait.

## iOS

The iOS version is a separate app written in SwiftUI, in [`ios/`](ios/). It needs iOS 16 or later.

| Feature | Android | iOS |
|---|:---:|:---:|
| Search, streaming, downloads, playback cache | ✓ | ✓ |
| Endless radio, popular songs chart | ✓ | ✓ |
| Synced lyrics, queue, playback speed, sleep timer, background and lock screen controls | ✓ | ✓ |
| Library, playlists, favourites, Chinese and English interface | ✓ | ✓ |
| Equalizer, bulk download, web search, AI features, backups, statistics, widget | ✓ | — |

**Installing**: iOS does not install apps from outside the App Store directly. Download `Liyue-iOS-*-unsigned.ipa` from [Releases](../../releases) and sign it with your own Apple ID using [AltStore](https://altstore.io) or [Sideloadly](https://sideloadly.io). With a free Apple ID the app must be re-signed every 7 days; its data is kept.

**Building**: needs Xcode and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```bash
cd ios
xcodegen generate
open Liyue.xcodeproj
```

Audio is read on the device with [YouTubeKit](https://github.com/alexeichhorn/YouTubeKit) (MIT) and saved as M4A. Saved songs are visible in the Files app.

## Building

**Requirements**: JDK 17 and the Android SDK (compileSdk 35). Gradle is provided by the wrapper.

```bash
git clone https://github.com/wshuai190/liyue.git
cd liyue/android
VERSION_CODE=1 ./gradlew testReleaseUnitTest assembleRelease
```

`VERSION_CODE` sets the version; the version name is `1.0.<VERSION_CODE>`. The output in `app/build/outputs/apk/release/` is unsigned and must be signed with your own key:

```bash
apksigner sign --ks my-release.jks --out liyue.apk \
  app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk
```

Later versions signed with the same key install over the existing app and keep its data.

## Configuration

The app works without any configuration. Everything below is optional and lives in the in-app settings.

| Setting | Default | Notes |
|---|---|---|
| Language | system | Chinese on Chinese systems, English otherwise; can be fixed to either. |
| Download quality | 192 kbps | MP3 bitrate. |
| Keenable key | none | Web search uses the keyless public endpoint of [Keenable](https://keenable.ai) by default; a personal key enables more search modes. The key is encrypted with the Android Keystore and stays on the device. |
| AI features | off | Enabled by entering the base URL, model and key of any OpenAI-compatible API: natural-language song lookup, title clean-up, query rewriting, lyric translation. |
| Loudness normalisation | off | Applied while downloading. |
| Playback cache | 512 MB | Usage is shown in settings and can be cleared. |

## Architecture

```mermaid
flowchart LR
    UI["ui/<br/>Compose screens"] --> VM["ViewModel"]
    VM --> SRC["Search and ranking<br/>Sources · SearchOrder"]
    VM --> DL["Downloads<br/>DownloadQueue · Downloader"]
    VM --> PC["PlayerConnection<br/>MediaController"]
    PC --> PS["PlaybackService<br/>Media3 ExoPlayer"]
    PS --> SR["StreamResolver<br/>StreamCache"]
    PS --> LIB["Local library<br/>MediaStore"]
    SRC --> YT["yt-dlp"]
    DL --> YT
    SR --> YT
    DL --> FF["FFmpeg"]
```

| Area | Components |
|---|---|
| Language and UI | Kotlin 2.1, Jetpack Compose (Material 3) |
| Playback | AndroidX Media3 (ExoPlayer, MediaSession) |
| Media retrieval and transcoding | [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (yt-dlp, FFmpeg) |
| Networking and images | OkHttp, Coil |
| Tagging | mp3agic |
| Build | Gradle 8.11, Android Gradle Plugin 8.7 |

### Design notes

- **Streaming**: online items sit in the queue as page addresses and are resolved to an audio URL just before playback; expired or failing URLs are resolved again. Resolutions and audio data are cached separately.
- **Song identity**: a title is parsed into (song, artist, work, version); equal tuples are the same song, while live, instrumental and cover versions stay distinct. Simplified and traditional Chinese are unified before comparison.
- **Lyric matching**: LRCLIB and the public NetEase lyric endpoint are queried in turn, with title and duration checks to avoid a different song of the same name.
- **Download queue**: persisted, so unfinished work resumes after the process is killed; failed items are retried.

## Testing

```bash
cd android
VERSION_CODE=1 ./gradlew testReleaseUnitTest
```

Unit tests run on the JVM without a device and cover search ranking, song identity, lyric parsing and matching, stream resolution, library grouping and the backup format.

## Privacy

- No accounts, analytics, ads or crash reporting.
- Network requests happen only when a feature is used: search terms go to the search service; lyric lookups send only the title and artist; charts and catalogue data come from Apple's public endpoints; AI features send the necessary text to the service you configured, and only when you use them.
- Favourites, playlists, play history and keys are stored on the device.

## Contributing

Issues and pull requests are welcome. Before submitting, make sure the unit tests pass and that new logic comes with tests.

## Disclaimer

This project is for personal study and research. The app does not provide, store or distribute any music; all content comes from third-party websites that the user chooses to access.

Users are responsible for complying with local law and the terms of service of each content platform, for playing and saving only content they are entitled to use, and for any consequence of using this software. Please support artists and licensed music.

## Acknowledgements

Liyue grew out of the Android client of [hyperdargo/MusicDownloader](https://github.com/hyperdargo/MusicDownloader); the original README is kept in [`docs/UPSTREAM_README.md`](docs/UPSTREAM_README.md).

Design and feature ideas were drawn from [NeriPlayer](https://github.com/cwuom/NeriPlayer), [Metrolist](https://github.com/MetrolistGroup/Metrolist), [SimpMusic](https://github.com/maxrave-dev/SimpMusic), [Spotube](https://github.com/team-spotube/spotube), [OuterTune](https://github.com/OuterTune/OuterTune), [Retro Music Player](https://github.com/RetroMusicPlayer/RetroMusicPlayer) and [Nuclear](https://github.com/nukeop/nuclear).

Third-party code and data included: [MusicLake](https://github.com/caiyonglong/MusicLake) (Apache-2.0; parts of the local library query and time formatting) and [OpenCC](https://github.com/BYVoid/OpenCC) (Apache-2.0; character conversion tables). Licence texts are in [`android/app/src/main/assets/credits/`](android/app/src/main/assets/credits/).

Services and tools: [yt-dlp](https://github.com/yt-dlp/yt-dlp), [Keenable](https://keenable.ai), [LRCLIB](https://lrclib.net), the public NetEase lyric endpoint, [Internet Archive](https://archive.org), Apple's iTunes Search API and public charts.

## License

Released under the [MIT License](LICENSE).
