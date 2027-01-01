<div align="center">

# 里乐 Liyue

**面向 Android 与 iOS 的开源音乐播放器：在线搜索、即点即播、离线保存与本地曲库管理**

[![Release](https://img.shields.io/github/v/release/wshuai190/liyue?label=release&color=1DB954)](../../releases/latest)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

简体中文 | [English](README_EN.md)

<img src="docs/screenshots/home.png" width="19%" alt="发现"/>
<img src="docs/screenshots/player.png" width="19%" alt="播放"/>
<img src="docs/screenshots/lyrics.png" width="19%" alt="歌词"/>
<img src="docs/screenshots/works.png" width="19%" alt="作品"/>
<img src="docs/screenshots/equalizer.png" width="19%" alt="均衡器"/>

</div>

## 简介

里乐是一个音乐应用，Android 版使用 Kotlin 与 Jetpack Compose 编写，iOS 版使用 SwiftUI 编写。它把在线搜索、流式播放、离线保存和本地曲库管理放在同一个应用里，不需要账号，没有广告和数据收集，所有个人数据只保存在设备本地。

## 目录

- [主要特性](#主要特性)
- [安装](#安装)
- [iOS 版](#ios-版)
- [构建](#构建)
- [配置](#配置)
- [架构](#架构)
- [设计说明](#设计说明)
- [测试](#测试)
- [隐私](#隐私)
- [参与贡献](#参与贡献)
- [免责声明](#免责声明)
- [致谢](#致谢)
- [许可证](#许可证)

## 主要特性

### 搜索与发现

- **聚合搜索**：按歌名或歌手搜索，结果按相关度重排，整集正片、合集和闲聊类视频自动降权；现场、伴奏、翻唱、改编等版本带标注。
- **流式播放**：搜索结果无需下载即可播放，并可同时保存到本地。
- **发现页**：继续播放、为你播放、最常听、热门歌曲榜，以及限定在可下载站点内的网页搜索。
- **连续电台（随便听听）**：根据曲库中常听的歌手与作品持续选歌，30 天内不重复，支持按歌曲或歌手屏蔽。
- **批量下载**：一次输入多个关键词，自动为每个关键词选取若干首单曲，并跳过曲库中已有的歌曲。

### 播放

- 基于 AndroidX Media3，完整支持通知栏、锁屏、耳机、蓝牙设备与穿戴设备的播放控制。
- **同步歌词**：逐句高亮、点击跳转、时间偏移、候选歌词切换、手动粘贴、双语对照。
- **音效**：系统均衡器与预设、低音增强、响度增益、倍速、跳过静音。
- **播放队列**：拖动排序、下一首播放、移除后撤销。
- **睡眠定时**：按时长或「播完当前歌曲」停止，后台与熄屏状态下同样生效。
- **播放缓存**：512 MB LRU 缓存，重复播放不再请求网络。
- 桌面小组件（4×1）。

### 曲库

- **自动分类**：按类型、作品、歌手归类；作品页汇总同一部动画或影视的主题曲、片头曲、片尾曲与插曲。
- **歌曲识别与去重**：从标题中解析歌名、歌手、所属作品和版本，用于去重、歌词匹配与标签写入。
- 歌手、专辑、文件夹封面墙；自建歌单与五种智能歌单；听歌统计。
- 多选操作、多种排序、标签编辑、系统回收站删除（可撤销）。
- 下载完成后自动写入规范的 ID3 标签并归档到对应文件夹。

### 数据

- 备份导出与恢复（收藏、歌单、播放记录、搜索历史）；支持 Android 系统自动备份。
- 可导入其他播放器导出的歌单文件（JSON）。

## 安装

以下为 Android 版；iOS 见 [iOS 版](#ios-版)。从 [Releases](../../releases/latest) 下载最新的 APK 并安装。

| 要求 | |
|---|---|
| 系统版本 | Android 8.0（API 26）及以上 |
| 处理器架构 | arm64-v8a |

首次启动时会联网更新内置的 yt-dlp，请稍候片刻。

## iOS 版

iOS 版是用 SwiftUI 重新编写的独立应用，位于 [`ios/`](ios/)，需要 iOS 16 及以上。

| 功能 | Android | iOS |
|---|:---:|:---:|
| 搜索、即点即播、下载、播放缓存 | ✓ | ✓ |
| 随便听听、热门榜单 | ✓ | ✓ |
| 同步歌词、队列、倍速、睡眠定时、后台与锁屏控制 | ✓ | ✓ |
| 曲库、歌单、收藏、中英文界面 | ✓ | ✓ |
| 均衡器、批量下载、网页搜索、AI 功能、备份、听歌统计、小组件 | ✓ | — |

**安装**：iOS 不允许直接安装未上架的应用。从 [Releases](../../releases) 下载 `Liyue-iOS-*-unsigned.ipa`，用 [AltStore](https://altstore.io) 或 [Sideloadly](https://sideloadly.io) 以自己的 Apple ID 签名安装。免费 Apple ID 签名的应用 7 天后需要重新签名，续签会保留数据。

**构建**：需要 Xcode 与 [XcodeGen](https://github.com/yonaskolb/XcodeGen)。

```bash
cd ios
xcodegen generate
open Liyue.xcodeproj
```

iOS 版使用 [YouTubeKit](https://github.com/alexeichhorn/YouTubeKit)（MIT）在设备上解析音频，以 M4A 格式保存。歌曲可以在「文件」App 中找到。

## 构建

**环境**：JDK 17、Android SDK（compileSdk 35）。Gradle 通过 Wrapper 提供，无需单独安装。

```bash
git clone https://github.com/wshuai190/liyue.git
cd liyue/android
VERSION_CODE=1 ./gradlew testReleaseUnitTest assembleRelease
```

`VERSION_CODE` 决定版本号，版本名为 `1.0.<VERSION_CODE>`。产物位于 `app/build/outputs/apk/release/`，为未签名的 APK，需使用自己的密钥签名后安装：

```bash
apksigner sign --ks my-release.jks --out liyue.apk \
  app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk
```

使用同一密钥签名的后续版本可以覆盖安装并保留应用数据。

## 配置

应用开箱即用，以下各项均为可选，在应用内「设置」中调整。

| 配置项 | 默认值 | 说明 |
|---|---|---|
| 语言 | 跟随系统 | 支持中文与英文；系统语言为中文时显示中文，否则显示英文，也可手动指定。 |
| 下载音质 | 192 kbps | MP3 码率。 |
| Keenable Key | 未设置 | 网页搜索默认使用 [Keenable](https://keenable.ai) 的免 Key 公开接口；填入个人 Key 可启用更多搜索模式。Key 通过 Android Keystore 加密后保存在本机。 |
| AI 功能 | 关闭 | 填入任一 OpenAI 兼容接口的地址、模型与 Key 后启用：自然语言找歌、标题整理、搜索词改写、歌词翻译。 |
| 响度统一 | 关闭 | 下载时对音频做响度归一化。 |
| 播放缓存 | 512 MB | 可在设置中查看占用并清空。 |

## 架构

```mermaid
flowchart LR
    UI["ui/<br/>Compose 界面"] --> VM["ViewModel"]
    VM --> SRC["搜索与排序<br/>Sources · SearchOrder"]
    VM --> DL["下载<br/>DownloadQueue · Downloader"]
    VM --> PC["PlayerConnection<br/>MediaController"]
    PC --> PS["PlaybackService<br/>Media3 ExoPlayer"]
    PS --> SR["StreamResolver<br/>StreamCache"]
    PS --> LIB["本地曲库<br/>MediaStore"]
    SRC --> YT["yt-dlp"]
    DL --> YT
    SR --> YT
    DL --> FF["FFmpeg"]
```

```
android/app/src/main/java/com/wshuai/liyue/
├── Sources.kt, SearchOrder.kt        搜索与结果排序
├── Downloader.kt, DownloadQueue.kt   下载、队列持久化与重试
├── Keenable.kt, DiscoveryLinks.kt    网页搜索与开放音频检索
├── Recommend.kt, RadioHistory.kt     连续电台
├── BulkDownload.kt                   批量下载
├── Backup.kt                         备份与恢复
├── ai/                               可选的 LLM 功能
├── player/                           播放服务、流解析与缓存、歌词、曲库、
│                                     歌单、统计、标签、音效
├── ui/                               Compose 界面
└── widget/                           桌面小组件
```

### 技术栈

| 类别 | 组件 |
|---|---|
| 语言与界面 | Kotlin 2.1、Jetpack Compose（Material 3） |
| 播放 | AndroidX Media3（ExoPlayer、MediaSession） |
| 媒体获取与转码 | [youtubedl-android](https://github.com/JunkFood02/youtubedl-android)（yt-dlp、FFmpeg） |
| 网络与图片 | OkHttp、Coil |
| 标签 | mp3agic |
| 构建 | Gradle 8.11、Android Gradle Plugin 8.7 |

## 设计说明

- **流式播放**：队列中的在线歌曲以页面地址作为占位，播放前才解析为真实的音频地址；地址过期或请求失败时自动重新解析。解析结果与音频数据分别缓存。
- **歌曲识别**：视频标题通常混有歌手、作品名、版本和宣传语。应用把标题解析为（歌名、歌手、作品、版本）四元组，同一四元组视为同一首歌；现场、伴奏、翻唱等版本彼此区分。简繁体在比较前统一。
- **歌词匹配**：依次查询 LRCLIB 与网易云音乐的公开歌词接口，并校验歌名与时长，避免匹配到同名的其他歌曲；可手动切换候选或粘贴歌词。
- **下载队列**：队列状态持久化，应用被终止后可恢复未完成的任务；失败任务自动重试。
- **删除**：通过系统回收站删除文件，支持撤销，不直接抹除数据。

## 测试

```bash
cd android
VERSION_CODE=1 ./gradlew testReleaseUnitTest
```

单元测试运行在 JVM 上，不需要设备或模拟器，覆盖搜索排序、歌曲识别、歌词解析与匹配、流地址解析、曲库分类、备份格式等核心逻辑。

## 隐私

- 没有账号系统，不包含任何统计、广告或崩溃上报组件。
- 网络请求仅在使用对应功能时发出：搜索词发送至搜索服务；歌词查询仅发送歌名与歌手；榜单与目录信息来自 Apple 的公开接口；AI 功能仅在用户配置并主动使用时，向用户指定的服务发送必要文本。
- 收藏、歌单、播放记录与各类 Key 均保存在设备本地。

## 参与贡献

欢迎通过 Issue 反馈问题或提出建议，也欢迎提交 Pull Request。提交前请确认：

1. `./gradlew testReleaseUnitTest` 全部通过；
2. 新增的逻辑附带相应的单元测试；
3. 改动范围与说明保持一致。

## 免责声明

本项目仅供个人学习与研究使用。应用本身不提供、不存储、不分发任何音乐内容，所有内容均来自用户自行访问的第三方网站。

使用者应遵守所在地区的法律法规及各内容平台的服务条款，仅对自己有权使用的内容进行播放与保存，并自行承担使用本软件产生的全部责任。请支持正版音乐与创作者。

## 致谢

里乐基于 [hyperdargo/MusicDownloader](https://github.com/hyperdargo/MusicDownloader) 的 Android 端发展而来，原项目说明见 [`docs/UPSTREAM_README.md`](docs/UPSTREAM_README.md)。

界面与功能设计参考了以下开源项目：[NeriPlayer](https://github.com/cwuom/NeriPlayer)、[Metrolist](https://github.com/MetrolistGroup/Metrolist)、[SimpMusic](https://github.com/maxrave-dev/SimpMusic)、[Spotube](https://github.com/team-spotube/spotube)、[OuterTune](https://github.com/OuterTune/OuterTune)、[Retro Music Player](https://github.com/RetroMusicPlayer/RetroMusicPlayer)、[Nuclear](https://github.com/nukeop/nuclear)。

包含的第三方代码与数据：

| 项目 | 许可证 | 用途 |
|---|---|---|
| [MusicLake](https://github.com/caiyonglong/MusicLake) | Apache-2.0 | 本地曲库查询与时间格式化的部分实现 |
| [OpenCC](https://github.com/BYVoid/OpenCC) | Apache-2.0 | 简繁转换字表 |

许可证文本见 [`android/app/src/main/assets/credits/`](android/app/src/main/assets/credits/)。

使用的服务与工具：[yt-dlp](https://github.com/yt-dlp/yt-dlp)、[Keenable](https://keenable.ai)、[LRCLIB](https://lrclib.net)、网易云音乐公开歌词接口、[Internet Archive](https://archive.org)、Apple iTunes Search API 与公开榜单。

## 许可证

本项目以 [MIT 许可证](LICENSE) 发布。
