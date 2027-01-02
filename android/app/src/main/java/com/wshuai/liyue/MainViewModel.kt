package com.wshuai.liyue

import android.app.Application
import android.content.Context
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.content.ContentUris
import android.net.Uri
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.libraryKey
import com.wshuai.liyue.player.libraryKeys
import kotlinx.coroutines.withContext

data class SearchUi(
    val loading: Boolean = false,
    val result: SearchResult? = null,
    val error: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val query = MutableStateFlow("")

    private val _search = MutableStateFlow(SearchUi())
    val search: StateFlow<SearchUi> = _search

    private val _selected = MutableStateFlow<Set<Long>>(emptySet())
    val selected: StateFlow<Set<Long>> = _selected

    private val _quality = MutableStateFlow(prefs.getString("quality", DEFAULT_QUALITY) ?: DEFAULT_QUALITY)
    val quality: StateFlow<String> = _quality

    /** Downloads from the search results keep the picture (MP4) while this is on. */
    val video = MutableStateFlow(false)

    private val _subfolder = MutableStateFlow(prefs.getBoolean("subfolder", true))
    val subfolder: StateFlow<Boolean> = _subfolder

    private val _history = MutableStateFlow(decodeHistory(prefs.getString("search_history", null)))
    /** Recent searches, newest first. */
    val history: StateFlow<List<String>> = _history

    val prepStatus: StateFlow<String?> = App.instance.prepStatus

    private var searchJob: Job? = null

    // ------------------------------------------------------------------ offline library
    private val _library = MutableStateFlow<List<LocalTrack>?>(null)   // null = not loaded yet
    val library: StateFlow<List<LocalTrack>?> = _library
    private var libraryJob: Job? = null

    /** Filename keys of everything on the phone, to badge search results as downloaded. */
    private val _downloaded = MutableStateFlow<Set<String>>(emptySet())
    val downloaded: StateFlow<Set<String>> = _downloaded

    init {
        // Re-scan whenever another download finishes, so new songs show up as playable.
        viewModelScope.launch {
            DownloadQueue.items
                .map { list -> list.count { it.succeeded } }
                .distinctUntilChanged()
                .collect { refreshLibrary() }
        }
    }

    fun refreshLibrary() {
        libraryJob?.cancel()
        libraryJob = viewModelScope.launch { setLibrary(LocalLibrary.load(getApplication())) }
    }

    /** Most scans find nothing new; the library then stays the same object, and nothing is worked out again. */
    private suspend fun setLibrary(list: List<LocalTrack>) {
        if (withContext(Dispatchers.Default) { list == _library.value }) return
        _library.value = list
        // The file name is the video title a search result is compared with; the title tag may
        // have been cleaned to just the song name.
        _downloaded.value = withContext(Dispatchers.Default) {
            list.flatMap { libraryKeys(it.title, it.artist) + libraryKey(it.fileName) }.filter { it.isNotEmpty() }.toSet()
        }
    }

    fun play(tracks: List<LocalTrack>, start: Int = 0, shuffle: Boolean = false) =
        PlayerConnection.play(getApplication(), tracks, start, shuffle)

    /** Play a just-finished download in-app, with the rest of the library queued after it. */
    fun playDownloaded(uri: Uri, onMissing: () -> Unit) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val all = LocalLibrary.load(app).also { setLibrary(it) }
            val id = runCatching { ContentUris.parseId(uri) }.getOrNull()
            val start = if (id == null) -1 else all.indexOfFirst { it.id == id }
            if (start >= 0) {
                play(all, start)
                return@launch
            }
            // The download was just saved, so the media scan may not have caught up yet.
            val fresh = id?.let { LocalLibrary.find(app, it) }
            if (fresh != null) play(all + fresh, all.size) else onMissing()
        }
    }

    /** Play the library copy of a search result (the "downloaded" badge was tapped). */
    fun playDownloadedTrack(track: Track) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val cached = _library.value
            val quick = cached?.let { savedAt(it, track) } ?: -1
            if (cached != null && quick >= 0) {
                play(cached, quick)
                return@launch
            }
            val all = LocalLibrary.load(app).also { setLibrary(it) }
            val start = savedAt(all, track)
            if (start >= 0) play(all, start)
            else Toast.makeText(app, tr("还没下载，先下载再播放", "Not downloaded yet, download it first"), Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun savedAt(list: List<LocalTrack>, track: Track): Int = withContext(Dispatchers.Default) {
        val key = libraryKey(track.fileName)
        list.indexOfFirst { key == libraryKey(it.fileName) || key in libraryKeys(it.title, it.artist) }
    }

    /** The library's copy of a search result that is marked as saved. */
    suspend fun saved(track: Track): LocalTrack? = _library.value?.let { all -> all.getOrNull(savedAt(all, track)) }

    private val recent = android.util.LruCache<String, Pair<Long, SearchResult>>(10)
    private var activeQuery = ""

    fun editQuery(text: String) {
        SoundCloud.prepare()
        query.value = text
        if (text.trim() != activeQuery) {
            searchJob?.cancel()
            activeQuery = ""
            _selected.value = emptySet()
            _search.value = SearchUi()
        }
    }

    /** Shows the songs of a list behind a link on the search page, from any page. */
    fun openList(link: String, name: String) { shared.value++; runSearch(link, name) }

    /** [shown] is what the search box says meanwhile. */
    fun runSearch(text: String = query.value, shown: String = text.trim()) {
        val q = text.trim()
        if (q.isEmpty()) return
        if (q == activeQuery && _search.value.loading) return
        query.value = shown
        activeQuery = q
        searchJob?.cancel()
        _selected.value = emptySet()
        val plain = !q.contains("://") && !q.contains("spotify:", true)
        if (plain) setHistory(addHistory(_history.value, q))
        val cached = if (plain) recent.get(q) else null
        if (cached != null && android.os.SystemClock.elapsedRealtime() - cached.first < 300_000) {
            _search.value = SearchUi(result = cached.second)
            return
        }
        searchJob = viewModelScope.launch {
            _search.value = SearchUi(loading = true)
            try {
                val began = android.os.SystemClock.elapsedRealtime()
                fun show(r: SearchResult) {
                    android.util.Log.i("Liyue", "${r.tracks.size} results in ${android.os.SystemClock.elapsedRealtime() - began} ms")
                    if (plain && r.collection == null && r.tracks.size in 1..80)
                        recent.put(q, android.os.SystemClock.elapsedRealtime() to r)
                    _search.value = SearchUi(result = r)
                }
                if (!plain) show(withContext(Dispatchers.IO) { Sources.resolve(q) })
                else Sources.everywhere(q).collect { r ->
                    val first = _search.value.result == null
                    show(r)
                    if (first) prepare(r.tracks)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = YouTubeCookies.friendlyError(e)
                _search.value = _search.value.copy(loading = false, error = msg.take(200))
            }
        }
    }

    private var preparing: Job? = null

    /** While YouTube refuses or has not answered yet, finds the first results elsewhere ahead of time, so that they start at a tap. */
    private fun prepare(found: List<Track>) {
        preparing?.cancel()
        if (!SecondSource.refusing() && !SecondSource.unsure() && found.none { isNamed(it.url.orEmpty()) }) return
        preparing = viewModelScope.launch(Dispatchers.IO) {
            for (t in found.filter { it.source != Source.ARCHIVE && it.url != null }.take(2)) {
                ensureActive()
                SecondSource.note(t)
                runCatching { com.wshuai.liyue.player.StreamResolver.run { (instead(t.url!!) ?: t.url.takeIf(SecondSource::owns))?.let(::resolve) } }
            }
        }
    }

    fun forgetSearch(text: String) = setHistory(removeHistory(_history.value, text))
    fun clearHistory() = setHistory(emptyList())

    /** Bumped when text arrives from another app's share sheet. */
    val shared = MutableStateFlow(0)

    /** Bumped after a backup is restored, so screens re-read what they keep in memory. */
    val restoreTick = MutableStateFlow(0)
    fun reloadAfterRestore() {
        _history.value = decodeHistory(prefs.getString("search_history", null))
        // A restored backup can carry settings too.
        _quality.value = prefs.getString("quality", DEFAULT_QUALITY) ?: DEFAULT_QUALITY
        _subfolder.value = prefs.getBoolean("subfolder", true)
        restoreTick.value++
        refreshLibrary()
    }

    private fun setHistory(list: List<String>) {
        if (list == _history.value) return
        _history.value = list
        prefs.edit().putString("search_history", encodeHistory(list)).apply()
    }

    fun toggle(id: Long) {
        _selected.value = _selected.value.let { if (id in it) it - id else it + id }
    }

    fun unselect() { _selected.value = emptySet() }

    /** Selects all of [shown], the results that a filter leaves; or none when they all are. */
    fun toggleAll(shown: List<Track> = _search.value.result?.tracks.orEmpty()) {
        val all = shown.map { it.id }.toSet()
        _selected.value = if (_selected.value.containsAll(all)) emptySet() else all
    }

    private fun currentSubfolder(): String? {
        val c = _search.value.result?.collection
        return if (c != null && _subfolder.value) safeFileName(c) else null
    }

    /** Saves [tracks], with their [picture] where the site has one. */
    fun download(tracks: List<Track>, picture: Boolean = video.value) {
        val (films, songs) = tracks.partition { picture && !SoundCloud.owns(it.url.orEmpty()) }
        DownloadQueue.enqueue(getApplication(), films, videoQuality(getApplication()), currentSubfolder())
        DownloadQueue.enqueue(getApplication(), songs, _quality.value, currentSubfolder())
    }

    fun downloadSelected() {
        val sel = _selected.value
        val tracks = _search.value.result?.tracks?.filter { it.id in sel }.orEmpty()
        download(tracks)
        _selected.value = emptySet()
    }

    fun retry(item: DownloadItem) = DownloadQueue.retry(getApplication(), item, _quality.value)
    fun cancel(item: DownloadItem) = DownloadQueue.cancel(item.jobId)
    fun clearFinished() = DownloadQueue.clearFinished()
    fun cancelAll() = DownloadQueue.cancelAll()

    fun setQuality(q: String) {
        _quality.value = q
        prefs.edit().putString("quality", q).apply()
    }

    fun setSubfolder(on: Boolean) {
        _subfolder.value = on
        prefs.edit().putBoolean("subfolder", on).apply()
    }
}

/** Used until the user picks another, see [ORIGINAL]. */
internal const val DEFAULT_QUALITY = ORIGINAL

/** Rough size of [songs] downloads at [quality] kbps, assuming four-minute songs. */
internal fun estimateMb(songs: Int, quality: String): Int =
    (songs * 240L * (quality.toIntOrNull() ?: if (quality == SMALL) 96 else 128) / 8 / 1000).toInt()
