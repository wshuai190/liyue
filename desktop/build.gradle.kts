import java.net.URI
import java.security.MessageDigest
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("org.jetbrains.compose") version "1.10.3"
}

val appVersion = "1.3.0"

// ---- Code shared with the Android app: these files are compiled from its source folder as they are. ----
val androidSources = "../android/app/src/main/java"
val sharedFiles = listOf(
    "BulkDownload", "Backup", "Catalog", "Catalogues", "Charts", "CleanTags", "DirectDownload", "DiscoveryLinks", "DownloadQueue", "DownloadStore", "EngineBox", "EngineRelease", "EngineRun", "Http",
    "I18n", "Keenable", "MainViewModel", "MediaError", "Model", "OpenSearch", "OpenTransfer", "Pace", "RadioHistory", "Recommend",
    "SearchHistory", "SearchOrder", "SecondSource", "SoundCloud", "Sources", "VideoQuality", "YouTubeCookies", "YtDlp", "ai/AiEngine", "ai/AiFeatures",
    "player/Browse", "player/Categories", "player/Favourites", "player/Format", "player/Hanzi", "player/LakeTime",
    "player/LibraryFilter", "player/LibrarySort", "player/LibraryWork", "player/Lyrics", "player/Mix", "player/PlayStats",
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

val allIcons = "org.jetbrains.compose.material:material-icons-extended-desktop:1.7.3"
val iconLibrary by configurations.creating { isTransitive = false }

/** The icons that the compiled app refers to, taken out of the 36 MB library. */
val slimIcons by tasks.registering(Jar::class) {
    val classes = tasks.named("compileKotlin").map { it.outputs.files }
    inputs.files(classes)
    archiveFileName = "icons.jar"
    destinationDirectory = layout.buildDirectory.dir("slim")
    val used by lazy {
        val name = Regex("androidx/compose/material/icons/[a-z/]+/[A-Za-z0-9_]+Kt")
        classes.get().asFileTree.filter { it.extension == "class" }.flatMap { f -> name.findAll(f.readText(Charsets.ISO_8859_1)).map { it.value } }.toSet()
    }
    from({ iconLibrary.map { zipTree(it) } }) { include { it.isDirectory || it.path.removeSuffix(".class") in used } }
    includeEmptyDirs = false
}

// The graphics library for Macs comes for both kinds of processor, and JNA for some twenty systems.
val system = System.getProperty("os.name").lowercase().let { if ("mac" in it) "darwin" else if ("win" in it) "win32" else "linux" }
val arm = System.getProperty("os.arch") in setOf("aarch64", "arm64")
val jna = "net.java.dev.jna:jna:5.19.1"
val nativeCalls by configurations.creating { isTransitive = false }
val graphics by configurations.creating
fun isGraphics(f: File) = f.name.startsWith("skiko-awt-runtime-")
val slimGraphics by tasks.registering(Zip::class) {
    val library = provider { graphics.files.single(::isGraphics) }
    from({ zipTree(library) }) { exclude(if (arm) "*-macos-x64.dylib*" else "*-macos-arm64.dylib*") }
    // The packaging recognises the library by this name.
    archiveFileName = provider { library.get().name.replace(".jar", "-slim.jar") }
    destinationDirectory = layout.buildDirectory.dir("slim")
}
val slimNativeCalls by tasks.registering(Zip::class) {
    from({ nativeCalls.map { zipTree(it) } }) {
        val own = "com/sun/jna/$system-${if (arm) "aarch64" else "x86-64"}/"
        exclude { f -> !f.isDirectory && Regex("com/sun/jna/[a-z0-9]+(-[a-z0-9_]+)+/.*").matches(f.path) && !f.path.startsWith(own) }
    }
    includeEmptyDirs = false
    archiveFileName = "jna.jar"
    destinationDirectory = layout.buildDirectory.dir("slim")
}
listOf(configurations.runtimeClasspath, configurations.testRuntimeClasspath).forEach {
    val name = mapOf("darwin" to "macos", "win32" to "windows").getOrDefault(system, "linux")
    it { exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-$name-${if (arm) "arm64" else "x64"}") }
}

dependencies {
    iconLibrary(allIcons)
    implementation(compose.desktop.currentOs)
    graphics(compose.desktop.currentOs)
    runtimeOnly(files(slimGraphics))
    implementation(compose.material3)
    // Thousands of icons, of which the app contains the few it uses, see slimIcons.
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    compileOnly(allIcons)
    runtimeOnly(files(slimIcons))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.tukaani:xz:1.13")
    implementation("com.mpatric:mp3agic:0.9.1")
    implementation("org.json:json:20240303")
    // Media keys and the system's player panel: native calls on macOS and Windows, D-Bus on Linux.
    compileOnly(jna)
    testCompileOnly(jna)
    nativeCalls(jna)
    runtimeOnly(files(slimNativeCalls))
    implementation("com.github.hypfvieh:dbus-java-core:5.2.2")
    implementation("com.github.hypfvieh:dbus-java-transport-native-unixsocket:5.2.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation(compose.desktop.uiTestJUnit4)
}

// ---- The engine: yt-dlp, FFmpeg and QuickJS, fetched from their official releases and shipped with the app. ----
class Part(val url: String, val sha256: String, val zipped: Boolean, val target: String)

val ytDlp = "https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.12"
// Made by engine/ffmpeg/build.sh in this repository, with only the parts that the app uses.
val ffmpeg = "https://github.com/wshuai190/liyue/releases/download/engine-3/ffmpeg"
val quickJs = "https://github.com/quickjs-ng/quickjs/releases/download/v0.19.0"
val engines = mapOf(
    "macos-arm64" to listOf(
        Part("$ytDlp/yt-dlp_macos.zip", "29148ce37b511c90c7df1972b0c42746b20eef22dfc307224a1364ca3b5e1991", true, "yt-dlp"),
        Part("$ffmpeg-macos-arm64.zip", "57dca338f6228c0cfb63eb1809bf76d913e5477d2f46a877b34aa20ca39207d7", true, "ffmpeg"),
        Part("$quickJs/qjs-darwin-arm64", "7d5cb645b74e3c3f69b5b3b1c0467851d8d6e597c6edff12f60492a5af09e662", false, "qjs"),
    ),
    "macos-x64" to listOf(
        Part("$ytDlp/yt-dlp_macos.zip", "29148ce37b511c90c7df1972b0c42746b20eef22dfc307224a1364ca3b5e1991", true, "yt-dlp"),
        Part("$ffmpeg-macos-x64.zip", "28d045b82a569e6d09aca688ef178941eda4271c51acbad210c0987762ee9eb6", true, "ffmpeg"),
        Part("$quickJs/qjs-darwin-x86_64", "e1238931b00aa6957cd47d87708d01004c316be42e35bc973e54b519f75ea0a1", false, "qjs"),
    ),
    "windows-x64" to listOf(
        Part("$ytDlp/yt-dlp_win.zip", "838224680e56894d2873fad6441c29a6f52641d96f7ecfd03dd3c799be53a9d7", true, "yt-dlp"),
        Part("$ffmpeg-windows-x64.zip", "300b2861a88ab2b8f0c7cbe1bef3bdfc23fc690ef9e61562785158007091d3a1", true, "ffmpeg"),
        Part("$quickJs/qjs-windows-x86_64.exe", "b1315b129faab4fd7fa466946289f33446917476e86cbb5ad523124318e6628c", false, "qjs.exe"),
    ),
    "linux-x64" to listOf(
        Part("$ytDlp/yt-dlp_linux.zip", "37490532c844b62736f0625b355ef7af7f9006ffc7a7fcb51a4a0edd07294367", true, "yt-dlp"),
        Part("$ffmpeg-linux-x64.zip", "51556e04e55efe1a0987de9837c2565c7dded2e4bb1921fbb3a10169ce854e65", true, "ffmpeg"),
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

/** The macOS release of yt-dlp holds everything for two kinds of processor, and Python itself four times over. */
fun Task.slimPython(dir: File, arch: String) {
    val inner = File(dir, "_internal")
    if (File(inner, "Python").isFile) File(inner, "Python.framework").deleteRecursively()
    // Not the program itself: its Python code follows after both halves, where only one of them would keep it.
    inner.walk().filter { it.isFile }.toList().forEach { f ->
        fun run(vararg command: String): Boolean = ProcessBuilder(*command).redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 }
        val thin = File(f.path + ".thin")
        // lipo fails for anything that is not such a double file, which then stays as it is.
        if (run("lipo", f.path, "-thin", arch, "-output", thin.path)) { f.delete(); thin.renameTo(f) } else thin.delete()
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
                else -> copy { from(zipTree(file)); into(File(out, part.target)) }
            }
        }
        if (platform.startsWith("macos")) slimPython(File(out, "yt-dlp"), if (platform.endsWith("arm64")) "arm64" else "x86_64")
        out.walk().filter { it.isFile }.forEach { it.setExecutable(true, false) }
    }
}
// Shipped as one archive that the app unpacks on its first start: installers neither keep the
// permission to run on every system nor can they sign the programs inside.
apply(from = "../engine/box.gradle.kts")
val packEngine by tasks.registering {
    dependsOn(fetchEngine)
    val unpacked = layout.projectDirectory.dir("engine/unpacked").asFile
    val licences = layout.projectDirectory.file("THIRD_PARTY.md").asFile
    val packed = layout.projectDirectory.dir("engine/packed/common").asFile
    @Suppress("UNCHECKED_CAST")
    val packBox = project.extra["packBox"] as (Map<String, Any>, File, Boolean) -> Unit
    inputs.dir(unpacked)
    inputs.files(licences, "../engine/box.gradle.kts")
    outputs.dir(packed)
    doLast {
        val files = unpacked.walk().filter { it.isFile }.associateTo(LinkedHashMap<String, Any>()) { it.relativeTo(unpacked).invariantSeparatorsPath to it.readBytes() }
        files[licences.name] = licences.readBytes()
        packBox(files, packed, platform.endsWith("arm64"))
    }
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
    val work = layout.buildDirectory.dir("liyue-test").get().asFile
    doFirst { work.deleteRecursively() }
    systemProperty("compose.application.resources.dir", layout.projectDirectory.dir("engine/unpacked").asFile.path)
    systemProperty("liyue.data", File(work, "data").path)
    systemProperty("liyue.music", File(work, "music").path)
    // -Pspeakers uses the real sound device, at volume 0.
    systemProperty("liyue.silent", (!providers.gradleProperty("speakers").isPresent).toString())
    systemProperty("liyue.online", providers.gradleProperty("online").isPresent.toString())
    systemProperty("liyue.query", providers.gradleProperty("online").getOrElse(""))
    // -Pspeed measures every click with a large library, on the same Java settings as the installed app.
    if (providers.gradleProperty("speed").isPresent) { systemProperty("liyue.speed", "true"); jvmArgs("-Xmx384m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1") }
    systemProperty("java.awt.headless", "true")
    // Tests expect Chinese texts unless they choose a language themselves.
    systemProperty("user.language", "zh")
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = true }
}

compose.desktop {
    application {
        mainClass = "com.wshuai.liyue.MainKt"
        // Sized for a player that idles most of the time: a small collector that gives memory back, the quick
        // compiler only, and two screen buffers instead of three.
        jvmArgs += listOf("-Xmx384m", "-Xms24m", "-XX:+UseSerialGC", "-XX:MinHeapFreeRatio=15", "-XX:MaxHeapFreeRatio=30",
            "-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=48m", "-Dskiko.buffering=DOUBLE", "-Dskiko.gpu.resourceCacheLimit=50331648", "-Dliyue.version=$appVersion")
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
