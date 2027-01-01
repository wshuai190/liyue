# Third-party software in the desktop app

The installers contain these unmodified programs. Liyue runs them as separate processes.

| Program | Version | Licence | Source |
|---|---|---|---|
| yt-dlp (official release binary) | 2026.12.12 | Unlicense; the binary includes components under GPLv3+ and other licences, listed in its `THIRD_PARTY_LICENSES.txt` | https://github.com/yt-dlp/yt-dlp/tree/2026.12.12 |
| FFmpeg, built by the Bytedeco project without GPL parts | 7.1.1 | LGPL v3 or later | https://ffmpeg.org/releases/ffmpeg-7.1.1.tar.xz, build scripts: https://github.com/bytedeco/javacpp-presets/tree/1.5.12/ffmpeg |
| QuickJS-NG | 0.19.0 | MIT | https://github.com/quickjs-ng/quickjs/tree/v0.19.0 |

After the first start they are in the `engine-…` folder of the app's data folder, where they can be replaced.

Libraries: Compose Multiplatform, Kotlin, kotlinx.coroutines, OkHttp and JNA (Apache-2.0), mp3agic, dbus-java and SLF4J (MIT), JSON-java (public domain).
