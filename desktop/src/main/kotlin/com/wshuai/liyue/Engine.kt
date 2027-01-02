package com.wshuai.liyue

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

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
        val packed = dir.listFiles()?.firstOrNull { it.extension == "xz" } ?: return@lazy dir
        val target = File(App.instance.filesDir, "engine-${packed.nameWithoutExtension}")
        if (!target.isDirectory) {
            App.instance.filesDir.listFiles().orEmpty().filter { it.name.startsWith("engine-") }.forEach { it.deleteRecursively() }
            val temp = File(App.instance.filesDir, "engine-new").apply { deleteRecursively() }
            EngineBox.unpack(packed.inputStream(), temp)
            temp.walk().filter { it.isFile }.forEach { it.setExecutable(true) }
            temp.settle()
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

    /** yt-dlp starts FFmpeg itself; both have to go. */
    fun end(process: Process) { process.descendants().forEach { it.destroyForcibly() }; process.destroyForcibly() }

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

    private val asset = when (os) { Os.MAC -> "yt-dlp_macos.zip"; Os.WINDOWS -> "yt-dlp_win.zip"; Os.LINUX -> "yt-dlp_linux.zip" }

    /** Installs the official release when it is newer than [current]; returns its version, or null when there is none. */
    fun update(current: String): String? {
        val tag = EngineRelease.newer(current) ?: return null
        val fresh = File(App.instance.filesDir, "yt-dlp-$tag")
        val zip = File(App.instance.cacheDir, asset)
        try {
            EngineRelease.fetch(tag, asset, zip)
            fresh.deleteRecursively()
            unzip(zip, fresh)
            val file = program(fresh) ?: throw IOException("no program in $asset")
            // The macOS release holds Python four times over; the program loads this one.
            if (File(fresh, "_internal/Python").isFile) File(fresh, "_internal/Python.framework").deleteRecursively()
            // Runs once before it replaces the working one.
            if (versionOf(process(listOf(file.path, "--version"))) != tag) throw IOException("unexpected version")
            fresh.settle()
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
