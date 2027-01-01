package com.wshuai.liyue.player

import com.wshuai.liyue.tr
import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Names a song without relying on its file: title, artist and length still match after a reinstall
 * or media rescan. [mediaId] is only a hint, used when the file's tags were edited since.
 */
internal data class TrackRef(
    val title: String, val artist: String, val durationMs: Long = 0, val mediaId: Long = 0,
) {
    val nameKey: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        libraryKey(title).ifEmpty { title.trim() } + "|" + libraryKey(artist)
    }

    /** Full key: name plus length in seconds. */
    val key: String get() = "$nameKey|${(durationMs + 500) / 1000}"
}

internal fun LocalTrack.toRef() = TrackRef(title, artist, durationMs, id)

private const val SAME_SONG_MS = 10_000L
private const val SAME_FILE_MS = 1_000L

internal fun sameSong(a: TrackRef, b: TrackRef): Boolean = a.nameKey == b.nameKey &&
    (a.durationMs <= 0 || b.durationMs <= 0 || abs(a.durationMs - b.durationMs) <= SAME_SONG_MS)

/** Finds stored refs in the current library. Results are positions in the list it was built from. */
internal class RefIndex(private val refs: List<TrackRef>) {
    private val byName = refs.indices.groupBy { refs[it].nameKey }
    private val byId = refs.indices.filter { refs[it].mediaId > 0 }.associateBy { refs[it].mediaId }

    /** Every copy of the song, best match first: the very same file, then the closest length. */
    fun matches(ref: TrackRef): List<Int> {
        val named = byName[ref.nameKey].orEmpty().filter { sameSong(refs[it], ref) }
        if (named.isNotEmpty()) return named.sortedWith(
            compareBy({ ref.mediaId <= 0 || refs[it].mediaId != ref.mediaId }, { abs(refs[it].durationMs - ref.durationMs) }))
        // Ids are reused by other files after a rescan, so the length has to agree as well.
        val sameId = byId[ref.mediaId] ?: return emptyList()
        val ms = refs[sameId].durationMs
        return if (ms > 0 && ref.durationMs > 0 && abs(ms - ref.durationMs) <= SAME_FILE_MS) listOf(sameId) else emptyList()
    }

    fun find(ref: TrackRef): Int? = matches(ref).firstOrNull()
}

internal data class Playlist(val id: String, val name: String, val entries: List<TrackRef> = emptyList())

private const val MAX_NAME = 60

/** Trimmed, never blank, and with a number added when another playlist already has the name. */
internal fun freeName(lists: List<Playlist>, wanted: String, exceptId: String? = null): String {
    val base = wanted.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).ifEmpty { tr("新歌单", "New playlist") }
    val taken = lists.filter { it.id != exceptId }.map { it.name }.toSet()
    if (base !in taken) return base
    return generateSequence(2) { it + 1 }.map { "$base $it" }.first { it !in taken }
}

internal fun createPlaylist(lists: List<Playlist>, id: String, name: String): List<Playlist> =
    if (lists.any { it.id == id }) lists else lists + Playlist(id, freeName(lists, name))

internal fun renamePlaylist(lists: List<Playlist>, id: String, name: String): List<Playlist> =
    if (name.isBlank()) lists else lists.edit(id) { it.copy(name = freeName(lists, name, id)) }

internal fun deletePlaylist(lists: List<Playlist>, id: String): List<Playlist> = lists.filter { it.id != id }

/** A song is only in a playlist once. */
internal fun addToPlaylist(lists: List<Playlist>, id: String, ref: TrackRef): List<Playlist> =
    lists.edit(id) { p -> if (p.entries.any { sameSong(it, ref) }) p else p.copy(entries = p.entries + ref) }

/** [expected] guards against a second tap on a row that has already moved or gone. */
internal fun removeFromPlaylist(lists: List<Playlist>, id: String, index: Int, expected: TrackRef): List<Playlist> =
    lists.edit(id) { p ->
        if (p.entries.getOrNull(index) != expected) p else p.copy(entries = p.entries.filterIndexed { i, _ -> i != index })
    }

internal fun moveInPlaylist(lists: List<Playlist>, id: String, index: Int, delta: Int, expected: TrackRef): List<Playlist> =
    lists.edit(id) { p ->
        val to = queueMoveTarget(index, delta, p.entries.size)
        if (to == null || p.entries[index] != expected) p
        else p.copy(entries = p.entries.toMutableList().apply { add(to, removeAt(index)) })
    }

private fun List<Playlist>.edit(id: String, change: (Playlist) -> Playlist) = map { if (it.id == id) change(it) else it }

/** Adds [incoming] to [current]; playlists with the same id or name are joined, not duplicated. */
internal fun mergePlaylists(current: List<Playlist>, incoming: List<Playlist>): List<Playlist> =
    incoming.fold(current) { lists, p ->
        val target = lists.firstOrNull { it.id == p.id } ?: lists.firstOrNull { it.name == p.name }
        if (target == null) lists + p else p.entries.fold(lists) { l, ref -> addToPlaylist(l, target.id, ref) }
    }

internal fun refToJson(ref: TrackRef): JSONArray =
    JSONArray().put(ref.title).put(ref.artist).put(ref.durationMs).put(ref.mediaId)

internal fun refFromJson(json: JSONArray?): TrackRef? {
    if (json == null) return null
    val title = (json.opt(0) as? String)?.takeIf { it.isNotBlank() } ?: return null
    return TrackRef(title, (json.opt(1) as? String).orEmpty(), json.optLong(2).coerceAtLeast(0), json.optLong(3).coerceAtLeast(0))
}

internal fun playlistsToJson(lists: List<Playlist>) = JSONArray().apply {
    lists.forEach { p ->
        put(JSONObject().put("id", p.id).put("name", p.name)
            .put("tracks", JSONArray().apply { p.entries.forEach { put(refToJson(it)) } }))
    }
}

/** Damaged entries are left out; the rest is kept. */
internal fun playlistsFromJson(json: JSONArray?): List<Playlist> {
    if (json == null) return emptyList()
    return (0 until json.length()).mapNotNull { i ->
        val o = json.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id").ifBlank { return@mapNotNull null }
        val tracks = o.optJSONArray("tracks") ?: JSONArray()
        Playlist(id, o.optString("name").ifBlank { tr("新歌单", "New playlist") },
            (0 until tracks.length()).mapNotNull { refFromJson(tracks.optJSONArray(it)) })
    }.distinctBy { it.id }
}

/** The user's own playlists, in one small JSON file. */
internal object PlaylistStore {
    private val writer = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow<List<Playlist>>(emptyList())
    val state: StateFlow<List<Playlist>> = _state
    private var loaded = false

    /** Reads the file once. Call off the main thread before showing [state]. */
    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        val file = file(ctx)
        val raw = try {
            String(file.readFully(), Charsets.UTF_8)
        } catch (e: java.io.FileNotFoundException) {
            "[]"
        }
        _state.value = try {
            playlistsFromJson(JSONArray(raw))
        } catch (e: org.json.JSONException) {
            // Keep the unreadable file instead of overwriting it with the next change.
            file.baseFile.renameTo(File(ctx.filesDir, "playlists.damaged.json"))
            emptyList()
        }
        loaded = true
    }

    @Synchronized
    fun update(ctx: Context, change: (List<Playlist>) -> List<Playlist>) {
        load(ctx)
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        val file = file(ctx)
        writer.execute {
            val bytes = playlistsToJson(next).toString().toByteArray()
            runCatching {
                val out = file.startWrite()
                try {
                    out.write(bytes)
                    file.finishWrite(out)
                } catch (e: java.io.IOException) {
                    file.failWrite(out)
                    throw e
                }
            }.onFailure { android.util.Log.w("Playlists", "Could not save playlists", it) }
        }
    }

    private fun file(ctx: Context) = AtomicFile(File(ctx.applicationContext.filesDir, "playlists.json"))
}
