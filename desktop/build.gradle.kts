import java.net.URI
import java.security.MessageDigest
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.1.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.0"
    id("org.jetbrains.compose") version "1.7.3"
}

val appVersion = "1.1.0"

// ---- Code shared with the Android app: these files are compiled from its source folder as they are. ----
val androidSources = "../android/app/src/main/java"
val sharedFiles = listOf(
    "BulkDownload", "Backup", "Catalog", "Charts", "CleanTags", "DiscoveryLinks", "DownloadQueue", "DownloadStore",
    "I18n", "Keenable", "MainViewModel", "MediaError", "Model", "OpenSearch", "OpenTransfer", "RadioHistory", "Recommend",
    "SearchHistory", "SearchOrder", "SecondSource", "Sources", "VideoQuality", "YouTubeCookies", "ai/AiEngine", "ai/AiFeatures",
    "player/Browse", "player/Categories", "player/Favourites", "player/Format", "player/Hanzi", "player/LakeTime",
    "player/LibraryFilter", "player/LibrarySort", "player/Lyrics", "player/Mix", "player/PlayStats",
    "player/PlaybackFailureGuard", "player/PlayerPrefs", "player/Playlists", "player/SmartLists", "player/SongIdentity",
    "player/StatsSummary", "player/StreamResolver", "player/TagText", "player/Works",
)
// Tests of the shared files that do not touch Android-only classes.
val sharedTests = listOf(
    "BackupTest", "CatalogTest", "ChartsTest", "DiscoveryLinksTest", "I18nTest", "OpenSearchTest",
    "OpenTransferTest", "RadioHistoryTest", "SearchHistoryTest", "SearchOrderTest", "VideoQualityTest", "ai/AiFeaturesTest", "player/BrowseTest",
    "player/LibraryFilterTest", "player/LibrarySortTest", "player/LyricsTest", "player/MixTest",
    "player/PlayStatsTest", "player/PlaybackFailureGuardTest", "player/PlaylistsTest", "player/SmartListsTest",
    "player/SongIdentityTest", "player/StatsSummaryTest",
)

/** Copies only the listed files, so the IDE and the compiler never see the rest of the Android app. */
fun copyShared(name: String, from: String, files: List<String>) = tasks.register<Sync>(name) {
    from(from) { files.forEach { include("com/wshuai/liyue/$it.kt") } }
    into(layout.buildDirectory.dir("shared/$name"))
    doLast {
        val found = destinationDir.walk().count { it.extension == "kt" }
        check(found == files.size) { "$found of ${files.size} shared files found" }
    }
}
val sharedMain = copyShared("sharedMain", androidSources, sharedFiles)
val sharedTest = copyShared("sharedTest", "../android/app/src/test/java", sharedTests)

kotlin {
    jvmToolchain(21)
    sourceSets {
        main { kotlin.srcDir(sharedMain) }
        test { kotlin.srcDir(sharedTest) }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.mpatric:mp3agic:0.9.1")
    implementation("org.json:json:20240303")
    // Media keys and the system's player panel: native calls on macOS and Windows, D-Bus on Linux.
    implementation("net.java.dev.jna:jna:5.19.1")
    implementation("com.github.hypfvieh:dbus-java-core:5.2.2")
    implementation("com.github.hypfvieh:dbus-java-transport-native-unixsocket:5.2.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation(compose.desktop.uiTestJUnit4)
}

// ---- The engine: yt-dlp, FFmpeg and QuickJS, fetched from their official releases and shipped with the app. ----
class Part(val url: String, val sha256: String, val zipped: Boolean, val target: String)

val ytDlp = "https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.12"
val ffmpeg = "https://repo1.maven.org/maven2/org/bytedeco/ffmpeg/7.1.1-1.5.12/ffmpeg-7.1.1-1.5.12"
val quickJs = "https://github.com/quickjs-ng/quickjs/releases/download/v0.19.0"
val engines = mapOf(
    "macos-arm64" to listOf(
        Part("$ytDlp/yt-dlp_macos.zip", "29148ce37b511c90c7df1972b0c42746b20eef22dfc307224a1364ca3b5e1991", true, "yt-dlp"),
        Part("$ffmpeg-macosx-arm64.jar", "77261ee565fdd9dbc691a8912f6d5c14457cca6ae162a4666cacdb6756a273b0", true, "ffmpeg"),
        Part("$quickJs/qjs-darwin-arm64", "7d5cb645b74e3c3f69b5b3b1c0467851d8d6e597c6edff12f60492a5af09e662", false, "qjs"),
    ),
    "macos-x64" to listOf(
        Part("$ytDlp/yt-dlp_macos.zip", "29148ce37b511c90c7df1972b0c42746b20eef22dfc307224a1364ca3b5e1991", true, "yt-dlp"),
        Part("$ffmpeg-macosx-x86_64.jar", "6494ead60e210b038071f3f5403bfd08b62fb10eab9fb6cabc4fce944ab6e38c", true, "ffmpeg"),
        Part("$quickJs/qjs-darwin-x86_64", "e1238931b00aa6957cd47d87708d01004c316be42e35bc973e54b519f75ea0a1", false, "qjs"),
    ),
    "windows-x64" to listOf(
        Part("$ytDlp/yt-dlp_win.zip", "838224680e56894d2873fad6441c29a6f52641d96f7ecfd03dd3c799be53a9d7", true, "yt-dlp"),
        Part("$ffmpeg-windows-x86_64.jar", "6a393c77e158d2d32aff3f985c4a8d2e7650cea7cc425cce703f90b3b3cf6cd5", true, "ffmpeg"),
        Part("$quickJs/qjs-windows-x86_64.exe", "b1315b129faab4fd7fa466946289f33446917476e86cbb5ad523124318e6628c", false, "qjs.exe"),
    ),
    "linux-x64" to listOf(
        Part("$ytDlp/yt-dlp_linux.zip", "37490532c844b62736f0625b355ef7af7f9006ffc7a7fcb51a4a0edd07294367", true, "yt-dlp"),
        Part("$ffmpeg-linux-x86_64.jar", "cd1a18c46127f983d7cf14a41e6161c73bcafb1b985e350d06e73213ed6854fa", true, "ffmpeg"),
        Part("$quickJs/qjs-linux-x86_64", "a3ccc5e977de30b9441a9100fa07479f2e307330d9df6cd62dec0ea7e14393cb", false, "qjs"),
    ),
)
val platform = run {
    val os = System.getProperty("os.name").lowercase()
    val arm = System.getProperty("os.arch") in setOf("aarch64", "arm64")
    when {
        "mac" in os -> if (arm) "macos-arm64" else "macos-x64"
        "win" in os -> "windows-x64"
        else -> "linux-x64"
    }
}

val fetchEngine by tasks.registering {
    val parts = engines.getValue(platform)
    val out = layout.projectDirectory.dir("engine/unpacked").asFile
    val downloads = layout.projectDirectory.dir("engine/downloads").asFile
    inputs.property("parts", parts.joinToString { it.url + it.sha256 })
    outputs.dir(out)
    doLast {
        fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        out.deleteRecursively()
        downloads.mkdirs()
        parts.forEach { part ->
            val file = File(downloads, part.url.substringAfterLast('/'))
            if (!file.exists() || sha(file) != part.sha256) {
                URI(part.url).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
            }
            check(sha(file) == part.sha256) { "Checksum of ${file.name} does not match: ${sha(file)}" }
            when {
                !part.zipped -> copy { from(file); into(File(out, "qjs")); rename { part.target } }
                part.target == "ffmpeg" -> copy {
                    // Only the programs and the libraries they load; the rest are Java bindings.
                    from(zipTree(file)) {
                        include("org/bytedeco/ffmpeg/*/*")
                        exclude("**/*jni*")
                        // The Linux build names two of its own libraries differently from how it loads them.
                        eachFile { path = if (name == "libva.so" || name == "libva-drm.so") "$name.2" else name }
                        includeEmptyDirs = false
                    }
                    into(File(out, "ffmpeg"))
                }
                else -> copy { from(zipTree(file)); into(File(out, part.target)) }
            }
        }
        out.walk().filter { it.isFile }.forEach { it.setExecutable(true, false) }
    }
}
// Shipped as one archive that the app unpacks on its first start: installers neither keep the
// permission to run on every system nor can they sign the programs inside.
val packEngine by tasks.registering(Zip::class) {
    dependsOn(fetchEngine)
    from(layout.projectDirectory.dir("engine/unpacked"), layout.projectDirectory.file("THIRD_PARTY.md"))
    archiveFileName = "engine.zip"
    destinationDirectory = layout.projectDirectory.dir("engine/packed/common")
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(packEngine) }

/** The media controls, seen from the system's side. Needs a desktop session. */
val panelTest by tasks.registering(Test::class) {
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("*.PanelTest") }
    outputs.upToDateWhen { false }
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = true }
}

tasks.test {
    filter { excludeTestsMatching("*.PanelTest") }
    dependsOn(fetchEngine)
    maxParallelForks = 2
    val work = layout.buildDirectory.dir("liyue-test").get().asFile
    doFirst { work.deleteRecursively() }
    systemProperty("compose.application.resources.dir", layout.projectDirectory.dir("engine/unpacked").asFile.path)
    systemProperty("liyue.data", File(work, "data").path)
    systemProperty("liyue.music", File(work, "music").path)
    // -Pspeakers uses the real sound device, at volume 0.
    systemProperty("liyue.silent", (!providers.gradleProperty("speakers").isPresent).toString())
    systemProperty("liyue.online", providers.gradleProperty("online").isPresent.toString())
    systemProperty("liyue.query", providers.gradleProperty("online").getOrElse(""))
    systemProperty("java.awt.headless", "true")
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = true }
}

compose.desktop {
    application {
        mainClass = "com.wshuai.liyue.MainKt"
        jvmArgs += listOf("-Xmx512m", "-Dliyue.version=$appVersion")
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Liyue"
            packageVersion = appVersion
            description = "Liyue music player"
            vendor = "Liyue"
            appResourcesRootDir.set(layout.projectDirectory.dir("engine/packed"))
            // The last three are for the media controls (JNA, D-Bus).
            modules("java.naming", "java.net.http", "jdk.crypto.ec", "jdk.unsupported", "java.management", "java.logging", "jdk.security.auth", "jdk.net")
            macOS {
                bundleID = "com.wshuai.liyue.desktop"
                iconFile.set(project.file("packaging/icon.icns"))
                infoPlist { extraKeysRawXml = "<key>CFBundleDisplayName</key><string>里乐</string>" }
            }
            windows {
                iconFile.set(project.file("packaging/icon.ico"))
                menuGroup = "Liyue"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "6f0b6a53-1f0e-4f0e-9d4f-3a7c5d1b8e21"
            }
            linux {
                iconFile.set(project.file("src/main/resources/icon.png"))
                shortcut = true
                menuGroup = "AudioVideo"
            }
        }
        buildTypes.release.proguard { isEnabled.set(false) }
    }
}
