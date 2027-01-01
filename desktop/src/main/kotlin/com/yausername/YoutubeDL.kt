@file:Suppress("PackageDirectoryMismatch")

package com.yausername.youtubedl_android

import com.wshuai.liyue.Engine
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** Command-line options for one yt-dlp run. Same calls as the Android library of this name. */
class YoutubeDLRequest(private val target: String) {
    private val options = mutableListOf<String>()
    fun addOption(name: String): YoutubeDLRequest { options += name; return this }
    fun addOption(name: String, value: String): YoutubeDLRequest { options += name; options += value; return this }
    // "--" keeps a search text that begins with a dash from being read as an option.
    internal fun arguments() = options + "--" + target
}

class YoutubeDLResponse(val out: String)

/** Runs the yt-dlp program that is shipped with (or later updated by) the app. */
class YoutubeDL private constructor() {
    class CanceledException : Exception()

    private val running = ConcurrentHashMap<String, Process>()
    private val killed = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun destroyProcessById(id: String): Boolean {
        val p = running[id] ?: return false
        killed += id
        // yt-dlp starts FFmpeg itself; both have to go.
        p.descendants().forEach { it.destroyForcibly() }
        p.destroyForcibly()
        return true
    }

    /** Blocks until yt-dlp has finished. Throws with its own error text when it failed. */
    fun execute(
        request: YoutubeDLRequest, processId: String? = null,
        callback: ((progress: Float, etaSeconds: Long, line: String) -> Unit)? = null,
    ): YoutubeDLResponse {
        val id = processId ?: "run-" + System.nanoTime()
        val p = Engine.ytDlp(listOf("--newline", "--encoding", "utf-8") + request.arguments()).start()
        running[id] = p
        try {
            p.outputStream.close()
            val errors = StringBuilder()
            val errorReader = Thread { p.errorStream.bufferedReader().forEachLine { synchronized(errors) { errors.appendLine(it) } } }
                .apply { isDaemon = true; start() }
            val out = StringBuilder()
            p.inputStream.bufferedReader().forEachLine { line ->
                // Only whole-output runs are read back; a download's progress lines are not kept.
                if (callback == null) out.appendLine(line)
                else callback(percent.find(line)?.groupValues?.get(1)?.toFloatOrNull() ?: -1f, -1, line)
            }
            val code = p.waitFor()
            errorReader.join(2_000)
            if (killed.remove(id)) throw CanceledException()
            // With --ignore-errors one bad search result is reported by the exit code, next to the good ones.
            val partial = "--ignore-errors" in request.arguments() && out.startsWith("{")
            if (code != 0 && !partial) throw java.io.IOException(synchronized(errors) { errors.toString() }.trim().takeLast(4_000).ifEmpty { "yt-dlp exit code $code" })
            return YoutubeDLResponse(out.toString())
        } catch (e: InterruptedException) {
            p.destroyForcibly()
            throw e
        } finally {
            running.remove(id)
            killed.remove(id)
            if (p.isAlive) p.destroyForcibly()
        }
    }

    companion object {
        private val percent = Regex("""^\[download]\s+([\d.]+)%""")
        private val instance = YoutubeDL()
        fun getInstance() = instance
    }
}
