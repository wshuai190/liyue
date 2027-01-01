package com.wshuai.liyue

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * The programs that fetch and decode audio: yt-dlp, FFmpeg and QuickJS (which yt-dlp needs for
 * YouTube). They come with the app; a newer yt-dlp is kept in the data folder.
 */
internal object Engine {
    enum class Os { MAC, WINDOWS, LINUX }
    val os = System.getProperty("os.name").lowercase().let { if ("mac" in it) Os.MAC else if ("win" in it) Os.WINDOWS else Os.LINUX }
    private val exe = if (os == Os.WINDOWS) ".exe" else ""

    /** The folder with the programs. Installed apps carry them in one archive, unpacked on the first start. */
    private val bundled: File by lazy {
        val dir = File(System.getProperty("compose.application.resources.dir") ?: error(tr("找不到播放引擎", "The playback engine is missing")))
        val archive = File(dir, "engine.zip")
        if (!archive.isFile) return@lazy dir
        val target = File(App.instance.filesDir, "engine-${App.version}-${archive.length()}")
        if (!target.isDirectory) {
            App.instance.filesDir.listFiles().orEmpty().filter { it.name.startsWith("engine-") }.forEach { it.deleteRecursively() }
            val temp = File(App.instance.filesDir, "engine-new").apply { deleteRecursively() }
            unzip(archive, temp)
            if (!temp.renameTo(target)) throw IOException("could not unpack the engine")
        }
        target
    }
    private val updated get() = File(App.instance.filesDir, "yt-dlp")
    private val ffmpegDir get() = File(bundled, "ffmpeg")

    private fun program(dir: File): File? = dir.listFiles()?.firstOrNull { it.isFile && it.name.startsWith("yt-dlp") }
    @Volatile private var ytDlpFile: File? = null
    private fun ytDlpFile(): File = ytDlpFile ?: (program(updated) ?: program(File(bundled, "yt-dlp")) ?: error(tr("找不到 yt-dlp", "yt-dlp is missing")))
        .also { ytDlpFile = it }

    /** yt-dlp with what it always needs. It reads no configuration of the user's own installation. */
    fun ytDlp(arguments: List<String>): ProcessBuilder {
        val qjs = File(bundled, "qjs/qjs$exe")
        return process(listOf(ytDlpFile().path, "--ignore-config", "--ffmpeg-location", ffmpegDir.path,
            "--js-runtimes", "quickjs:${qjs.path}") + arguments)
    }

    fun ffmpeg(arguments: List<String>) = process(listOf(File(ffmpegDir, "ffmpeg$exe").path, "-hide_banner", "-nostdin") + arguments)
    fun ffprobe(arguments: List<String>) = process(listOf(File(ffmpegDir, "ffprobe$exe").path, "-hide_banner") + arguments)

    private fun process(command: List<String>) = ProcessBuilder(command).apply {
        environment()["PYTHONIOENCODING"] = "utf-8"
        environment()["PYTHONUTF8"] = "1"
        if (os == Os.LINUX) environment().merge("LD_LIBRARY_PATH", ffmpegDir.path) { old, dir -> "$dir:$old" }
    }

    fun version(): String = versionOf(ytDlp(listOf("--version")))

    private fun versionOf(command: ProcessBuilder): String {
        val p = command.redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText().trim()
        if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) throw IOException(text.take(200))
        return text.lines().last()
    }

    // ------------------------------------------------------------------ update

    private val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.MINUTES).build()
    private const val LATEST = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
    private val asset = when (os) { Os.MAC -> "yt-dlp_macos.zip"; Os.WINDOWS -> "yt-dlp_win.zip"; Os.LINUX -> "yt-dlp_linux.zip" }

    private fun <T> get(url: String, read: (java.io.InputStream) -> T): T =
        http.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
            read(it.body!!.byteStream())
        }

    /** Installs the official release when it is newer than [current]; returns its version, or null when there is none. */
    fun update(current: String): String? {
        val tag = JSONObject(get(LATEST) { it.reader().readText() }).getString("tag_name")
        if (!tag.matches(Regex("""\d{4}\.\d{2}\.\d{2}(\.\d+)?""")) || tag <= current) return null
        val base = "https://github.com/yt-dlp/yt-dlp/releases/download/$tag"
        val expected = checksum(get("$base/SHA2-256SUMS") { it.reader().readText() }, asset) ?: throw IOException("no checksum for $asset")
        val fresh = File(App.instance.filesDir, "yt-dlp-$tag")
        val zip = File(App.instance.cacheDir, asset)
        try {
            get("$base/$asset") { input -> zip.outputStream().use { input.copyTo(it) } }
            val actual = MessageDigest.getInstance("SHA-256").digest(zip.readBytes()).joinToString("") { "%02x".format(it) }
            if (actual != expected) throw IOException("checksum mismatch")
            fresh.deleteRecursively()
            unzip(zip, fresh)
            val file = program(fresh) ?: throw IOException("no program in $asset")
            // The macOS release holds Python four times over; the program loads this one.
            if (File(fresh, "_internal/Python").isFile) File(fresh, "_internal/Python.framework").deleteRecursively()
            // Runs once before it replaces the working one.
            if (versionOf(process(listOf(file.path, "--version"))) != tag) throw IOException("unexpected version")
            val old = File(App.instance.filesDir, "yt-dlp-old")
            old.deleteRecursively()
            // On Windows a running program cannot be moved; then this fails and is tried again later.
            if (updated.exists() && !updated.renameTo(old)) throw IOException("yt-dlp is in use")
            if (!fresh.renameTo(updated)) { old.renameTo(updated); throw IOException("could not install yt-dlp") }
            ytDlpFile = null
            old.deleteRecursively()
            return tag
        } finally {
            zip.delete()
            fresh.deleteRecursively()
        }
    }

    /** The hash of [name] in a `SHA2-256SUMS` file. */
    internal fun checksum(sums: String, name: String): String? =
        sums.lineSequence().map { it.trim().split(Regex("\\s+")) }.firstOrNull { it.size == 2 && it[1] == name }?.get(0)

    internal fun unzip(zip: File, into: File) {
        val root = into.canonicalFile
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val f = File(root, e.name).canonicalFile
                if (!f.toPath().startsWith(root.toPath())) throw IOException("bad path in archive")
                if (e.isDirectory) f.mkdirs() else {
                    f.parentFile.mkdirs()
                    f.outputStream().use { z.copyTo(it) }
                    f.setExecutable(true)
                }
            }
        }
    }
}
