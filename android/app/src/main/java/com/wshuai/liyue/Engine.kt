package com.wshuai.liyue

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * yt-dlp and the Python it runs on. Programs can only be started from the folder of the app's own libraries: that one
 * holds the small ones (Python's starter, QuickJS, FFmpeg), the rest is unpacked into the app's data.
 */
internal object Engine {
    private const val UNPACKED = "engine_files"
    private const val VERSION = "engine_version"

    private val ctx: Context get() = App.instance
    private val prefs get() = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val base get() = File(ctx.noBackupFilesDir, "youtubedl-android")
    /** Python, see [EnginePack.packPython]. */
    val home get() = File(base, "packages/python")
    /** yt-dlp: a zip of Python code. */
    val file get() = File(base, "yt-dlp/yt-dlp")
    private fun program(name: String) = File(ctx.applicationInfo.nativeLibraryDir, "lib$name.so").path

    /** The version of yt-dlp in use; before app version 1.1.2 a library kept it. */
    val version: String? get() = prefs.getString(VERSION, null) ?: ctx.getSharedPreferences("youtubedl-android", Context.MODE_PRIVATE).getString("dlpVersion", null)

    private val brought by lazy { ctx.assets.list("engine")!!.single() }

    /** Up to version 1.1.2 a phone that lost its power soon after the first start was left with empty files. */
    private fun whole() = file.length() > 0 && File(home, "usr/lib").listFiles().orEmpty().run { isNotEmpty() && none { it.isFile && it.length() == 0L } }

    /** Unpacks what came with the app if that has not been done yet. Blocking; takes about a second, once. */
    fun prepare() {
        if (prefs.getString(UNPACKED, null) == brought && whole()) return
        prefs.edit().remove(UNPACKED).commit()
        val began = System.currentTimeMillis()
        val fresh = File(base, "new").apply { deleteRecursively(); mkdirs() }
        try {
            EngineBox.unpack(ctx.assets.open("engine/$brought"), fresh)
            home.parentFile!!.run { deleteRecursively(); mkdirs() }
            if (!File(fresh, "python").renameTo(home)) throw IOException("could not put Python in its place")
            val ytDlp = File(fresh, "yt-dlp").listFiles()!!.single()   // its name is its version
            if (file.length() == 0L || ytDlp.name > version.orEmpty()) {
                file.parentFile!!.mkdirs()
                ytDlp.settle()
                if (!ytDlp.renameTo(file)) throw IOException("could not put yt-dlp in its place")
                prefs.edit().putString(VERSION, ytDlp.name).commit()
            }
        } finally {
            fresh.deleteRecursively()
        }
        Log.i("Liyue", "engine unpacked in ${System.currentTimeMillis() - began} ms")
    }

    /** Notes that the unpacked engine is there to stay; without this note the next start unpacks it again. Blocking, and nobody should wait for it. */
    fun keep() {
        if (prefs.getString(UNPACKED, null) == brought) return
        home.settle()
        prefs.edit().putString(UNPACKED, brought).commit()
    }

    /** yt-dlp with what it always needs. */
    fun ytDlp(arguments: List<String>): ProcessBuilder =
        python(listOf(file.path, "--ignore-config", "--ffmpeg-location", program("ffmpeg"), "--js-runtimes", "quickjs:" + program("qjs")) + arguments)

    private fun python(arguments: List<String>, home: File = this.home) = ProcessBuilder(listOf(program("python")) + arguments).apply {
        val usr = File(home, "usr").path
        environment().putAll(mapOf(
            "LD_LIBRARY_PATH" to "$usr/lib", "PYTHONHOME" to usr, "HOME" to usr, "TMPDIR" to ctx.cacheDir.path,
            "SSL_CERT_FILE" to "$usr/etc/tls/cert.pem", "PATH" to System.getenv("PATH") + ":" + ctx.applicationInfo.nativeLibraryDir,
        ))
    }

    fun end(process: Process) { process.destroy() }

    /** What a short Python program writes; an exception when it fails or takes longer than three minutes. Blocking. */
    fun ask(vararg arguments: String, home: File = this.home): String {
        val process = python(arguments.toList(), home).redirectErrorStream(true).start()
        val late = Thread { if (!process.waitFor(3, TimeUnit.MINUTES)) process.destroyForcibly() }.apply { isDaemon = true; start() }
        val said = process.inputStream.bufferedReader().readText()
        late.join()
        if (process.exitValue() != 0) throw IOException(said.takeLast(300))
        return said
    }

    /** Fetches the official release of yt-dlp when there is a newer one. Blocking. True if it is now in use. */
    fun update(): Boolean {
        val tag = EngineRelease.newer(version.orEmpty()) ?: return false
        val fresh = File(file.path + ".fetched")
        try {
            fresh.parentFile!!.mkdirs()
            EngineRelease.fetch(tag, "yt-dlp", fresh)
            // Runs once before it replaces the working one.
            if (ask(fresh.path, "--version").trim() != tag) throw IOException("The new engine does not start")
            fresh.settle()
            return betweenRuns {
                if (!fresh.renameTo(file)) throw IOException("Could not replace the engine")
                prefs.edit().putString(VERSION, tag).commit()
            }
        } finally {
            fresh.delete()
        }
    }

    /** Exchanges files of the engine while it does not run: it reads further modules from them as it goes. Gives up after five minutes. */
    fun betweenRuns(exchange: () -> Unit): Boolean {
        repeat(300) {
            if (engineInUse.writeLock().tryLock()) try {
                exchange()
                return true
            } finally {
                engineInUse.writeLock().unlock()
            }
            Thread.sleep(1_000)
        }
        return false
    }
}
