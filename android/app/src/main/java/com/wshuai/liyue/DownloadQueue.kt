package com.wshuai.liyue

import android.content.Context
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A download waiting for a slot. Lower ids were asked for earlier. */
internal data class Waiting(val id: Long, val batch: Boolean)

/**
 * The next download to start, or null when nothing may start now. [running] holds the batch flag
 * of each running download. What the user is waiting for goes first, and batch downloads always
 * leave one of the [max] slots free for it.
 */
internal fun nextToStart(waiting: List<Waiting>, running: Collection<Boolean>, max: Int): Waiting? {
    if (running.size >= max) return null
    waiting.filter { !it.batch }.minByOrNull { it.id }?.let { return it }
    if (running.count { it } >= (max - 1).coerceAtLeast(1)) return null
    return waiting.filter { it.batch }.minByOrNull { it.id }
}

/**
 * App-wide download queue (survives screen rotation and leaving the app). The list is kept on
 * disk: after a restart, what had not finished comes back as [DlState.INTERRUPTED].
 */
object DownloadQueue {
    private const val MAX_PARALLEL = 3
    private val WAITING get() = tr("排队中…", "Waiting…")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicLong(1)
    private val jobs = ConcurrentHashMap<Long, Job>()

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items

    private class Slot(val lane: Waiting, val needsEngine: Boolean) {
        val granted = CompletableDeferred<Unit>()
    }

    // Guarded by lock.
    private val lock = Any()
    private val waiting = mutableListOf<Slot>()
    private val running = HashMap<Long, Boolean>()
    private var pause: Job? = null

    /** Why nothing starts at the moment; null when the queue is not paused. */
    @Volatile private var pausedText: String? = null

    init {
        val app: Context = App.instance
        App.instance.ready.invokeOnCompletion { pump() }
        SecondSource.onMoved = { retryRefused(app) }
        scope.launch {
            Downloader.clearLeftovers(app)
            val restored = DownloadStore.read(app, System.currentTimeMillis())
            if (restored.isNotEmpty()) {
                val first = ids.getAndAdd(restored.size.toLong())
                _items.update { list -> list + restored.mapIndexed { i, d -> d.copy(jobId = first + i) } }
            }
            // The phone may have come to another network in the meantime.
            if (!SecondSource.refusing()) retryRefused(app)
            // Only now may the file be written. The list is conflated while this waits.
            _items.distinctUntilChanged(::sameOnDisk).collect {
                DownloadStore.write(app, it)
                delay(500)
            }
        }
    }

    // ------------------------------------------------------------------ item state

    /** Changes an unfinished item; a finished one stays as it is. */
    private fun change(id: Long, f: (DownloadItem) -> DownloadItem) =
        _items.update { list -> list.map { if (it.jobId == id && !it.finished) f(it) else it } }

    /** Ends an item. False when it had already ended (e.g. was cancelled) or is gone: then nothing changes. */
    private fun settle(id: Long, state: DlState, status: String, uri: String? = null, refused: Boolean = false): Boolean {
        while (true) {
            val now = _items.value
            if (now.none { it.jobId == id && !it.finished }) return false
            val next = now.map {
                if (it.jobId != id) it else it.copy(
                    state = state, status = status, uri = uri, refused = refused, finishedAt = System.currentTimeMillis(),
                    progress = if (state == DlState.DONE || state == DlState.EXISTED) 100f else it.progress,
                )
            }
            if (_items.compareAndSet(now, next)) return true
        }
    }

    private fun isOver(id: Long) = _items.value.none { it.jobId == id && !it.finished }

    // ------------------------------------------------------------------ slots

    private fun register(item: DownloadItem) =
        Slot(Waiting(item.jobId, item.batch), fromYouTube(item) && !SecondSource.refusing())
            .also { synchronized(lock) { waiting += it } }

    private fun fromYouTube(item: DownloadItem) = item.track.source != Source.ARCHIVE && !SecondSource.owns(item.track.url.orEmpty())

    /** Lets a download of many songs ask YouTube only as often as it puts up with; one the user waits for goes at once. */
    private suspend fun takeTurn(item: DownloadItem) {
        if (!fromYouTube(item) || SecondSource.refusing()) return
        if (!item.batch) return Pace.youTube.count()
        val wait = Pace.youTube.turn()
        if (wait < 1_000) return delay(wait)
        change(item.jobId) { it.copy(status = tr("稍等几秒，免得被 YouTube 拦", "Pausing so that YouTube does not block us")) }
        delay(wait)
    }

    /** Hands free slots to waiting downloads. */
    private fun pump() {
        val start = mutableListOf<Slot>()
        synchronized(lock) {
            if (pausedText != null) return
            val engine = App.instance.ready.isCompleted
            while (true) {
                val open = waiting.filter { engine || !it.needsEngine }
                val next = nextToStart(open.map { it.lane }, running.values, MAX_PARALLEL) ?: break
                val slot = open.first { it.lane == next }
                waiting.remove(slot)
                running[next.id] = next.batch
                start += slot
            }
        }
        start.forEach { it.granted.complete(Unit) }
    }

    private fun release(id: Long) {
        synchronized(lock) {
            waiting.removeAll { it.lane.id == id }
            running.remove(id)
        }
        pump()
    }

    /** Starts nothing new for [ms]; downloads already running go on. */
    private fun pauseFor(ms: Long) {
        val until = LocalTime.now().plusNanos(ms * 1_000_000).format(DateTimeFormatter.ofPattern("HH:mm"))
        synchronized(lock) {
            pausedText = tr("来源限制请求频率（HTTP 429），约 $until 自动继续", "Too many requests (HTTP 429), continues around $until")
            pause?.cancel()
            pause = scope.launch {
                delay(ms)
                // A newer pause cancels this one under the same lock.
                synchronized(lock) {
                    if (!isActive) return@launch
                    pausedText = null
                }
                showWaiting()
                pump()
            }
        }
        showWaiting()
    }

    private fun showWaiting() = _items.update { list ->
        list.map { if (it.state == DlState.QUEUED) it.copy(status = pausedText ?: WAITING) else it }
    }

    // ------------------------------------------------------------------ public API

    /**
     * Queues [tracks] and returns the first id of their consecutive block of job ids.
     * [batch] downloads give way to the others; long selections count as a batch by default.
     */
    fun enqueue(
        ctx: Context, tracks: List<Track>, quality: String, subfolder: String?,
        batch: Boolean = tracks.size > MAX_PARALLEL,
    ): Long? {
        if (tracks.isEmpty()) return null
        // Without a playlist folder, a download is filed under its automatic category.
        return add(ctx, tracks.map { DownloadItem(0, it, subfolder ?: archiveFolder(it), quality = quality, batch = batch) })
    }

    /** Newest first; keeps the selection order inside one batch. */
    private fun add(ctx: Context, wanted: List<DownloadItem>): Long {
        val app = ctx.applicationContext
        val first = ids.getAndAdd(wanted.size.toLong())
        val status = pausedText ?: WAITING
        val fresh = wanted.mapIndexed { i, d -> d.copy(jobId = first + i, status = status) }
        val names = fresh.map { songKey(it.track) }.toSet()
        // Asking for a song again replaces its interrupted entry.
        _items.update { list -> fresh + list.filterNot { it.interrupted && songKey(it.track) in names } }
        DownloadService.start(app)
        val slots = fresh.map(::register)
        fresh.forEachIndexed { i, item ->
            val job = scope.launch(start = CoroutineStart.LAZY) { run(app, item, slots[i]) }
            jobs[item.jobId] = job
            job.invokeOnCompletion {
                jobs.remove(item.jobId)
                release(item.jobId)
            }
            job.start()
        }
        pump()
        return first
    }

    private fun songKey(t: Track) = t.url ?: t.fileName

    private suspend fun run(app: Context, item: DownloadItem, first: Slot) {
        val id = item.jobId
        val failures = mutableListOf<FailureKind>()
        var slot = first
        while (true) {
            val error: Exception = try {
                slot.granted.await()
                if (isOver(id)) return
                if (slot.needsEngine) App.instance.ready.await()
                change(id) { it.copy(state = DlState.RUNNING, progress = -1f, status = tr("开始…", "Starting…"), attempts = failures.size + 1) }
                takeTurn(item)
                if (isOver(id)) return
                val r = Downloader.download(app, item.track, item.quality, item.subfolder, id, { isOver(id) }) { p, s ->
                    change(id) { it.copy(progress = p, status = s) }
                }
                val kept = settle(
                    id, if (r.existed) DlState.EXISTED else DlState.DONE,
                    if (r.existed) tr("手机上已有 ✓", "Already on this phone ✓") else savedText(item.quality), r.uri.toString(),
                )
                // Cancelled while the file was being saved: cancelling wins.
                if (!kept && !r.existed) Downloader.discard(app, r.uri)
                return
            } catch (e: YtDlp.Cancelled) {
                settle(id, DlState.CANCELLED, tr("已取消", "Cancelled"))
                return
            } catch (e: CancellationException) {
                settle(id, DlState.CANCELLED, tr("已取消", "Cancelled"))
                throw e
            } catch (e: Exception) {
                e
            } finally {
                release(id)
            }

            if (isOver(id)) return
            val reason = YouTubeCookies.friendlyError(error)
            val kind = failureKind(generateSequence<Throwable>(error) { it.cause }.take(4).joinToString(" ") { it.toString() })
            val step = retryStep(kind, failures)
            if (step == null) {
                android.util.Log.w("Download", error.toString().takeLast(600))
                settle(id, DlState.FAILED, tr("失败 · ", "Failed · ") + reason.take(160), refused = SecondSource.refused(error))
                return
            }
            failures += kind
            change(id) {
                it.copy(state = DlState.QUEUED, progress = -1f, status = tr("${reason.take(60)} · ${step.waitMs / 1000} 秒后自动重试", "${reason.take(60)} · retrying in ${step.waitMs / 1000} s"))
            }
            if (step.pauseQueue) pauseFor(step.waitMs) else delay(step.waitMs)
            change(id) { it.copy(status = pausedText ?: WAITING) }
            slot = register(item)
            pump()
        }
    }

    fun cancel(id: Long) = end(id, DlState.CANCELLED, tr("已取消", "Cancelled"))

    private fun end(id: Long, state: DlState, status: String) {
        // The state goes first: the running download looks at it before saving.
        settle(id, state, status)
        val job = jobs[id] ?: return
        job.cancel()
        scope.launch { Downloader.kill(id) }
    }

    /** Cancels everything that has not finished yet. */
    fun cancelAll() = _items.value.filterNot { it.finished }.forEach { cancel(it.jobId) }

    /** Stops everything but keeps it in the list, to be continued with [resumeInterrupted]. */
    internal fun interruptAll(status: String = INTERRUPTED_STATUS) =
        _items.value.filterNot { it.finished }.forEach { end(it.jobId, DlState.INTERRUPTED, status) }

    fun retry(ctx: Context, item: DownloadItem, quality: String) {
        _items.update { list -> list.filterNot { it.jobId == item.jobId } }
        enqueue(ctx, listOf(item.track), if (videoHeight(item.quality) != null) item.quality else quality, item.subfolder)
    }

    /** Tries again what YouTube refused on another network. */
    fun retryRefused(ctx: Context) {
        val again = _items.getAndUpdate { list -> list.filterNot { it.state == DlState.FAILED && it.refused } }.filter { it.state == DlState.FAILED && it.refused }
        if (again.isNotEmpty()) add(ctx, again.map { DownloadItem(0, it.track, it.subfolder, quality = it.quality, batch = it.batch || again.size > MAX_PARALLEL) })
    }

    /**
     * Starts every interrupted download again and returns how many there were. Each keeps the
     * bitrate it was asked for unless [quality] is given; a video stays a video.
     */
    fun resumeInterrupted(ctx: Context, quality: String? = null): Int {
        val left = _items.getAndUpdate { list -> list.filterNot { it.interrupted } }.filter { it.interrupted }
        if (left.isEmpty()) return 0
        add(ctx, left.map {
            DownloadItem(0, it.track, it.subfolder, quality = quality?.takeIf { _ -> videoHeight(it.quality) == null } ?: it.quality, batch = it.batch || left.size > MAX_PARALLEL)
        })
        return left.size
    }

    /** Takes one ended task off the list; its file stays. */
    fun remove(id: Long) = _items.update { list -> list.filterNot { it.jobId == id && it.finished } }

    /** Removes everything that is not waiting or running, interrupted items included. */
    fun clearFinished() = _items.update { list -> list.filterNot { it.finished } }
}

internal fun archiveFolder(track: Track): String? =
    com.wshuai.liyue.player.archiveFolderFor(track.title, track.artist, track.album)
