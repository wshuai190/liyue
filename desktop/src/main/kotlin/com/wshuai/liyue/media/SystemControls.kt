package com.wshuai.liyue.media

import com.wshuai.liyue.App
import com.wshuai.liyue.Engine
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlayerState
import com.wshuai.liyue.ui.Covers
import com.wshuai.liyue.ui.coverKey
import java.awt.Window
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Media keys, headset buttons and the system's own "now playing" panel. Each system has its own way:
// MediaPlayer.framework on macOS, SystemMediaTransportControls on Windows, MPRIS over D-Bus on Linux.

/** What the system shows about the player. [cover] is a picture file. */
internal data class NowPlaying(
    val title: String, val artist: String, val playing: Boolean, val durationMs: Long, val positionMs: Long,
    val speed: Float = 1f, val cover: File? = null,
)

/** What the listener can ask for outside the window. Called on any thread. */
internal interface MediaCommands {
    fun play()
    fun pause()
    fun toggle()
    fun next()
    fun previous()
    fun seekTo(ms: Long)
    fun raise() = Unit
}

/** One system's panel. Calls come one at a time; null means that nothing is loaded. */
internal interface SystemPanel {
    fun show(now: NowPlaying?)
    fun close()
}

/** Whether [now] has to be sent again. Between changes the system counts the position on by itself. */
internal fun needsUpdate(sent: NowPlaying?, sentAt: Long, now: NowPlaying?, at: Long): Boolean {
    if (sent == null || now == null) return sent != now
    if (sent.copy(positionMs = 0) != now.copy(positionMs = 0)) return true
    val expected = sent.positionMs + if (sent.playing) ((at - sentAt) * sent.speed).toLong() else 0
    return abs(now.positionMs - expected) > 1_500
}

/** Connects the player to the panel of the system this runs on. Without one the app works as before. */
internal object SystemControls {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private var panel: SystemPanel? = null
    private var job: Job? = null

    private class Player(private val window: Window) : MediaCommands {
        private fun ui(act: () -> Unit) { scope.launch { act() } }
        override fun play() = ui { PlayerConnection.play() }
        override fun pause() = ui { PlayerConnection.pause() }
        override fun toggle() = ui { PlayerConnection.togglePlay() }
        override fun next() = ui { PlayerConnection.next() }
        override fun previous() = ui { PlayerConnection.previous() }
        override fun seekTo(ms: Long) = ui { PlayerConnection.seekTo(ms) }
        override fun raise() = ui { window.toFront(); window.requestFocus() }
    }

    /** Throws when this system has no such panel, for example Linux without a session bus. */
    fun open(window: Window): SystemPanel = when (Engine.os) {
        Engine.Os.MAC -> MacPanel(Player(window))
        Engine.Os.WINDOWS -> WindowsPanel(window, Player(window))
        Engine.Os.LINUX -> LinuxPanel(Player(window))
    }

    fun start(window: Window) {
        if (job != null) return
        job = scope.launch {
            panel = withContext(worker) {
                try {
                    open(window)
                } catch (e: Throwable) {   // also a library that cannot be loaded
                    android.util.Log.w("SystemControls", "Not available", e)
                    null
                }
            }
            val to = panel ?: return@launch
            var sent: NowPlaying? = null
            var sentAt = 0L
            PlayerConnection.state.collect { s ->
                val at = System.nanoTime() / 1_000_000
                val now = describe(s)
                if (!needsUpdate(sent, sentAt, now, at)) return@collect
                sent = now
                sentAt = at
                withContext(worker) { runCatching { to.show(now) }.onFailure { android.util.Log.w("SystemControls", "Update failed", it) } }
            }
        }
    }

    fun close() {
        job?.cancel()
        runCatching { panel?.close() }
        panel = null
    }

    private fun describe(s: PlayerState): NowPlaying? {
        val song = s.current ?: return null
        return NowPlaying(song.title, song.artist, s.isPlaying || s.buffering, s.durationMs, s.positionMs, s.speed, cover(song.mediaId))
    }

    // ---- the cover as a file, which is what these systems take

    private var coverOf: String? = null
    private var coverFile: File? = null

    /** The cover of a song, or null until it has been written; then the state collected next has it. */
    private fun cover(mediaId: String): File? {
        if (coverOf != mediaId) {
            coverOf = mediaId
            coverFile = null
            scope.launch {
                val file = withContext(Dispatchers.IO) { runCatching { write(mediaId) }.getOrNull() }
                if (coverOf == mediaId) coverFile = file
            }
        }
        return coverFile
    }

    private fun write(mediaId: String): File? {
        val key = coverKey(mediaId) ?: return null
        val bytes = (if (key.startsWith("https://")) Covers.fetch(key) else LocalLibrary.fileOf(key.toLongOrNull() ?: -1)?.let(LocalLibrary::cover)) ?: return null
        val dir = File(App.instance.cacheDir, "now-playing").apply { mkdirs() }
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(4).forEach { it.delete() }
        // A name of its own: panels keep a picture for as long as its address stays the same.
        return File(dir, Integer.toHexString(mediaId.hashCode()) + ".img").apply { writeBytes(bytes) }
    }
}
