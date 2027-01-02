package com.wshuai.liyue

import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** What to ask yt-dlp for, and how. */
internal class EngineRequest(private val target: String) {
    private val options = mutableListOf<String>()
    fun addOption(name: String): EngineRequest { options += name; return this }
    fun addOption(name: String, value: String): EngineRequest { options += name; options += value; return this }
    // "--" keeps a search text that begins with a dash from being read as an option.
    internal fun arguments() = options + "--" + target
}

/** Runs the yt-dlp that comes with the app, or the newer one it has fetched since; see [Engine]. */
internal object YtDlp {
    class Cancelled : Exception()

    private val percent = Regex("""^\[download]\s+([\d.]+)%""")
    private val running = ConcurrentHashMap<String, Process>()
    private val killed = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun cancel(id: String): Boolean {
        val p = running[id] ?: return false
        killed += id
        Engine.end(p)
        return true
    }

    /**
     * Blocks until yt-dlp has finished, and returns what it wrote; with [onLine], which gets its progress from 0 to
     * 100 or -1, nothing is kept. Throws with its own error text when it failed. [id] is for [cancel].
     */
    fun run(request: EngineRequest, id: String = "run-" + System.nanoTime(), onLine: ((progress: Float, line: String) -> Unit)? = null): String {
        val arguments = request.arguments()
        val p = Engine.ytDlp(listOf("--newline", "--encoding", "utf-8") + arguments).start()
        running[id] = p
        try {
            p.outputStream.close()
            val errors = StringBuilder()
            val errorReader = Thread {
                // A killed process closes its end in the middle of a read.
                try { p.errorStream.bufferedReader().forEachLine { synchronized(errors) { errors.appendLine(it) } } } catch (e: IOException) { }
            }.apply { isDaemon = true; start() }
            val out = StringBuilder()
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    if (onLine == null) out.appendLine(line)
                    else onLine(percent.find(line)?.groupValues?.get(1)?.toFloatOrNull() ?: -1f, line)
                }
            } catch (e: IOException) {
                if (id !in killed) throw e
            }
            val code = p.waitFor()
            errorReader.join(2_000)
            if (id in killed) throw Cancelled()
            // With --ignore-errors one bad search result is reported by the exit code, next to the good ones.
            val partial = "--ignore-errors" in arguments && out.startsWith("{")
            if (code != 0 && !partial) throw IOException(synchronized(errors) { errors.toString() }.trim().takeLast(4_000).ifEmpty { "yt-dlp exit code $code" })
            return out.toString()
        } finally {
            running.remove(id)
            killed.remove(id)
            if (p.isAlive) Engine.end(p)
        }
    }
}
