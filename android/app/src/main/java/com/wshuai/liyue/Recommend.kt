package com.wshuai.liyue

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import com.wshuai.liyue.player.LibraryWork
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayEvent
import com.wshuai.liyue.player.PlayStats
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlayerState
import com.wshuai.liyue.player.SongId
import com.wshuai.liyue.player.StreamItem
import com.wshuai.liyue.player.StreamResolver
import com.wshuai.liyue.player.isYouTube
import com.wshuai.liyue.player.libraryKey
import com.wshuai.liyue.player.libraryKeys
import com.wshuai.liyue.player.sameSong
import com.wshuai.liyue.player.singerOf
import com.wshuai.liyue.player.songIdOf
import com.wshuai.liyue.player.streamMediaId
import com.wshuai.liyue.player.workOf
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

// "随便听听": turn what is already in the library into a search for something new.

internal const val LISTEN_OBJECTIVE = "寻找可以直接听的单曲视频页面：官方音源、官方MV或完整单曲。" +
    "不要整集正片、访谈、综艺花絮、reaction、教学、合集、串烧和翻唱。"
/** General themes, for an empty library and for some variety. */
private val fallbackSeeds get() = if (I18n.english) listOf("new pop songs", "indie songs", "classic rock songs", "film soundtrack theme song", "acoustic love songs")
    else listOf("华语 流行 新歌", "经典 老歌", "影视剧 OST 主题曲", "民谣 歌曲", "欧美 流行 热门歌曲")

/**
 * Search phrases built from the library, most listened-to names first: singers and shows that
 * appear in at least one title or tag. Falls back to general themes for an empty library.
 */
internal fun listenSeeds(tracks: List<Pair<String, String>>): List<String> {
    val singers = tracks.mapNotNull { singerOf(it.first, it.second) }.groupingBy { it }.eachCount()
    val works = tracks.mapNotNull { workOf(it.first) }.groupingBy { it }.eachCount()
    val seeds = (singers.map { "${it.key} 歌曲" to it.value } + works.map { "${it.key} 主题曲 插曲" to it.value })
        .sortedByDescending { it.second }.map { it.first }
    return (seeds + fallbackSeeds).distinct()
}

private const val SINGER_SEED = " 歌曲"
private const val WORK_SEED = " 主题曲 插曲"

/** How much one listen says about a taste: finishing a song counts most, leaving at once counts against it. */
private fun listenPoints(e: PlayEvent): Double = when {
    e.completed -> 3.0
    e.heard -> 1.0
    else -> -1.5
}

/**
 * Search phrases with their chances of being picked. A song in the library is worth 1 point to its
 * singer and its show, a favourite 4 more, and each listen adds or takes away [listenPoints].
 * The square root keeps one big name from being picked all the time. General themes always have a
 * small chance, and disliked singers have none.
 */
internal fun weightedSeeds(
    tracks: List<Pair<String, String>>, events: List<PlayEvent> = emptyList(),
    favourites: List<Pair<String, String>> = emptyList(), dislikes: List<RadioDislike> = emptyList(),
): List<Pair<String, Double>> {
    val points = LinkedHashMap<String, Double>()
    fun add(name: Pair<String, String>, value: Double) {
        singerOf(name.first, name.second)?.let { points[it + SINGER_SEED] = (points[it + SINGER_SEED] ?: 0.0) + value }
        workOf(name.first)?.let { points[it + WORK_SEED] = (points[it + WORK_SEED] ?: 0.0) + value }
    }
    tracks.forEach { add(it, 1.0) }
    favourites.forEach { add(it, 4.0) }
    events.groupBy { it.track.title to it.track.artist }.forEach { (name, plays) -> add(name, plays.sumOf { listenPoints(it) }) }
    dislikes.filter { it.scope == DislikeScope.SINGER }.forEach { points.remove(it.name + SINGER_SEED) }
    val themes = if (points.isEmpty()) 1.0 else 0.3
    return points.map { (seed, value) -> seed to if (value <= 0) 0.1 else sqrt(value) } + fallbackSeeds.map { it to themes }
}

/** A weighted random phrase. [recent] ones (newest first) are avoided, the newest most of all. */
internal fun pickSeed(seeds: List<Pair<String, Double>>, recent: List<String> = emptyList(), random: Random = Random.Default): String? {
    val pool = seeds.filter { it.first !in recent }
        .ifEmpty { seeds.filter { it.first != recent.firstOrNull() } }.ifEmpty { seeds }
    var at = random.nextDouble() * pool.sumOf { it.second }
    for ((seed, weight) in pool) {
        at -= weight
        if (at < 0) return seed
    }
    return pool.lastOrNull()?.first
}

/**
 * Candidates worth playing: downloadable single tracks that are not on the phone yet, were not
 * offered lately and are not disliked according to [memory].
 */
internal fun freshPicks(
    rows: List<MusicPage>, onPhone: Set<String>, library: List<SongId> = emptyList(),
    memory: RadioMemory = RadioMemory(), now: Long = System.currentTimeMillis(),
): List<MusicPage> {
    val recent = memory.recent(now)
    val pages = recent.map { it.page }.toSet()
    val known = (library + recent.map { it.song }).toMutableList()
    return rows.filter {
        val fresh = it.media && looksMusical(it.title) && !looksEpisode(it.title) && !looksChatter(it.title) &&
            versionHint(it.title) !in setOf("合集", "翻唱", "伴奏") &&
            it.identity !in pages && !disliked(it.title, it.identity, memory.dislikes) &&
            libraryKey(it.title).let { key -> key.isNotEmpty() && key !in onPhone } &&
            !sameSong(it.title, "", known)
        if (fresh) known += songIdOf(it.title, "")
        fresh
    }
}

/** The video pages in a search answer. */
internal fun radioPages(json: String): List<MusicPage> {
    val rows = JSONObject(json).getJSONArray("results")
    return (0 until rows.length()).mapNotNull { i ->
        rows.optJSONObject(i)?.let { mediaPage(it.optString("title"), it.optString("url")) }
    }.distinctBy { it.identity }.sortedBy { looksEpisode(it.title) }
}

/**
 * Up to [count] of [picks], in their order. While YouTube refuses this network only songs the other source has can
 * be heard, so they are looked up before they are queued: the listener would otherwise wait through the others.
 */
internal suspend fun playable(picks: List<MusicPage>, count: Int): List<MusicPage> {
    if (!SecondSource.refusing() && !SecondSource.unsure()) return picks.take(count)
    val found = mutableListOf<MusicPage>()
    for (some in picks.chunked(count)) {
        found += coroutineScope {
            some.map { p -> async(Dispatchers.IO) { p.takeIf { !isYouTube(p.link) || SecondSource.has(p.link, p.title) } } }.awaitAll().filterNotNull()
        }
        if (found.size >= count) break
    }
    Log.i("LiyueStream", "${found.size} of ${picks.size} picks can be played")
    picks.firstOrNull { isYouTube(it.link) }?.let { StreamResolver.tryAgain(it.link) }
    // With nothing found it is left to YouTube, which may have changed its mind.
    return found.take(count).ifEmpty { picks.take(count) }
}

/** The radio's own songs still to come after position [index] of the queue. */
internal fun radioLeft(queue: List<String>, index: Int, radio: Set<String>): Int =
    queue.drop(index + 1).count { it in radio }

/** Keyless search used while the radio runs without a screen. It never touches the saved API key. */
private object RadioSearch {
    private const val MAX_BYTES = 2_000_000L
    private class Refused(val code: Int) : IOException("HTTP $code")

    private val client by lazy {
        Http.base.newBuilder().followRedirects(false).followSslRedirects(false)
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)).callTimeout(18, TimeUnit.SECONDS).build()
    }

    /** One retry after a connection problem or a server error; a refused request is not repeated. */
    suspend fun pages(seed: String): List<MusicPage> {
        val answer = try {
            ask(seed)
        } catch (e: IOException) {
            if (e is Refused && e.code < 500) throw e
            delay(1_500)
            ask(seed)
        }
        return radioPages(answer)
    }

    private suspend fun ask(seed: String): String = suspendCancellableCoroutine { cont ->
        val body = JSONObject().put("query", "$seed ${radioSites()}").put("max_results", 20)
            .put("snippet_max_length", 200).put("disable_cards", true).put("mode", "realtime")
            .put("objective", LISTEN_OBJECTIVE)
        val call = client.newCall(Request.Builder().url("https://api.keenable.ai/v1/search/public")
            .header("X-Keenable-Title", "Liyue Music")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) = cont.resumeWith(runCatching {
                response.use { r ->
                    if (!r.isSuccessful) throw Refused(r.code)
                    val source = r.body?.source() ?: throw IOException("empty answer")
                    if (source.request(MAX_BYTES + 1)) throw IOException("answer too large")
                    source.readUtf8()
                }
            })
        })
    }
}

/** What the radio is playing. [singer] is null when the title names nobody this app knows. */
data class RadioNow(val title: String, val queued: Int, val singer: String?)

/**
 * "随便听听" as a radio: plays its picks straight from their pages, looks for more before they run
 * out, and saves them in the background. Lives outside the screen, so it keeps going when the user
 * leaves the page. Call it on the main thread.
 */
object ListenRadio {
    private const val TAG = "LiyueStream"
    private const val BATCH = 4
    private const val EMPTY_LIMIT = 3
    /** Batches in a row of which nothing could be played before the radio gives up. */
    private const val SILENT_LIMIT = 3
    private const val SAVE = "radio_save"

    /** What the radio is busy with or why it ended, for the UI; null when idle or simply playing. */
    val status = MutableStateFlow<String?>(null)

    private val _active = MutableStateFlow(false)
    /** True while the radio is starting or one of its songs is the current one. */
    val active: StateFlow<Boolean> = _active

    private val _working = MutableStateFlow(false)
    /** True while the listener is waiting for a search or a connection. */
    val working: StateFlow<Boolean> = _working

    private val _now = MutableStateFlow<RadioNow?>(null)
    /** The radio song in the player, or null. */
    val now: StateFlow<RadioNow?> = _now

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var session: Session? = null

    /** Changes whenever a search starts or the radio stops; an answer to an older one is ignored. */
    private var ticket = 0L

    /** The radio's songs in the player's queue, by media id. */
    private val mine = LinkedHashMap<String, MusicPage>()

    // Dislikes made while a batch is being fetched must already apply to that batch.
    private val newDislikes = mutableListOf<RadioDislike>()

    // The download the radio is waiting for, so that stopping the radio also stops it.
    private var waiting: Long? = null
    private var waitingPage: MusicPage? = null

    private class Session(val app: Context, val quality: String) {
        val saves = Channel<MusicPage>(Channel.UNLIMITED)
        val extending = MutableStateFlow(true)
        var extension: Job? = null
        var silent = 0
        var seen = false
        var heard = false
        /** The listener cancelled a download: keep playing, save nothing more. */
        var savesCancelled = false
        /** Move on from this song as soon as there is another one. */
        var skipFrom: String? = null
    }

    // ------------------------------------------------------------------ starting

    /**
     * Picks a search phrase from the library and the listening history, then calls [search] with it
     * and a ticket; hand the results back with [offer].
     */
    fun open(ctx: Context, library: List<LocalTrack>, search: (seed: String, ticket: Long) -> Unit) {
        val app = ctx.applicationContext
        prepare(tr("正在为你找歌", "Finding songs for you"))
        val mineNow = ticket
        job = scope.launch {
            val seed = chooseSeed(app, library)
            status.value = tr("正在为你找歌 · $seed", "Finding songs for you · $seed")
            search(seed, mineNow)
            giveUpLater()
        }
    }

    /** Announces a search made elsewhere. Returns the ticket for [offer]. */
    fun searching(seed: String): Long {
        prepare(tr("正在为你找歌 · $seed", "Finding songs for you · $seed"))
        job = scope.launch { giveUpLater() }
        return ticket
    }

    private fun prepare(text: String) {
        watchScreen()
        ticket++
        endWork()
        status.value = text
        _working.value = true
        _active.value = true
    }

    // The screen that owns the search may be gone, and then no answer ever comes.
    private suspend fun giveUpLater() {
        delay(45_000)
        stop()
        say(tr("这次没连上，再点一次试试", "Couldn't connect this time. Tap again to retry"))
    }

    /**
     * The answer to a search. Filters it off the main thread and plays what is new; when everything
     * was heard before, one more search is made. [onNone] is called if there is nothing to play.
     */
    internal fun offer(
        ticket: Long, ctx: Context, rows: List<MusicPage>, onPhone: Set<String>, library: List<LocalTrack>,
        quality: String, onNone: () -> Unit,
    ) {
        if (ticket != this.ticket) return
        val app = ctx.applicationContext
        begin(app, quality, onNone) {
            val picks = withContext(Dispatchers.IO) { choose(rows, onPhone, LibraryWork.songs(library), RadioStore.load(app)) }
            if (picks.isEmpty() && rows.isNotEmpty()) nextBatch(app) else picks
        }
    }

    /** Plays [picks] now and keeps the radio going after them. */
    fun start(ctx: Context, picks: List<MusicPage>, quality: String) {
        if (picks.isEmpty()) return
        begin(ctx.applicationContext, quality, {}) { picks }
    }

    private fun begin(app: Context, quality: String, onNone: () -> Unit, find: suspend () -> List<MusicPage>) {
        watchScreen()
        ticket++
        endWork()
        val s = Session(app, quality)
        session = s
        _working.value = true
        _active.value = true
        job = scope.launch {
            val picks = find()
            if (picks.isEmpty()) {
                stop()
                onNone()
                return@launch
            }
            Log.i(TAG, "radio starts with ${picks.size} picks: ${picks.first().link}")
            status.value = tr("正在连接 · ", "Connecting · ") + picks.first().title.take(28)
            mine.clear()
            play(s, picks, first = true)
            launch { saveAll(s) }
            val slow = launch {
                delay(60_000)
                if (!s.heard) {
                    status.value = tr("这次没连上，再点一次试试", "Couldn't connect this time. Tap again to retry")
                    _working.value = false
                }
            }
            combine(PlayerConnection.state, s.extending) { p, more -> view(p, more) }
                .distinctUntilChanged().first { step(this, s, it) }
            // The radio is over. What it offered so far is still saved, unless it is stopped.
            slow.cancel()
            s.extension?.cancel()
            s.saves.close()
            if (s.extending.value) status.value = null   // otherwise it says why the radio ended
            leave()
        }
    }

    // ------------------------------------------------------------------ playing

    private data class View(
        val queue: List<String>, val index: Int, val title: String, val playing: Boolean,
        val ended: Boolean, val sleeping: Boolean, val extending: Boolean,
    ) {
        val id: String? get() = queue.getOrNull(index)
    }

    private fun view(p: PlayerState, extending: Boolean) = View(
        p.queue.map { it.mediaId }, p.index, p.current?.title.orEmpty(), p.isPlaying,
        ended = !p.isPlaying && !p.buffering && p.index == p.queue.lastIndex &&
            p.durationMs > 0 && p.positionMs >= p.durationMs - 1_000,
        sleeping = PlayerConnection.sleepAt.value != null,
        extending = extending,
    )

    private var sleepWasSet = false

    /** Follows the player. True when the radio is over. */
    private fun step(on: CoroutineScope, s: Session, v: View): Boolean {
        val stopsHere = sleepWasSet || v.sleeping
        sleepWasSet = v.sleeping
        val current = v.id?.takeIf { it in mine }
        if (current != null) s.seen = true
        if (!s.seen) return false   // the player has not taken the new queue yet
        if (v.queue.none { it in mine }) return true   // the listener chose something else
        _active.value = current != null
        if (current == null) {   // a song the listener put in between
            _now.value = null
            return false
        }
        if (v.playing) {
            s.silent = 0
            if (!s.heard) {
                s.heard = true
                status.value = null
                _working.value = false
            }
        }
        val left = radioLeft(v.queue, v.index, mine.keys)
        _now.value = RadioNow(v.title, left, singerOf(v.title, ""))
        if (v.ended && !v.extending) return true
        // Ran dry before more arrived: carry on by itself, unless the sleep timer ended the music.
        if (v.ended && !stopsHere) s.skipFrom = current
        if (left < 2 && v.extending && s.extension?.isActive != true) s.extension = on.launch { extend(s) }
        return false
    }

    /** Adds batches until enough songs are waiting, or ends the radio's search for more. */
    private suspend fun extend(s: Session) {
        var empty = 0
        while (true) {
            val before = PlayerConnection.state.value
            if (radioLeft(before.queue.map { it.mediaId }, before.index, mine.keys) >= 2) break
            if (s.silent >= SILENT_LIMIT) return finish(s, tr("连续几首都放不出来，先停在这里", "Several songs in a row wouldn't play, so Radio has stopped"))
            val picks = nextBatch(s.app).filterNot { disliked(it.title, it.identity, newDislikes) }
            if (picks.isEmpty()) {
                if (++empty >= EMPTY_LIMIT) return finish(s, if (s.heard) tr("暂时没有更多新歌了", "No more new songs for now") else tr("这次没连上，再点一次试试", "Couldn't connect this time. Tap again to retry"))
                continue
            }
            empty = 0
            // The queue may have been replaced while searching.
            if (PlayerConnection.state.value.queue.none { it.mediaId in mine }) return
            play(s, picks, first = false)
            val added = streamMediaId(picks.first().link)
            withTimeoutOrNull(10_000) { PlayerConnection.state.first { p -> p.queue.any { it.mediaId == added } } } ?: break
            if (s.skipFrom != null) {
                if (PlayerConnection.state.value.current?.mediaId == s.skipFrom) {
                    PlayerConnection.next()
                    PlayerConnection.play()
                }
                s.skipFrom = null
                status.value = null
                _working.value = false
            }
        }
    }

    private fun finish(s: Session, text: String) {
        s.extending.value = false
        _working.value = false
        say(text)
    }

    private fun play(s: Session, picks: List<MusicPage>, first: Boolean) {
        picks.forEach { mine[streamMediaId(it.link)] = it }
        val items = picks.map { StreamItem(it.title.take(120), "", it.link) }
        if (first) PlayerConnection.playStreams(s.app, items) else PlayerConnection.addStreams(s.app, items)
        s.silent++
        picks.forEach { s.saves.trySend(it) }
        val app = s.app
        scope.launch(Dispatchers.IO) { RadioStore.update(app) { it.withOffers(picks, System.currentTimeMillis()) } }
    }

    /** A radio song now comes from another page, see [SecondSource]; it stays the radio's. */
    internal fun moved(from: String, to: String) { mine[from]?.let { mine[to] = it } }

    /** Skips to the next song; when there is none yet, waits for it in silence. */
    fun next() {
        val hasNext = PlayerConnection.state.value.let { it.index < it.queue.lastIndex }
        if (hasNext || session?.extending?.value == true) skip(hasNext)
    }

    private fun skip(hasNext: Boolean) {
        if (hasNext) {
            PlayerConnection.next()
            return
        }
        val s = session
        PlayerConnection.pause()
        if (s == null || !s.extending.value) return
        s.skipFrom = PlayerConnection.state.value.current?.mediaId
        status.value = tr("正在找下一首…", "Finding the next song…")
        _working.value = true
    }

    // ------------------------------------------------------------------ dislikes

    /**
     * Never offers this song, or anything by its singer, again; drops matching songs from the queue
     * and moves on. False when the current song is not the radio's, or its singer is not recognised.
     */
    fun dislikeCurrent(scope: DislikeScope): Boolean {
        val p = PlayerConnection.state.value
        val page = p.current?.let { mine[it.mediaId] } ?: return false
        val at = System.currentTimeMillis()
        val dislike = when (scope) {
            DislikeScope.SONG -> RadioDislike(scope, page.title, page.identity, at)
            DislikeScope.SINGER -> RadioDislike(scope, singerOf(page.title, "") ?: return false, at = at)
        }
        newDislikes += dislike
        this.scope.launch(Dispatchers.IO) { RadioStore.update(App.instance) { it.withDislike(dislike) } }
        fun hit(m: MusicPage) = disliked(m.title, m.identity, listOf(dislike))
        if (waitingPage?.let(::hit) == true) cancelSave()
        val later = p.queue.drop(p.index + 1)
        val drop = later.filter { e -> mine[e.mediaId]?.let(::hit) == true }
        // From the back, so that the remaining positions stay right.
        drop.map { it.index }.sortedDescending().forEach { PlayerConnection.removeAt(it) }
        skip(later.size > drop.size)
        return true
    }

    /** Everything disliked so far, newest first. */
    suspend fun dislikes(): List<RadioDislike> =
        withContext(Dispatchers.IO) { RadioStore.load(App.instance) }.dislikes.asReversed().toList()

    /** Allows a disliked song or singer again. Returns what is left, newest first. */
    suspend fun undoDislike(dislike: RadioDislike): List<RadioDislike> {
        withContext(Dispatchers.Main) { newDislikes.removeAll { it.scope == dislike.scope && it.name == dislike.name } }
        withContext(Dispatchers.IO) { RadioStore.update(App.instance) { it.withoutDislike(dislike) } }
        return dislikes()
    }

    // ------------------------------------------------------------------ saving

    private fun filters(ctx: Context) = ctx.getSharedPreferences("discovery_filters", 0)

    /** Whether the radio's songs are also kept as files. */
    fun savesPicks(ctx: Context): Boolean = filters(ctx).getBoolean(SAVE, true)

    /** Applies to songs whose download has not been queued yet; turning it off also cancels the running one. */
    fun setSavesPicks(ctx: Context, on: Boolean) {
        filters(ctx).edit().putBoolean(SAVE, on).apply()
        if (on) session?.savesCancelled = false else cancelSave()
    }

    private fun cancelSave() {
        val id = waiting ?: return
        waiting = null   // tells saveAll that this was not the listener cancelling downloads
        waitingPage = null
        DownloadQueue.cancel(id)
    }

    private suspend fun saveAll(s: Session) {
        for (pick in s.saves) {
            val dislikes = newDislikes + withContext(Dispatchers.IO) { RadioStore.load(s.app) }.dislikes
            if (s.savesCancelled || !savesPicks(s.app) || disliked(pick.title, pick.identity, dislikes)) continue
            val id = DownloadQueue.enqueue(s.app, listOf(Track(pick.title.take(120), url = pick.link)), s.quality, null) ?: continue
            waiting = id
            waitingPage = pick
            val end = DownloadQueue.items.first { list -> list.firstOrNull { it.jobId == id }?.finished != false }
                .firstOrNull { it.jobId == id }?.state
            if (waiting == id) {
                waiting = null
                waitingPage = null
                if (end == DlState.CANCELLED || end == DlState.INTERRUPTED) s.savesCancelled = true
            }
        }
    }

    // ------------------------------------------------------------------ finding songs

    private suspend fun chooseSeed(app: Context, library: List<LocalTrack>): String = withContext(Dispatchers.IO) {
        val memory = RadioStore.load(app)
        val events = runCatching { PlayStats.load(app) }.getOrDefault(emptyList())
        val stars = app.getSharedPreferences("local_music", 0).getStringSet("stars", null).orEmpty()
        val seeds = weightedSeeds(
            library.map { it.title to it.artist }, events,
            library.filter { it.uri.toString() in stars }.map { it.title to it.artist }, memory.dislikes,
        )
        val seed = pickSeed(seeds, memory.seeds) ?: fallbackSeeds.first()
        RadioStore.update(app) { it.withSeed(seed) }
        seed
    }

    private suspend fun choose(rows: List<MusicPage>, onPhone: Set<String>, library: List<SongId>, memory: RadioMemory) =
        playable(freshPicks(rows, onPhone, library, memory).take(10).shuffled(), BATCH)

    /** New songs for the next phrase; empty when nothing was found or the search failed. */
    private suspend fun nextBatch(app: Context): List<MusicPage> = withContext(Dispatchers.IO) {
        val library = LocalLibrary.load(app)
        val seed = chooseSeed(app, library)
        val rows = try {
            RadioSearch.pages(seed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "radio search failed: ${e.message}")
            emptyList()
        }
        if (rows.isEmpty()) return@withContext emptyList()
        val onPhone = library.flatMap { libraryKeys(it.title, it.artist) + libraryKey(it.fileName) }.filter { it.isNotEmpty() }.toSet()
        choose(rows, onPhone, library.map { songIdOf(it.title, it.artist) }, RadioStore.load(app))
            .also { Log.i(TAG, "radio continues with ${it.size} of ${rows.size} results") }
    }

    // ------------------------------------------------------------------ stopping

    /** Stops looking for more, cancels the download in progress and pauses what the radio started. */
    fun stop() {
        ticket++
        // Right after starting, the player may not have reported the radio's queue yet.
        val connecting = session?.let { !it.seen && mine.isNotEmpty() } == true
        val playing = PlayerConnection.state.value.current?.mediaId in mine
        endWork()
        if (connecting || playing) PlayerConnection.pause()
        status.value = null
        leave()
    }

    private fun endWork() {
        job?.cancel()
        job = null
        session = null
        cancelSave()
    }

    private fun leave() {
        session = null
        mine.clear()
        newDislikes.clear()
        _now.value = null
        _working.value = false
        _active.value = false
        // With no screen open, only the radio was holding on to the player.
        if (heldPlayer && screens == 0) PlayerConnection.release()
        heldPlayer = false
    }

    /** Shows a short message that goes away by itself. */
    private fun say(text: String) {
        status.value = text
        scope.launch {
            delay(8_000)
            status.compareAndSet(text, null)
        }
    }

    // ------------------------------------------------------------------ without a screen

    // The app lets go of the player when its screen is left, and then nobody would notice that
    // the queue is running out. The radio connects again for as long as it runs.
    private var watching = false
    private var screens = 0
    private var heldPlayer = false

    private fun watchScreen() {
        if (watching) return
        watching = true
        screens = 1   // the radio is started from a screen
        App.instance.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { screens++ }
            override fun onActivityStopped(activity: Activity) {
                screens = (screens - 1).coerceAtLeast(0)
                if (screens == 0 && (session != null || _active.value)) {
                    heldPlayer = true
                    PlayerConnection.connect(App.instance)
                }
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
