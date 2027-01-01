package com.wshuai.liyue.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wshuai.liyue.DiscoveryLinks
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.SongRole
import com.wshuai.liyue.player.WorkSong
import com.wshuai.liyue.player.WorkTrack
import com.wshuai.liyue.player.groupWorks
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.missingSongs
import com.wshuai.liyue.player.songsOfWork
import com.wshuai.liyue.player.workLength
import com.wshuai.liyue.player.workSearch
import com.wshuai.liyue.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A show with its files; [tracks] and [roles] run in parallel, ordered by role. */
private class WorkShelf(
    val name: String, val tracks: List<LocalTrack>, val roles: List<SongRole>, val durationMs: Long, val songs: List<String>,
) {
    val detail: String get() = listOf(songsText(tracks.size), workLength(durationMs)).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** One page per show in the library. Fills the screen; back leaves an open show first. */
@Composable
fun WorksScreen(library: List<LocalTrack>, onPlay: (List<LocalTrack>, Int) -> Unit, onSearch: (String) -> Unit, onClose: () -> Unit) {
    var open by rememberSaveable { mutableStateOf("") }
    val shelves by produceState<List<WorkShelf>?>(null, library) {
        value = withContext(Dispatchers.Default) {
            groupWorks(library.map { WorkTrack(it.title, it.artist, it.album, it.folder, it.fileName, it.durationMs) }).map { g ->
                WorkShelf(g.name, g.members.map { library[it.index] }, g.members.map { it.role }, g.durationMs, g.songs)
            }
        }
    }
    val current = shelves?.firstOrNull { it.name == open }

    Dialog(
        onDismissRequest = { if (current != null) open = "" else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
                if (current != null) key(current.name) {
                    WorkDetail(current, { open = "" }, onPlay) { onSearch(it); onClose() }
                } else WorksOverview(shelves, onClose) { open = it }
            }
        }
    }
}

@Composable
private fun WorksOverview(shelves: List<WorkShelf>?, onClose: () -> Unit, onOpen: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("关闭", "Close")) }
        Text(tr("作品", "Works"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
    }
    when {
        shelves == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
        shelves.isEmpty() -> Text(tr("曲库里还没有认得出作品的歌。标题、专辑或文件夹里有剧名的歌会自动归到这里。", "No songs from a recognised show yet. Songs with a show's name in the title, album or folder are grouped here automatically."),
            color = Muted, modifier = Modifier.padding(vertical = 24.dp))
        else -> LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            gridItems(shelves, key = { it.name }) { shelf ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable { onOpen(shelf.name) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                        TrackArt(shelf.tracks.first().uri, null, 24.dp, maxPx = 384, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                        Text(shelf.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(shelf.detail, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkDetail(shelf: WorkShelf, onBack: () -> Unit, onPlay: (List<LocalTrack>, Int) -> Unit, onSearch: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    // What the catalogue lists for this show; null until it was asked.
    var listed by remember { mutableStateOf<List<WorkSong>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // Worked out from the library each time, so a song downloaded meanwhile leaves the list.
    val missing = remember(listed, shelf) {
        listed?.let { songs ->
            val titles = shelf.tracks.flatMap { listOf(it.title, it.fileName) }.map { localSearchKey(it).replace(shelf.name, " ") }
            val wanted = missingSongs(shelf.songs, songs.map { it.title }, titles)
            wanted.mapNotNull { title -> songs.firstOrNull { it.title == title } }
        }
    }
    fun look() {
        if (loading) return
        loading = true
        failed = false
        scope.launch {
            val found = catalogueOf(shelf.name)
            if (found != null) listed = found else failed = true
            loading = false
        }
    }

    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back")) }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(shelf.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shelf.detail, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { onPlay(shelf.tracks, 0) }) {
            Icon(Icons.Filled.PlayArrow, null)
            Spacer(Modifier.width(6.dp))
            Text(tr("全部播放", "Play all"))
        }
        FilledTonalButton(onClick = { onPlay(shelf.tracks.shuffled(), 0) }) {
            Icon(Icons.Filled.Shuffle, null)
            Spacer(Modifier.width(6.dp))
            Text(tr("随机播放", "Shuffle"))
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        SongRole.entries.forEach { role ->
            val positions = shelf.roles.indices.filter { shelf.roles[it] == role }
            if (positions.isEmpty()) return@forEach
            item(key = "role:${role.name}") { WorkHeading(role.label) }
            items(positions, key = { shelf.tracks[it].id }) { i ->
                WorkTrackRow(shelf.tracks[i]) { onPlay(shelf.tracks, i) }
            }
        }
        item(key = "missing") {
            WorkHeading(tr("还缺哪些", "What's missing"))
            Text(when {
                missing == null -> tr("在 Apple Music 的公开目录里查这部作品的歌，只发送作品名。", "Looks up this work's songs in Apple Music's public catalogue. Only the work's name is sent.")
                listed.isNullOrEmpty() -> tr("目录里没有找到这部作品的歌。", "The catalogue has no songs for this work.")
                missing.isEmpty() -> tr("目录里查到的歌，曲库里都有了。", "You already have every song found in the catalogue.")
                else -> tr("目录里有、曲库里没有的 ${missing.size} 首。目录每次只返回一部分，不一定完整。", "${songsText(missing.size)} in the catalogue but not in your library. The catalogue returns only part of its list, so this may be incomplete.")
            }, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !loading, onClick = { look() }) { Text(if (missing == null) tr("查一查", "Check") else tr("重新查", "Check again")) }
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
            }
            if (failed) Text(tr("没有查到，请检查网络后重试", "Lookup failed. Check your connection and try again"), color = Danger, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 4.dp))
        }
        items(missing.orEmpty(), key = { "missing:${it.title}" }) { song ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · "), color = Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { onSearch(workSearch(shelf.name, song.title)) }) { Text(tr("去搜", "Search")) }
            }
        }
    }
}

@Composable
private fun WorkHeading(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))

@Composable
private fun WorkTrackRow(track: LocalTrack, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onPlay).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArt(track.uri, 48.dp, 14.dp, maxPx = 144)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(listOf(track.artist, formatDuration((track.durationMs / 1000).toInt())).filter { it.isNotBlank() }.joinToString(" · "),
                color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Songs the keyless catalogue lists for a show, or null when every request failed. */
private suspend fun catalogueOf(work: String): List<WorkSong>? = withContext(Dispatchers.IO) {
    val answers = listOf("$work 原声带", "$work OST").mapNotNull { query ->
        try {
            DiscoveryLinks.catalog(query).mapNotNull { page -> page.song?.let { WorkSong(it.title, it.artist, page.album) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
    if (answers.isEmpty()) null else songsOfWork(work, answers.flatten())
}
