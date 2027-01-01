# Third-party software in the desktop app

The installers contain these programs. Liyue runs them as separate processes.

| Program | Version | Licence | Source |
|---|---|---|---|
| yt-dlp (official release binary) | 2026.12.12 | Unlicense; the binary includes components under GPLv3+ and other licences, listed in its `THIRD_PARTY_LICENSES.txt` | https://github.com/yt-dlp/yt-dlp/tree/2026.12.12 |
| FFmpeg, unmodified source, built without GPL parts and with only what Liyue uses | 8.1.4 | LGPL v2.1 or later; v3 on Linux | https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz, build script: https://github.com/wshuai190/liyue/blob/main/engine/ffmpeg/build.sh |
| LAME, part of the FFmpeg build | 3.100 | LGPL v2 | https://lame.sourceforge.io |
| QuickJS-NG | 0.19.0 | MIT | https://github.com/quickjs-ng/quickjs/tree/v0.19.0 |

The macOS release of yt-dlp contains everything for two kinds of processor and Python more than once; the build keeps one of each.

After the first start they are in the `engine-…` folder of the app's data folder, where they can be replaced.

Libraries: Compose Multiplatform, Kotlin, kotlinx.coroutines, OkHttp and JNA (Apache-2.0), mp3agic, dbus-java and SLF4J (MIT), JSON-java (public domain).
