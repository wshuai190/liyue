<div align="center">

<img src="desktop/src/main/resources/icon.png" width="96" alt="里乐图标"/>

# 里乐 Liyue

**手机和电脑都能用的音乐播放器。**<br/>
Android · iOS · Windows · macOS · Linux

[![Release](https://img.shields.io/github/v/release/wshuai190/liyue?label=release&color=3DDC84)](https://github.com/wshuai190/liyue/releases/latest)
[![Licence](https://img.shields.io/github/license/wshuai190/liyue?color=blue)](LICENSE)
[![Android](https://github.com/wshuai190/liyue/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/android.yml)
[![Desktop](https://github.com/wshuai190/liyue/actions/workflows/desktop.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/desktop.yml)
[![iOS](https://github.com/wshuai190/liyue/actions/workflows/ios.yml/badge.svg?branch=main)](https://github.com/wshuai190/liyue/actions/workflows/ios.yml)

[English](README.md) | **简体中文**

<img src="docs/screenshots/zh/desktop-library.png" width="82%" alt="电脑版曲库与同步歌词"/>
<br/><br/>

<img src="docs/screenshots/zh/android-home.png" width="20%" alt="安卓版搜索页，带最近播放"/>
<img src="docs/screenshots/zh/android-library.png" width="20%" alt="安卓版曲库"/>
<img src="docs/screenshots/zh/android-menu.png" width="20%" alt="安卓版长按菜单"/>
<img src="docs/screenshots/zh/android-player.png" width="20%" alt="安卓版播放页"/>

</div>

里乐（Liyue）是一个免费开源的音乐播放器。输入歌名就能听；点一下下载，就能离线保存，歌名、歌手、封面和歌词都整理好。不用注册，不用设置，没有广告。

## 下载

| 平台 | 要求 | 下载 |
|---|---|---|
| **Android** | 8.0 及以上，arm64 | [APK](https://github.com/wshuai190/liyue/releases/latest) |
| **iOS**（测试版） | 16 及以上，需自行签名 | [未签名 IPA](https://github.com/wshuai190/liyue/releases/download/ios-v1.3.2/Liyue-iOS-1.3.2-unsigned.ipa) |
| **Windows** | 10 及以上，x64 | [安装包](https://github.com/wshuai190/liyue/releases/download/desktop-v1.3.2/Liyue-Desktop-1.3.2-Windows-x64.msi) · [免安装 ZIP](https://github.com/wshuai190/liyue/releases/download/desktop-v1.3.2/Liyue-Desktop-1.3.2-Windows-x64-portable.zip) |
| **macOS** | 12 及以上 | [Apple 芯片](https://github.com/wshuai190/liyue/releases/download/desktop-v1.3.2/Liyue-Desktop-1.3.2-macOS-AppleSilicon.dmg) · [Intel](https://github.com/wshuai190/liyue/releases/download/desktop-v1.3.2/Liyue-Desktop-1.3.2-macOS-Intel.dmg) |
| **Linux** | Debian 或 Ubuntu，x64 | [DEB](https://github.com/wshuai190/liyue/releases/download/desktop-v1.3.2/Liyue-Desktop-1.3.2-Linux-x64.deb) |

应用没有使用付费的开发者证书签名，首次打开时系统会要求确认，见[安装说明](#安装说明)。

## 功能

### 找歌和播放

- **懂歌的搜索。** 结果按相关度排序。整集正片、合集和闲聊视频自动靠后，现场、伴奏、翻唱会标注出来。
- **即点即播。** 不用先下载。听过的歌会留在缓存里，再听不用联网。
- **随便听听。** 根据你常听的歌手和作品一直放新歌，30 天内不重复。
- **多个来源。** 同时搜索 YouTube、哔哩哔哩和 SoundCloud。YouTube 拒绝当前网络时，会自动改用另外两家的同一首歌。
- **搬来其他平台的歌单。** 粘贴网易云音乐、QQ 音乐、酷狗、酷我、咪咕、汽水音乐、Apple Music、Spotify、TIDAL 或 Deezer 的歌单、专辑、单曲链接，里乐读出歌名，再从能免费听的地方播放或下载每一首。
- **每首歌都有菜单。** 在任何地方长按一首歌，就能下一首播放、加入队列、下载、分享，或找同一歌手的歌。

### 下载和整理

- **下载即整理。** 从杂乱的视频标题里识别歌名、歌手、作品和版本，自动命名、写标签、归档。
- **原始音质。** 来源是什么音质就存成什么，格式为 M4A，带封面和标签，不再二次压缩。需要时也可以存 MP3，或最高 4K 的 MP4 视频。
- **不重复。** 同一首歌换了标题也认得出来，批量下载会跳过已有的。

### 听歌

- **同步歌词**：逐句高亮，可更换候选歌词、调整时间。
- **均衡器、倍速和睡眠定时。**
- **歌单、收藏和自动歌单**，例如最常听、很久没听。
- **听歌统计**，全部在本机计算。
- **媒体键、耳机按键和系统自带的播放控制。**

<p align="center">
<img src="docs/screenshots/zh/desktop-sound.png" width="48%" alt="均衡器、倍速与睡眠定时"/>
<img src="docs/screenshots/zh/desktop-stats.png" width="48%" alt="听歌统计"/>
</p>

### 各平台功能对照

| | Android | 电脑 | iOS |
|---|:---:|:---:|:---:|
| 搜索、即点即播、随便听听、榜单 | ✓ | ✓ | ✓ |
| 歌词、队列、倍速、睡眠定时 | ✓ | ✓ | ✓ |
| 曲库、歌单、收藏 | ✓ | ✓ | ✓ |
| 系统媒体控制 | ✓ | ✓ | ✓ |
| 中英文界面 | ✓ | ✓ | ✓ |
| 下载 | M4A、MP3、MP4 | M4A、MP3、MP4 | M4A |
| 均衡器、批量下载、听歌统计 | ✓ | ✓ | ✓ |
| 自动归档、网页搜索、备份 | ✓ | ✓ | – |
| AI 功能（可选） | ✓ | 一句话挑歌、歌词翻译 | – |
| 标签编辑、桌面小组件 | ✓ | – | – |

## 安装说明

<details>
<summary><b>Android</b></summary>

打开 APK，按提示允许浏览器安装未知应用。如果 Play 保护机制提醒开发者未知，选择「更多详情 → 仍然安装」。新版可以直接覆盖安装，数据会保留。
</details>

<details>
<summary><b>iOS</b></summary>

用 [AltStore](https://altstore.io) 或 [Sideloadly](https://sideloadly.io) 以自己的 Apple ID 签名安装。免费 Apple ID 每 7 天需要重新签名，数据会保留。歌曲可以在「文件」App 中找到。
</details>

<details>
<summary><b>Windows</b></summary>

如果出现 SmartScreen 提示，选择「更多信息 → 仍要运行」。免安装版解压后运行 `Liyue.exe` 即可。
</details>

<details>
<summary><b>macOS</b></summary>

把 Liyue 拖进「应用程序」后打开。系统会提示「Apple 无法验证 Liyue 是否包含恶意软件」。这表示应用没有送交苹果审核（需要付费开发者账号），并不是发现了问题。点「完成」，再到「系统设置 → 隐私与安全性」，拉到最下面点「仍要打开」。只需要做一次。
</details>

<details>
<summary><b>Linux</b></summary>

```bash
sudo apt install libpulse0 libxcb-shm0 ./Liyue-Desktop-1.3.2-Linux-x64.deb
```
</details>

### 电脑版快捷键

| 按键 | 作用 |
|---|---|
| 媒体键、耳机按键 | 播放、暂停、上一首、下一首，窗口在后台时也有效 |
| 空格 | 播放或暂停 |
| ← / → | 后退或前进 10 秒 |
| Ctrl 或 ⌘ + ← / → | 上一首或下一首 |
| Ctrl 或 ⌘ + ↑ / ↓ | 音量 |

## 配置

开箱即用，以下各项都是可选的，在「设置」中调整。

| 配置项 | 默认值 | 说明 |
|---|---|---|
| 语言 | 跟随系统 | 中文或英文 |
| 音频格式（Android、电脑版） | 原始音质 M4A | 可选“省空间”，同为 M4A，约一半大小；也可改为 128–320 kbps 的 MP3，适合不支持 M4A 的设备 |
| MP4 视频（Android、电脑版） | 1080p | 来源提供时最高 4K |
| 音乐文件夹（电脑版） | `Music/Liyue` | 放进去的音乐会自动进入曲库 |
| 统一响度 | 关闭 | 下载时按 EBU R128 归一化 |
| [Keenable](https://keenable.ai) Key | 未设置 | 网页搜索默认用免费公开接口；个人 Key 可在 Android 版启用更多搜索模式 |
| AI 服务 | 关闭 | 任一 OpenAI 兼容接口 |

各类 Key 加密保存。Android 版的加密密钥在系统密钥库中；电脑版的存放在只有当前用户可读的文件里。

## 从源码构建

```bash
git clone https://github.com/wshuai190/liyue.git
```

| 应用 | 环境 | 命令 |
|---|---|---|
| Android | JDK 17、Android SDK 35 | `cd android && ./gradlew testReleaseUnitTest assembleRelease` |
| 电脑版 | JDK 21 | `cd desktop && ./gradlew run`<br/>安装包：`packageDmg`、`packageMsi`、`packageDeb` |
| iOS | Xcode、[XcodeGen](https://github.com/yonaskolb/XcodeGen) | `cd ios && xcodegen generate && open Liyue.xcodeproj` |

Android 的 APK 需用自己的密钥签名后安装。构建时会下载所需组件并校验 SHA-256：yt-dlp 和 QuickJS 来自官方发布页；精简版 FFmpeg 由 [`engine/ffmpeg/build.sh`](engine/ffmpeg/build.sh) 编译，来自[本仓库的发布页](https://github.com/wshuai190/liyue/releases/tag/engine-3)。

### 测试

| 应用 | 命令 | 覆盖范围 |
|---|---|---|
| Android | `./gradlew testReleaseUnitTest` | 排序、歌曲识别、歌词、曲库、备份 |
| Android（设备上） | `./gradlew connectedDebugAndroidTest` | 操作真实应用：切页、播放、后台、歌单、设置、语言 |
| 电脑版 | `./gradlew test` | 共用逻辑，以及真实窗口中的播放、跳转、视频、歌单和语言切换 |
| iOS | 在 `ios/LiyueCore` 中运行 `swift test` | 核心逻辑；界面测试在 CI 中运行 |

## 架构

| 目录 | 内容 |
|---|---|
| [`android/`](android/) | Android 应用，以及与电脑版共用的 Kotlin 代码（搜索、识别、下载队列、歌词、电台、统计） |
| [`desktop/`](desktop/) | 电脑版，基于 Compose Multiplatform。直接编译共用代码，用少量替身实现其中用到的 Android 类 |
| [`ios/`](ios/) | iOS 应用（SwiftUI）与核心逻辑包 `LiyueCore` |

架构图见[英文版](README.md#architecture)。

## 隐私

只有在使用相应功能时才会联网：

- **搜索与播放**：搜索词发送给搜索服务，音频来自你播放的网站。
- **歌词**：歌名与歌手发送给 LRCLIB 或网易云音乐。
- **榜单与目录**：读取 Apple 的公开接口。
- **AI**：仅在你配置后，把所需文字发送给你指定的服务。
- **引擎更新**：Android 与电脑版每天检查一次 yt-dlp 新版本。

## 参与贡献

欢迎提交 Issue 和 Pull Request。请让每次改动保持聚焦，为新逻辑补充测试，并确保所改应用的测试通过。改动共用的 Kotlin 文件时，Android 与电脑版的测试都要通过。

## 免责声明

里乐仅供个人学习与研究使用，不存储、不分发任何音乐；所有内容均来自用户自行访问的第三方网站。使用者应遵守当地法律与各平台条款，只保存自己有权保存的内容，并自行承担责任。请支持正版音乐与创作者。

## 致谢

Android 版由 [hyperdargo/MusicDownloader](https://github.com/hyperdargo/MusicDownloader) 发展而来（[原项目说明](docs/UPSTREAM_README.md)）。完整的参考项目、依赖与许可证说明见[英文版](README.md#acknowledgements)和 [`desktop/THIRD_PARTY.md`](desktop/THIRD_PARTY.md)。

## 许可证

[MIT](LICENSE)
