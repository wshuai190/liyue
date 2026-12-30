package com.wshuai.liyue

import android.content.Context
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayEvent
import com.wshuai.liyue.player.PlayStats
import com.wshuai.liyue.player.Playlist
import com.wshuai.liyue.player.PlaylistStore
import com.wshuai.liyue.player.RefIndex
import com.wshuai.liyue.player.TrackRef
import com.wshuai.liyue.player.eventFromJson
import com.wshuai.liyue.player.eventToJson
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.mergeEvents
import com.wshuai.liyue.player.mergePlaylists
import com.wshuai.liyue.player.playlistsFromJson
import com.wshuai.liyue.player.playlistsToJson
import com.wshuai.liyue.player.refFromJson
import com.wshuai.liyue.player.refToJson
import com.wshuai.liyue.player.toRef
import org.json.JSONArray
import org.json.JSONObject

// One JSON file with what the listener made. Every section is named here, so sign-ins and API keys
// kept in other preferences can never end up in it.

internal data class BackupData(
    val favourites: List<TrackRef> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val events: List<PlayEvent> = emptyList(),
    val history: List<String> = emptyList(),
)

private const val FORMAT = "musicdownloader-backup"
private const val VERSION = 1

internal fun encodeBackup(data: BackupData, createdAt: Long): String = JSONObject()
    .put("format", FORMAT).put("version", VERSION).put("createdAt", createdAt)
    .put("favourites", JSONArray().apply { data.favourites.forEach { put(refToJson(it)) } })
    .put("playlists", playlistsToJson(data.playlists))
    .put("plays", JSONArray().apply { data.events.forEach { put(eventToJson(it)) } })
    .put("searchHistory", JSONArray(data.history))
    .toString()

/** Throws when [raw] is not a backup made by this app, or comes from a newer version of it. */
internal fun decodeBackup(raw: String): BackupData {
    val o = JSONObject(raw.removePrefix("\uFEFF"))
    require(o.optString("format") == FORMAT) { "not a backup" }
    require(o.optInt("version") in 1..VERSION) { "unknown version" }
    fun <T : Any> rows(name: String, read: (JSONArray?) -> T?): List<T> {
        val a = o.optJSONArray(name) ?: return emptyList()
        return (0 until a.length()).mapNotNull { read(a.optJSONArray(it)) }
    }
    return BackupData(
        favourites = rows("favourites", ::refFromJson),
        playlists = playlistsFromJson(o.optJSONArray("playlists")),
        events = rows("plays", ::eventFromJson),
        history = decodeHistory(o.optJSONArray("searchHistory")?.toString()),
    )
}

/** This phone's searches stay in front. */
internal fun mergeHistory(current: List<String>, incoming: List<String>): List<String> =
    (current + incoming).distinctBy { localSearchKey(it).trim() }.take(MAX_HISTORY)

/** Favourites of a backup that exist in [library], as positions in it. */
internal fun matchFavourites(favourites: List<TrackRef>, library: List<TrackRef>): List<Int> {
    val index = RefIndex(library)
    return favourites.mapNotNull(index::find).distinct()
}

private fun Context.localPrefs() = getSharedPreferences("local_music", Context.MODE_PRIVATE)
private fun Context.searchPrefs() = getSharedPreferences("settings", Context.MODE_PRIVATE)
private fun Context.stars() = localPrefs().getStringSet("stars", null).orEmpty().toSet()

/** Everything to save. Reads files, so call it off the main thread. */
internal fun collectBackup(ctx: Context, library: List<LocalTrack>): BackupData {
    PlaylistStore.load(ctx)
    val stars = ctx.stars()
    return BackupData(
        favourites = library.filter { it.uri.toString() in stars }.map { it.toRef() },
        playlists = PlaylistStore.state.value,
        events = PlayStats.load(ctx),
        history = decodeHistory(ctx.searchPrefs().getString("search_history", null)),
    )
}

/** Adds [data] to what is on the phone, or puts it in place of it when [replace] is set. Off the main thread. */
internal fun restoreBackup(ctx: Context, data: BackupData, library: List<LocalTrack>, replace: Boolean) {
    PlayStats.edit(ctx) { mergeEvents(if (replace) emptyList() else it, data.events) }
    PlaylistStore.update(ctx) { mergePlaylists(if (replace) emptyList() else it, data.playlists) }
    val found = matchFavourites(data.favourites, library.map { it.toRef() }).map { library[it].uri.toString() }.toSet()
    ctx.localPrefs().edit().putStringSet("stars", if (replace) found else ctx.stars() + found).commit()
    val prefs = ctx.searchPrefs()
    val searches = if (replace) emptyList() else decodeHistory(prefs.getString("search_history", null))
    prefs.edit().putString("search_history", encodeHistory(mergeHistory(searches, data.history))).commit()
}
