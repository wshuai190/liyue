import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile as PlainZipFile
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ciVersionCode = (System.getenv("VERSION_CODE") ?: "22").toInt()
/** The kind of processor to build for: what [packEngine] packs fits only one. An emulator on a PC needs `-Pabi=x86_64`. */
val processor = providers.gradleProperty("abi").getOrElse("arm64-v8a")
val keystoreFile: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.wshuai.liyue"
    compileSdk = 35

    defaultConfig {
        // The languages of the app itself; its libraries bring eighty others along.
        resourceConfigurations += listOf("en", "zh", "zh-rCN", "zh-rTW", "zh-rHK")
        applicationId = "com.wshuai.liyue"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = "1.2.${ciVersionCode - 22}"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Installs next to the released app instead of clashing with its signature.
        debug { applicationIdSuffix = ".debug" }
        release {
            // Leaves out what the app never calls: most of the icon library and large parts of others.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreFile != null) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(processor)
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    sourceSets["main"].jniLibs.srcDirs(layout.buildDirectory.dir("ffmpeg"), layout.buildDirectory.dir("python"))
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("engine"))
    androidResources { noCompress += "xz" }
    packaging {
        // Programs can only be started as files, so Android has to unpack them when it installs the app.
        jniLibs { useLegacyPackaging = true }
        resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES") }
    }
}

/** The FFmpeg that engine/ffmpeg/build.sh made, from a release of this repository. */
val fetchFfmpeg by tasks.registering {
    val parts = mapOf(
        "arm64-v8a" to ("ffmpeg-android-arm64.zip" to "2fbb5ef6e208ed757272d3bd9c798d227b3925d3a07bcf382566ba452759eb7f"),
        "x86_64" to ("ffmpeg-android-x64.zip" to "be7e9d77d775e36071c7511790c11e2bbeebd2d0f1a94b9d204d6eedadec563e"),
    )
    val out = layout.buildDirectory.dir("ffmpeg").get().asFile
    val kept = rootProject.file(".gradle/ffmpeg")
    inputs.property("parts", parts.toString())
    outputs.dir(out)
    doLast {
        kept.mkdirs()
        parts.forEach { (abi, part) ->
            val (name, sha) = part
            fun hash(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
            val zip = File(kept, sha.take(12) + "-" + name)
            if (!zip.exists() || hash(zip) != sha) uri("https://github.com/wshuai190/liyue/releases/download/engine-3/$name").toURL().openStream().use { i -> zip.outputStream().use { i.copyTo(it) } }
            check(hash(zip) == sha) { "Checksum of $name does not match" }
            copy { from(zipTree(zip)) { include("*.so") }; into(File(out, abi)) }
        }
    }
}

// ---- What downloads from sites: yt-dlp and the Python it runs on. ----
/** The youtubedl-android project builds Python and QuickJS for Android; only these programs are taken from it. */
val pythonBuild by configurations.creating { isTransitive = false }
apply(from = "../../engine/box.gradle.kts")
val packEngine by tasks.registering {
    val library = files(pythonBuild)
    val programs = layout.buildDirectory.dir("python").get().asFile
    val box = layout.buildDirectory.dir("engine").get().asFile
    val kept = rootProject.file(".gradle/yt-dlp")
    val (version, sha) = "2026.12.12" to "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
    @Suppress("UNCHECKED_CAST")
    val packBox = project.extra["packBox"] as (Map<String, Any>, File, Boolean) -> Unit
    inputs.files(library, "../../engine/box.gradle.kts")
    inputs.property("what", listOf(processor, version, sha, needless.pattern))
    outputs.dirs(programs, box)
    doLast {
        programs.deleteRecursively()
        val parts = zipTree(library.singleFile)
        copy { from(parts.matching { include("jni/$processor/libpython.so", "jni/$processor/libqjs.so") }) { eachFile { relativePath = RelativePath(true, processor, name) } }; into(programs); includeEmptyDirs = false }
        val files = LinkedHashMap<String, Any>()
        ZipFile(parts.matching { include("jni/$processor/libpython.zip.so") }.singleFile).use { python ->
            for (e in python.entries) if (!e.isDirectory && !needless.matches(e.name)) {
                files["python/" + e.name] = if (e.isUnixSymlink) python.getUnixSymlink(e) else python.getInputStream(e).use { it.readBytes() }
            }
        }
        check(files.size > 400) { "only ${files.size} files of Python" }
        fun hash(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        val ytDlp = File(kept.apply { mkdirs() }, version)
        if (!ytDlp.exists() || hash(ytDlp) != sha) uri("https://github.com/yt-dlp/yt-dlp/releases/download/$version/yt-dlp").toURL().openStream().use { i -> ytDlp.outputStream().use { i.copyTo(it) } }
        check(hash(ytDlp) == sha) { "Checksum of yt-dlp does not match" }
        // Not compressed inside, or it could not be packed any better.
        val loose = File(temporaryDir, "yt-dlp.zip")
        // Java's own reader: the file begins with a line of text, which the other one takes for an empty archive.
        PlainZipFile(ytDlp).use { from -> ZipArchiveOutputStream(loose).use { to ->
            check(from.size() > 1_000) { "only ${from.size()} files in yt-dlp" }
            for (e in from.entries()) if (!e.isDirectory) {
                val bytes = from.getInputStream(e).use { it.readBytes() }
                to.putArchiveEntry(ZipArchiveEntry(e.name).apply { method = ZipEntry.STORED; size = bytes.size.toLong(); crc = CRC32().apply { update(bytes) }.value; time = e.time })
                to.write(bytes)
                to.closeArchiveEntry()
            }
        } }
        files["yt-dlp/$version"] = loose.readBytes()
        packBox(files, File(box, "engine"), processor.startsWith("arm"))
    }
}
/** Parts of Python that yt-dlp never uses on a phone: databases, a compiler's library, testing and everything for a command line. */
val needless get() = Regex(
    "usr/(bin|include|share)/.*|usr/lib/(quickjs/|pkgconfig/|lib(sqlite3|readline|history|n?curses|form|panel|menu|gdbm|tic|tinfo|termcap)[w_.].*).*|" +
        "usr/lib/python3\\.\\d+/(lib2to3|sqlite3|curses|venv|dbm|unittest|pydoc_data|idlelib|tkinter|turtledemo|ensurepip|wsgiref|config-[^/]*)/.*|" +
        "usr/lib/python3\\.\\d+/(pydoc|doctest|pdb|turtle|pickletools|_pyio|_pydecimal|_pydatetime)\\.py|" +
        ".*/lib-dynload/(_test|_sqlite3|_curses|readline|_gdbm|_dbm|xx).*|" +
        // The kinds of keys no site uses for its sound, and hints for programmers.
        ".*/Cryptodome/(SelfTest/.*|PublicKey/(ECC|DSA|ElGamal|_ec_ws|_ed25519|_ed448|_curve25519|_curve448|_edwards|_montgomery|_nist_ecc|_point)\\..*|.*\\.pyi|py\\.typed)",
)
tasks.matching { it.name.startsWith("merge") && (it.name.endsWith("JniLibFolders") || it.name.endsWith("Assets")) || it.name.startsWith("generate") && it.name.endsWith("Assets") || "lint" in it.name.lowercase() }
    .configureEach { dependsOn(fetchFfmpeg, packEngine) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("org.tukaani:xz:1.13")
    pythonBuild("io.github.junkfood02.youtubedl-android:library:0.18.1@aar")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.mpatric:mp3agic:0.9.1")

    // In-app player: background playback, queue, notification + lock-screen controls
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")   // songs on SoundCloud come in parts

    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
