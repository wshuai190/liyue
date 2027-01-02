package com.wshuai.liyue.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.player.Favourites
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.rankMix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

// What the pages suggest from the library itself.

/** The media id of the song in the player; unlike the whole player state it does not change twice a second. */
@Composable
internal fun rememberPlayingId(): String? {
    val player = PlayerConnection.state.collectAsStateWithLifecycle()
    val id by remember { derivedStateOf { player.value.current?.mediaId } }
    return id
}

/** Ids of the songs played last, newest first. Read again with every new song. */
@Composable
private fun rememberRecentIds(library: List<LocalTrack>): List<Long> {
    val ctx = LocalContext.current
    val playing = rememberPlayingId()
    return remember(playing, library) {
        ctx.getSharedPreferences("local_music", 0).getString("recent", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    }
}

/** The songs played last that are still on the phone, newest first. */
@Composable
internal fun rememberRecent(library: List<LocalTrack>): List<LocalTrack> {
    val ids = rememberRecentIds(library)
    return remember(library, ids) {
        if (ids.isEmpty()) return@remember emptyList()
        val byId = library.associateBy { it.id }
        ids.mapNotNull { byId[it] }
    }
}

private var lastMix: Pair<List<Any?>, List<LocalTrack>>? = null

/** Thirty songs by what was heard and liked lately; empty while nothing is known about either. */
@Composable
internal fun rememberMix(library: List<LocalTrack>): List<LocalTrack> {
    val recent = rememberRecentIds(library)
    val stars by Favourites.stars(LocalContext.current).collectAsState()
    val from = remember(library, recent, stars) { listOf(library, recent, stars) }
    fun ready() = lastMix?.takeIf { (key, _) -> key[0] === library && key[1] == recent && key[2] == stars }?.second
    val mix by produceState(ready().orEmpty(), from) {
        ready()?.let { value = it; return@produceState }
        value = if (library.size < 2 || recent.isEmpty() && stars.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
            val byId = library.associateBy { it.id }
            val liked = library.filter { it.uri.toString() in stars }.map { it.id }.toSet()
            rankMix(byId.keys.toList(), library.associate { it.id to localSearchKey(it.artist) }, liked, recent).take(30).mapNotNull { byId[it] }
        }
        lastMix = from to value
    }
    return mix
}
