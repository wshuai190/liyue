package com.wshuai.liyue.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.wshuai.liyue.App
import com.wshuai.liyue.SecondSource
import com.wshuai.liyue.YouTubeCookies
import com.wshuai.liyue.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** [index] is the position in the order songs were added; the queue list itself is in play order. */
data class QueueEntry(val index: Int, val mediaId: String, val title: String, val artist: String)

data class PlayerState(
    val queue: List<QueueEntry> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val volume: Float = 1f,
    val speed: Float = 1f,
    /** Last playback problem, cleared by the next user action. */
    val message: String? = null,
) {
    val current: QueueEntry? get() = queue.getOrNull(index)
}

/** Something to play straight from its page while (or instead of) being downloaded. */
data class StreamItem(val title: String, val artist: String, val pageUrl: String)

/** Where an item lands when moved by [delta] places, or null when that would leave the queue. */
internal fun queueMoveTarget(from: Int, delta: Int, count: Int): Int? =
    (from + delta).takeIf { from in 0 until count && it in 0 until count && it != from }

/**
 * The songs to play and the order they are played in. Pure, so it can be unit-tested. [added] is
 * the order songs were put in, [order] the order they are heard in; they differ while shuffling.
 */
internal class PlayQueue {
    class Item(val mediaId: String, val title: String, val artist: String)

    var added: List<Item> = emptyList(); private set
    var order: List<Item> = emptyList(); private set
    var current: Item? = null; private set
    var shuffle = false; private set
    val position get() = order.indexOfFirst { it === current }

    fun set(items: List<Item>, start: Int, shuffled: Boolean) {
        added = items
        current = items.getOrNull(start)
        shuffle = shuffled
        arrange()
    }

    fun setShuffle(on: Boolean) { shuffle = on; arrange() }
    private fun arrange() { order = if (!shuffle) added else listOfNotNull(current) + added.filter { it !== current }.shuffled() }

    /** Puts [items] right behind the current song, or at the end. While shuffling they stay where they are put. */
    fun add(items: List<Item>, next: Boolean) {
        fun List<Item>.with(): List<Item> {
            val at = if (next) indexOfFirst { it === current } + 1 else size
            return take(at) + items + drop(at)
        }
        added = added.with()
        order = order.with()
        if (current == null) current = order.firstOrNull()
    }

    /** The playing song stays; anything else may go. */
    fun remove(item: Item): Boolean {
        if (item === current || added.none { it === item }) return false
        added = added.filter { it !== item }
        order = order.filter { it !== item }
        return true
    }

    /** Moves a song by [delta] places in the play order. */
    fun move(item: Item, delta: Int) {
        val from = order.indexOfFirst { it === item }
        val to = queueMoveTarget(from, delta, order.size) ?: return
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        if (!shuffle) added = order
    }

    fun go(item: Item) { if (order.any { it === item }) current = item }

    /** The song after (or before) the current one, or null at the end; [wrap] starts over. */
    fun neighbour(step: Int, wrap: Boolean): Item? {
        if (order.isEmpty()) return null
        val to = position + step
        return order.getOrNull(to) ?: if (wrap) order[Math.floorMod(to, order.size)] else null
    }
}

/** The player behind the whole window. Call it on the UI thread. */
object PlayerConnection {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = PlayQueue()
    private val guard = PlaybackFailureGuard()
    private var sound: Sound? = null
    private var wanted = false          // the listener wants music, even while it is still loading
    private var buffering = false
    private var resumeAt = 0L           // where a song that is not loaded will begin
    private var knownDuration = 0L
    private var volume = 1f
    private var speed = 1f
    private var repeat = Player.REPEAT_MODE_OFF
    private var message: String? = null
    private var ticker: Job? = null
    private var prepared: String? = null
    private var savedAt = 0L

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    /** Media id of the current song. Lists follow this instead of [state], which changes four times a second. */
    private val _currentId = MutableStateFlow<String?>(null)
    val currentId: StateFlow<String?> = _currentId

    private val recorder by lazy { PlayRecorder(App.instance, Facade) }
    private object Facade : Player {
        override val currentMediaItem get() = queue.current?.let { MediaItem(it.mediaId, MediaMetadata(it.title, it.artist)) }
        override val isPlaying get() = _state.value.isPlaying
        override val duration get() = _state.value.durationMs
    }

    private val events = object : Sound.Events {
        override fun started(sound: Sound) { scope.launch { if (sound === this@PlayerConnection.sound) onStarted() } }
        override fun ended(sound: Sound) { scope.launch { if (sound === this@PlayerConnection.sound) onEnded(sound) } }
        override fun failed(sound: Sound, error: Exception) { scope.launch { if (sound === this@PlayerConnection.sound) onFailed(sound, error) } }
    }

    // ------------------------------------------------------------------ life

    /** Set while nobody looks at the window: the position then moves once a second, which saves drawing. */
    @Volatile var calm = false

    @Suppress("UNUSED_PARAMETER")
    fun connect(ctx: Context) {
        if (ticker != null) return
        ticker = scope.launch {
            while (true) {
                delay(if (calm) 1_000 else 250)
                if (sound != null) { publish(); prepareNext() }
                if (_state.value.isPlaying && System.currentTimeMillis() - savedAt > 5_000) save()
            }
        }
    }

    /** Brings back the queue of the last run, paused where it was. */
    fun restore(ctx: Context) {
        connect(ctx)
        Equalizer.load(ctx)
        StreamCache.clearParts(ctx)
        StreamResolver.onSecondSource = { page ->
            val site = com.wshuai.liyue.Track("", url = SecondSource.known(page)).site
            com.wshuai.liyue.ui.Notices.show(tr("YouTube 暂时不放行，已改放${site}的同一首", "YouTube refused; playing the same song from $site"))
        }
        val saved = PlayerPrefs.load(ctx) ?: return
        queue.set(saved.queue.map { PlayQueue.Item(it.mediaId, it.title, it.artist) }, saved.index, saved.shuffle)
        resumeAt = saved.positionMs
        repeat = saved.repeatMode
        volume = saved.volume
        publish()
    }

    /** Only the Android app lets go of its player. */
    fun release() = Unit

    /** The window is closing. */
    fun shutdown() {
        save()
        recorder.finish()
        sound?.close()
        sound = null
    }

    private fun save() {
        savedAt = System.currentTimeMillis()
        val s = _state.value
        PlayerPrefs.save(App.instance, SavedPlayback(
            queue.added.map { SavedTrack(it.mediaId, it.title, it.artist) },
            queue.added.indexOfFirst { it === queue.current }.coerceAtLeast(0), s.positionMs, queue.shuffle, repeat, volume))
    }

    private fun publish() {
        val before = _state.value
        val s = sound
        val position = s?.positionMs ?: resumeAt
        val playing = s != null && wanted && !buffering
        val positions = java.util.IdentityHashMap<PlayQueue.Item, Int>().apply { queue.added.forEachIndexed { i, t -> put(t, i) } }
        _state.value = PlayerState(
            queue = queue.order.map { QueueEntry(positions[it] ?: -1, it.mediaId, it.title, it.artist) },
            index = queue.position, isPlaying = playing, buffering = buffering && wanted,
            positionMs = position, durationMs = (s?.durationMs ?: 0L).takeIf { it > 0 } ?: knownDuration,
            shuffle = queue.shuffle, repeatMode = repeat, volume = volume, speed = speed, message = message,
        )
        _currentId.value = queue.current?.mediaId
        if (before.isPlaying != playing) recorder.onIsPlayingChanged(playing)
        recorder.onEvents(Facade, Player.Events())
    }

    // ------------------------------------------------------------------ playing

    /** Starts the current song at [at]; [reason] tells the play history how it got here, null = same song. */
    private fun load(at: Long, reason: Int?) {
        sound?.close()
        sound = null
        val item = queue.current ?: return publish()
        if (reason != null) {
            knownDuration = 0
            prepared = null
            _state.value = _state.value.copy(isPlaying = false)
            recorder.onMediaItemTransition(Facade.currentMediaItem, reason)
        }
        resumeAt = at
        buffering = true
        if (isStreamId(item.mediaId)) SecondSource.note(streamPage(item.mediaId), item.title, item.artist)
        sound = Sound(item.mediaId, at, speed, volume, !wanted, events).also { it.start() }
        publish()
        save()
    }

    /** Looks up the next song's address ahead of time, so that it starts without a wait. */
    private fun prepareNext() {
        val s = _state.value
        if (!s.isPlaying || s.positionMs < 8_000) return
        val next = queue.neighbour(1, repeat == Player.REPEAT_MODE_ALL)?.mediaId ?: return
        if (next == prepared || !isStreamId(next)) return
        prepared = next
        scope.launch(Dispatchers.IO) {
            val page = streamPage(next)
            if (StreamCache.get(App.instance, page) == null) runCatching { StreamResolver.resolveAnywhere(page) }
        }
    }

    private fun onStarted() {
        buffering = false
        guard.reset()
        publish()
    }

    private fun onEnded(sound: Sound) {
        knownDuration = sound.durationMs
        val sleeping = sleepAt.value == SLEEP_AFTER_TRACK
        if (sleeping) sleepAt.value = null
        advance(auto = true, play = !sleeping)
    }

    private fun advance(auto: Boolean, play: Boolean) {
        val again = auto && repeat == Player.REPEAT_MODE_ONE
        val next = if (again) queue.current else queue.neighbour(1, repeat == Player.REPEAT_MODE_ALL)
        if (next == null || !play) {
            val length = knownDuration
            sound?.close()
            sound = null
            wanted = false
            buffering = false
            recorder.onPlaybackStateChanged(Player.STATE_ENDED)
            // Stays at its end, where the radio sees that the music ran out. Play starts it over.
            resumeAt = length
            if (next != null && next !== queue.current) { queue.go(next); resumeAt = 0; knownDuration = 0 }
            publish()
            save()
            return
        }
        queue.go(next)
        wanted = true
        load(0, if (again) Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT else if (auto) Player.MEDIA_ITEM_TRANSITION_REASON_AUTO else Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    private fun onFailed(sound: Sound, error: Exception) {
        android.util.Log.w("Player", "Could not play ${queue.current?.mediaId}", error)
        val title = queue.current?.title.orEmpty().take(40)
        val why = when (error) {
            is NoSpeakers -> tr("没有可用的扬声器", "No speakers available")
            is java.io.FileNotFoundException -> tr("文件不见了", "the file is missing")
            else -> YouTubeCookies.friendlyError(error).take(120)
        }
        message = tr("无法播放「$title」：$why", "Cannot play “$title”: $why")
        val stop = error is NoSpeakers || guard.record(queue.order.size) || queue.neighbour(1, false) == null
        sound.close()
        this@PlayerConnection.sound = null
        buffering = false
        if (stop) {
            wanted = false
            guard.reset()
            publish()
        } else advance(auto = false, play = true)
    }

    // ------------------------------------------------------------------ what the listener does

    private fun begin(items: List<PlayQueue.Item>, start: Int, shuffle: Boolean) {
        if (items.isEmpty()) return
        message = null
        wanted = true
        queue.set(items, start, shuffle)
        load(0, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    private fun StreamItem.item() = PlayQueue.Item(streamMediaId(pageUrl), title, artist)
    private fun LocalTrack.item() = PlayQueue.Item(id.toString(), title, artist)

    @Suppress("UNUSED_PARAMETER")
    fun playStreams(ctx: Context, items: List<StreamItem>, start: Int = 0) { if (items.isNotEmpty()) begin(items.map { it.item() }, start.coerceIn(items.indices), false) }

    fun addStreams(ctx: Context, items: List<StreamItem>) {
        if (queue.order.isEmpty()) return playStreams(ctx, items)
        queue.add(items.map { it.item() }, next = false)
        publish()
    }

    @Suppress("UNUSED_PARAMETER")
    fun play(ctx: Context, tracks: List<LocalTrack>, start: Int = 0, shuffle: Boolean = false) {
        if (tracks.isNotEmpty()) begin(tracks.map { it.item() }, if (shuffle) tracks.indices.random() else start.coerceIn(tracks.indices), shuffle)
    }

    fun playNext(ctx: Context, track: LocalTrack) = enqueue(ctx, track, true)
    fun addToQueue(ctx: Context, track: LocalTrack) = enqueue(ctx, track, false)
    private fun enqueue(ctx: Context, track: LocalTrack, next: Boolean) {
        if (queue.order.isEmpty()) return play(ctx, listOf(track))
        queue.add(listOf(track.item()), next)
        publish()
        save()
    }

    fun play() {
        if (queue.current == null) return
        message = null
        wanted = true
        val s = sound
        if (s != null) { s.hold(false); publish() } else {
            // A song that had ended starts over.
            val over = knownDuration > 0 && resumeAt >= knownDuration - 1_000
            load(if (over) 0 else resumeAt, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        }
    }

    fun pause() {
        wanted = false
        sound?.hold(true)
        publish()
        save()
    }

    fun togglePlay() = if (wanted) pause() else play()
    fun next() { message = null; if (queue.neighbour(1, repeat == Player.REPEAT_MODE_ALL) != null) advance(auto = false, play = true) }

    /** Back to the beginning first, as every player does; a second press goes to the song before. */
    fun previous() {
        message = null
        val before = queue.neighbour(-1, repeat == Player.REPEAT_MODE_ALL)
        if (_state.value.positionMs > 3_000 || before == null) return seekTo(0)
        queue.go(before)
        wanted = true
        load(0, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    fun seekTo(ms: Long) {
        val length = _state.value.durationMs
        val to = ms.coerceIn(0, if (length > 0) (length - 500).coerceAtLeast(0) else Long.MAX_VALUE)
        if (sound == null) { resumeAt = to; publish() } else load(to, null)
    }
    fun seekBy(deltaMs: Long) = seekTo(_state.value.positionMs + deltaMs)

    /** [position] is a place in the play order. */
    fun skipTo(position: Int) {
        val item = queue.order.getOrNull(position) ?: return
        message = null
        queue.go(item)
        wanted = true
        load(0, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    /** Drops the song with this [QueueEntry.index]. The playing one is kept. */
    fun removeAt(index: Int) {
        queue.added.getOrNull(index)?.let { if (queue.remove(it)) { publish(); save() } }
    }

    /** Moves the song with this [QueueEntry.index] up or down in the play order. */
    fun move(index: Int, delta: Int) {
        queue.added.getOrNull(index)?.let { queue.move(it, delta); publish(); save() }
    }

    /** Right now, finer than the four times a second [state] changes. */
    internal fun positionMs(): Long = sound?.positionMs ?: resumeAt

    fun setVolume(v: Float) { volume = v.coerceIn(0f, 1f); sound?.volume = volume; publish() }
    fun volumeStep(delta: Float) = setVolume(volume + delta)
    fun setSpeed(v: Float) {
        speed = v.coerceIn(0.5f, 2f)
        if (sound != null) load(_state.value.positionMs, null) else publish()
    }
    fun toggleShuffle() { queue.setShuffle(!queue.shuffle); publish(); save() }
    fun cycleRepeat() {
        repeat = when (repeat) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        publish()
        save()
    }

    // ------------------------------------------------------------------ sleep timer

    /** When playback will stop on its own (wall-clock ms), [SLEEP_AFTER_TRACK], or null. */
    val sleepAt = MutableStateFlow<Long?>(null)
    const val SLEEP_AFTER_TRACK = -1L
    private var sleeper: Job? = null

    /** 0 turns the timer off. */
    fun sleepIn(minutes: Int) {
        sleeper?.cancel()
        sleepAt.value = if (minutes <= 0) null else System.currentTimeMillis() + minutes * 60_000L
        if (minutes > 0) sleeper = scope.launch {
            // Checked often instead of one long wait: a laptop may be asleep in between.
            while (System.currentTimeMillis() < (sleepAt.value ?: return@launch)) delay(1_000)
            sleepAt.value = null
            pause()
        }
    }
    fun sleepAfterTrack() { sleeper?.cancel(); sleepAt.value = SLEEP_AFTER_TRACK }
}
