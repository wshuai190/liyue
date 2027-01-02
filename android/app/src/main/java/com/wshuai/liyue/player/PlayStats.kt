package com.wshuai.liyue.player

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.wshuai.liyue.settle
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONArray

/** One listen. [completed] is false when the song was left early. */
internal data class PlayEvent(val track: TrackRef, val at: Long, val listenedMs: Long, val completed: Boolean) {
    /** Skipping past a song after a few seconds does not count as hearing it. */
    val heard: Boolean get() = completed || listenedMs >= 30_000
}

internal const val MAX_EVENTS = 5000
private const val MIN_LISTENED_MS = 1_000L

internal fun eventToJson(e: PlayEvent): JSONArray =
    refToJson(e.track).put(e.at).put(e.listenedMs).put(if (e.completed) 1 else 0)

internal fun eventFromJson(json: JSONArray?): PlayEvent? {
    if (json == null) return null
    val ref = refFromJson(json) ?: return null
    val at = json.optLong(4)
    return if (at <= 0) null else PlayEvent(ref, at, json.optLong(5).coerceAtLeast(0), json.optInt(6) == 1)
}

/** One event per line, each after a line break, so a half-written line only loses itself. */
internal fun encodeEvents(events: List<PlayEvent>): String = events.joinToString("") { "\n" + eventToJson(it) }

internal fun decodeEvents(raw: String): List<PlayEvent> = raw.lineSequence().filter { it.isNotBlank() }
    .mapNotNull { line -> runCatching { eventFromJson(JSONArray(line)) }.getOrNull() }.toList()

/** Joins two histories without counting the same listen twice; the oldest go first when over [max]. */
internal fun mergeEvents(current: List<PlayEvent>, incoming: List<PlayEvent>, max: Int = MAX_EVENTS): List<PlayEvent> =
    (current + incoming).distinctBy { it.at to it.track.nameKey }.sortedBy { it.at }.takeLast(max)

/** Turns play / pause / next into [PlayEvent]s. [now] values are a monotonic clock in ms. */
internal class PlayTracker(private val save: (PlayEvent) -> Unit) {
    private var track: TrackRef? = null
    private var startedAt = 0L
    private var listened = 0L
    private var since: Long? = null

    fun playing(ref: TrackRef, now: Long, wallClock: Long) {
        if (track == null) {
            track = ref
            startedAt = wallClock
            listened = 0
        }
        if (since == null) since = now
    }

    fun paused(now: Long) {
        since?.let { listened += (now - it).coerceAtLeast(0) }
        since = null
    }

    /** The length is often known only after playback has started. */
    fun duration(ms: Long) {
        if (ms > 0) track = track?.copy(durationMs = ms)
    }

    /** [ended]: the song ran to its end by itself. */
    fun finish(now: Long, ended: Boolean) {
        paused(now)
        val ref = track ?: return
        track = null
        if (listened < MIN_LISTENED_MS) return
        val mostly = ref.durationMs > 0 && listened >= ref.durationMs * 8 / 10
        save(PlayEvent(ref, startedAt, listened, ended || mostly))
    }
}

/** Watches the service's player and stores each listen. Runs on the player's thread. */
internal class PlayRecorder(ctx: Context, private val player: Player) : Player.Listener {
    private val app = ctx.applicationContext
    private val tracker = PlayTracker { PlayStats.record(app, it) }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) start(player.currentMediaItem) else tracker.paused(SystemClock.elapsedRealtime())
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        tracker.finish(SystemClock.elapsedRealtime(), ended = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        if (player.isPlaying) start(mediaItem)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) finish(ended = true)
    }

    override fun onEvents(player: Player, events: Player.Events) = tracker.duration(player.duration)

    fun finish(ended: Boolean = false) = tracker.finish(SystemClock.elapsedRealtime(), ended)

    private fun start(item: MediaItem?) {
        if (item == null) return
        val title = item.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: return
        val ref = TrackRef(title, item.mediaMetadata.artist?.toString().orEmpty(), mediaId = item.mediaId.toLongOrNull() ?: 0)
        tracker.playing(ref, SystemClock.elapsedRealtime(), System.currentTimeMillis())
    }
}

/** The listening history: a text file that is appended to and trimmed now and then. */
internal object PlayStats {
    private const val SLACK = 500
    private val writer = Executors.newSingleThreadExecutor()
    private var count = -1

    fun record(ctx: Context, event: PlayEvent) {
        val app = ctx.applicationContext
        writer.execute {
            runCatching { append(app, event) }
                .onFailure { android.util.Log.w("PlayStats", "Could not save a play", it) }
        }
    }

    @Synchronized
    private fun append(ctx: Context, event: PlayEvent) {
        if (count < 0) count = load(ctx).size
        file(ctx).appendText(encodeEvents(listOf(event)))
        count++
        if (count > MAX_EVENTS + SLACK) edit(ctx) { it }
    }

    /** Oldest first. Reads a file, so call it off the main thread. */
    @Synchronized
    fun load(ctx: Context): List<PlayEvent> =
        file(ctx).let { if (it.exists()) decodeEvents(it.readText()) else emptyList() }

    /** Rewrites the history. Also off the main thread. */
    @Synchronized
    fun edit(ctx: Context, change: (List<PlayEvent>) -> List<PlayEvent>) {
        val next = change(load(ctx)).takeLast(MAX_EVENTS)
        val target = file(ctx)
        val temp = File(target.path + ".tmp")
        temp.writeText(encodeEvents(next))
        temp.settle()
        if (!temp.renameTo(target)) throw java.io.IOException("Could not replace ${target.name}")
        count = next.size
    }

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "play_stats.jsonl")
}
