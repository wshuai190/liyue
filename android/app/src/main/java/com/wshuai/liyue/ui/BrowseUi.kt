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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.label
import com.wshuai.liyue.player.BrowseKind
import com.wshuai.liyue.player.BrowseTrack
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.UNKNOWN_ARTIST
import com.wshuai.liyue.player.browseGroups
import com.wshuai.liyue.player.workLength
import com.wshuai.liyue.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One singer, album or folder with its files. */
private class BrowseShelf(
    val key: String, name: String, artist: String?, val tracks: List<LocalTrack>, val cover: LocalTrack, durationMs: Long,
) {
    // Only the app's own stand-ins for a missing name are translated, never a name from a file.
    val name = if (key.isEmpty()) label(name) else name
    val artist = if (artist == UNKNOWN_ARTIST) label(UNKNOWN_ARTIST) else artist
    val count = songsText(tracks.size)
    val detail = listOf(this.artist.orEmpty(), count, workLength(durationMs)).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** The library by singer, album or folder. Fills the screen; back leaves an open group first. */
@Composable
fun BrowseScreen(library: List<LocalTrack>, onPlay: (List<LocalTrack>, Int) -> Unit, onClose: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(BrowseKind.ARTIST) }
    // Key of the open group; null shows the overview. The unknown singer's key is "".
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val shelves by produceState<Map<BrowseKind, List<BrowseShelf>>?>(null, library) {
        value = withContext(Dispatchers.Default) {
            val rows = library.map { BrowseTrack(it.title, it.artist, it.album, it.folder, it.durationMs, it.sizeBytes) }
            BrowseKind.entries.associateWith { k ->
                browseGroups(rows, k).map { g ->
                    BrowseShelf(g.key, g.name, g.artist, g.tracks.map { library[it] }, library[g.cover], g.durationMs)
                }
            }
        }
    }
    val current = shelves?.get(kind)?.firstOrNull { it.key == open }
    // Kept here so that coming back from a group finds the grid where it was.
    val grids = BrowseKind.entries.map { key(it) { rememberLazyGridState() } }

    Dialog(
        onDismissRequest = { if (current != null) open = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
                if (current != null) key(kind, current.key) {
                    BrowseDetail(current, onBack = { open = null }, onPlay = onPlay)
                } else BrowseOverview(kind, shelves?.get(kind), grids[kind.ordinal], onKind = { kind = it; open = null },
                    onClose = onClose, onOpen = { open = it })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowseOverview(
    kind: BrowseKind, shelves: List<BrowseShelf>?, grid: LazyGridState,
    onKind: (BrowseKind) -> Unit, onClose: () -> Unit, onOpen: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("关闭", "Close")) }
        Text(tr("歌手专辑", "Artists & albums"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
    }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        BrowseKind.entries.forEachIndexed { i, k ->
            SegmentedButton(
                selected = k == kind, onClick = { onKind(k) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = BrowseKind.entries.size),
            ) { Text(k.label, maxLines = 1) }
        }
    }
    when {
        shelves == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
        shelves.isEmpty() -> Text(tr("曲库里还没有歌曲。", "No songs in your library yet."), color = Muted, modifier = Modifier.padding(vertical = 24.dp))
        else -> LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize(), state = grid, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            gridItems(shelves, key = { it.key }) { shelf ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { onOpen(shelf.key) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                        TrackArt(shelf.cover.uri, null, 20.dp, maxPx = 256, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                        Text(shelf.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        // Albums of the same name are told apart by their singer.
                        shelf.artist?.let {
                            Text(it, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(shelf.count, color = Muted, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseDetail(shelf: BrowseShelf, onBack: () -> Unit, onPlay: (List<LocalTrack>, Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back")) }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(shelf.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shelf.detail, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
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
        itemsIndexed(shelf.tracks, key = { _, t -> t.id }) { i, track ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onPlay(shelf.tracks, i) }.padding(vertical = 4.dp),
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
    }
}
