import java.security.MessageDigest
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ciVersionCode = (System.getenv("VERSION_CODE") ?: "18").toInt()
val keystoreFile: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.wshuai.liyue"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.wshuai.liyue"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = "1.1.${ciVersionCode - 18}"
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
            include("arm64-v8a", "x86_64")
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
    packaging {
        // yt-dlp / python / ffmpeg are shipped as native libs and must be extracted on install
        // Python comes twice: as the library has it, and the smaller one of slimPython, which is found first.
        jniLibs { useLegacyPackaging = true; pickFirsts += "**/libpython.zip.so" }
        resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES") }
    }
}

/** The FFmpeg that engine/ffmpeg/build.sh made, from a release of this repository. */
val fetchFfmpeg by tasks.registering {
    val parts = mapOf(
        "arm64-v8a" to ("ffmpeg-android-arm64.zip" to "b5f81287818aa7db29292b118c17dddc9c459398577015213d33bcaf69f2bc82"),
        "x86_64" to ("ffmpeg-android-x64.zip" to "d78643e9b2851131c4cd8350f6c34f0f92333f833ca0487191b96bd1a4913c4d"),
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
            if (!zip.exists() || hash(zip) != sha) uri("https://github.com/wshuai190/liyue/releases/download/engine-2/$name").toURL().openStream().use { i -> zip.outputStream().use { i.copyTo(it) } }
            check(hash(zip) == sha) { "Checksum of $name does not match" }
            copy { from(zipTree(zip)) { include("*.so") }; into(File(out, abi)) }
        }
    }
}

val pythonLibrary by configurations.creating { isTransitive = false }
/** Python without what yt-dlp never uses on a phone: a compiler's library, databases and everything for a command line. */
val slimPython by tasks.registering {
    val library = files(pythonLibrary)
    val out = layout.buildDirectory.dir("python").get().asFile
    inputs.files(library)
    outputs.dir(out)
    val needless = Regex(
        "usr/lib/(quickjs/|lib(sqlite3|readline|history|n?curses|form|panel|menu|gdbm|tic|tinfo|termcap)[w_.].*)|" +
            "usr/lib/python3\\.\\d+/(lib2to3|sqlite3|curses|venv|dbm)/.*|.*/lib-dynload/(_test|_sqlite3|_curses|readline|_gdbm|_dbm|xx).*|usr/lib/quickjs/.*",
    )
    doLast {
        out.deleteRecursively()
        listOf("arm64-v8a", "x86_64").forEach { abi ->
            val whole = zipTree(library.singleFile).matching { include("jni/$abi/libpython.zip.so") }.singleFile
            val small = File(out, "$abi/libpython.zip.so").apply { parentFile.mkdirs() }
            // Copied as they are, with the links between files, which Java's own classes would lose.
            ZipFile(whole).use { from -> ZipArchiveOutputStream(small).use { to -> from.copyRawEntries(to) { !needless.matches(it.name) } } }
            check(small.length() < whole.length() * 9 / 10) { "nothing was left out of ${whole.name}" }
        }
    }
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach { dependsOn(fetchFfmpeg, slimPython) }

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

    // yt-dlp + python for Android; FFmpeg is our own small build, see fetchFfmpeg
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    pythonLibrary("io.github.junkfood02.youtubedl-android:library:0.18.1@aar")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.mpatric:mp3agic:0.9.1")

    // In-app player: background playback, queue, notification + lock-screen controls
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")

    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
