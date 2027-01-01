package com.wshuai.liyue.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.BackupData
import com.wshuai.liyue.collectBackup
import com.wshuai.liyue.decodeBackup
import com.wshuai.liyue.encodeBackup
import com.wshuai.liyue.matchFavourites
import com.wshuai.liyue.player.LakeTime
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayStats
import com.wshuai.liyue.player.Playlist
import com.wshuai.liyue.player.PlaylistStore
import com.wshuai.liyue.player.RefIndex
import com.wshuai.liyue.player.SmartKind
import com.wshuai.liyue.player.TrackRef
import com.wshuai.liyue.player.addToPlaylist
import com.wshuai.liyue.player.createPlaylist
import com.wshuai.liyue.player.deletePlaylist
import com.wshuai.liyue.player.moveInPlaylist
import com.wshuai.liyue.player.removeFromPlaylist
import com.wshuai.liyue.player.renamePlaylist
import com.wshuai.liyue.player.sameSong
import com.wshuai.liyue.player.smartLists
import com.wshuai.liyue.player.toRef
import com.wshuai.liyue.restoreBackup
import com.wshuai.liyue.tr
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DialogShape = RoundedCornerShape(30.dp)

/** Smart playlists first, then the user's own. Fills the screen; back leaves an open playlist first. */
@Composable
fun PlaylistsScreen(library: List<LocalTrack>, onPlay: (List<LocalTrack>, Int) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val lists by PlaylistStore.state.collectAsStateWithLifecycle()
    // "smart:ADDED" or the id of a user playlist; empty shows the overview.
    var open by rememberSaveable { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { PlaylistStore.load(ctx) } }
    val smart by produceState<Map<SmartKind, List<LocalTrack>>?>(null, library) {
        value = withContext(Dispatchers.IO) {
            smartLists(library.map { it.toRef() }, library.map { it.dateAdded }, PlayStats.load(ctx), System.currentTimeMillis())
                .mapValues { (_, positions) -> positions.map { library[it] } }
        }
    }

    Dialog(
        onDismissRequest = {
            // A playlist deleted while open already shows the overview.
            if (open.startsWith("smart:") || lists.any { it.id == open }) open = "" else onClose()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
                val kind = SmartKind.entries.firstOrNull { "smart:${it.name}" == open }
                val mine = lists.firstOrNull { it.id == open }
                when {
                    kind != null -> SmartDetail(kind, smart?.get(kind), { open = "" }, onPlay)
                    mine != null -> key(mine.id) { PlaylistDetail(mine, library, { open = "" }, onPlay) }
                    else -> Overview(lists, smart, onClose, { naming = true }) { open = it }
                }
            }
        }
        if (naming) NameDialog(tr("新建歌单", "New playlist"), "", tr("创建", "Create"), { naming = false }) { name ->
            naming = false
            val id = UUID.randomUUID().toString()
            PlaylistStore.update(ctx) { createPlaylist(it, id, name) }
            open = id
        }
    }
}

@Composable
private fun Overview(
    lists: List<Playlist>, smart: Map<SmartKind, List<LocalTrack>>?,
    onClose: () -> Unit, onNew: () -> Unit, onOpen: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("关闭", "Close")) }
        Text(tr("歌单", "Playlists"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
        IconButton(onClick = onNew) { Icon(Icons.Filled.Add, tr("新建歌单", "New playlist"), tint = Accent) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(SmartKind.entries, key = { "smart:${it.name}" }) { kind ->
            ListRow(smartIcon(kind), kind.label, smart?.get(kind)?.let { songsText(it.size) } ?: "…") { onOpen("smart:${kind.name}") }
        }
        item(key = "mine") {
            Text(tr("我的歌单", "My playlists"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))
        }
        if (lists.isEmpty()) item(key = "none") {
            Text(tr("还没有歌单，点右上角的加号新建", "No playlists yet. Tap the plus at the top right to create one"), color = Muted, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        }
        items(lists, key = { it.id }) { p -> PlaylistRow(p) { onOpen(p.id) } }
    }
}

private fun smartIcon(kind: SmartKind): ImageVector = when (kind) {
    SmartKind.ADDED -> Icons.Filled.Schedule
    SmartKind.MOST -> Icons.Filled.GraphicEq
    SmartKind.RECENT -> Icons.Filled.History
    SmartKind.FORGOTTEN -> Icons.Filled.HourglassEmpty
    SmartKind.NEVER -> Icons.Filled.FavoriteBorder
}

@Composable
private fun ListRow(icon: ImageVector, name: String, detail: String, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(Modifier.size(48.dp), shape = RoundedCornerShape(14.dp), color = Surface2) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = Accent) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(detail, color = Muted, maxLines = 1, style = MaterialTheme.typography.bodySmall)
        }
        trailing()
    }
}

/** A user playlist with its rename / delete menu. */
@Composable
private fun PlaylistRow(p: Playlist, onOpen: () -> Unit) =
    ListRow(Icons.Filled.LibraryMusic, p.name, songsText(p.entries.size), trailing = { PlaylistMenu(p) }, onClick = onOpen)

@Composable
private fun PlaylistMenu(p: Playlist) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("歌单操作", "Playlist options"), tint = Muted) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(tr("重命名", "Rename")) }, onClick = { menu = false; renaming = true })
            DropdownMenuItem(text = { Text(tr("删除歌单", "Delete playlist"), color = Danger) }, onClick = { menu = false; deleting = true })
        }
    }
    if (renaming) NameDialog(tr("重命名歌单", "Rename playlist"), p.name, tr("保存", "Save"), { renaming = false }) { name ->
        renaming = false
        PlaylistStore.update(ctx) { renamePlaylist(it, p.id, name) }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false }, shape = DialogShape,
        title = { Text(tr("删除歌单「${p.name}」？", "Delete playlist “${p.name}”?")) },
        text = { Text(tr("只删除歌单，手机上的歌曲文件会保留。", "Only the playlist is deleted. The song files stay on the phone.")) },
        confirmButton = { TextButton(onClick = {
            deleting = false
            PlaylistStore.update(ctx) { deletePlaylist(it, p.id) }
        }) { Text(tr("删除", "Delete"), color = Danger) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(tr("取消", "Cancel")) } },
    )
}

@Composable
private fun NameDialog(title: String, initial: String, action: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, title = { Text(title) },
        text = {
            OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text(tr("歌单名称", "Playlist name")) },
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onDone(name) }) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

@Composable
private fun DetailHead(name: String, detail: String, onBack: () -> Unit, onPlayAll: (() -> Unit)?, menu: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back")) }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        menu()
    }
    if (onPlayAll != null) Button(onClick = onPlayAll, modifier = Modifier.padding(vertical = 8.dp)) {
        Icon(Icons.Filled.PlayArrow, null)
        Spacer(Modifier.width(6.dp))
        Text(tr("全部播放", "Play all"))
    }
}

@Composable
private fun Loading() =
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }

@Composable
private fun SmartDetail(kind: SmartKind, tracks: List<LocalTrack>?, onBack: () -> Unit, onPlay: (List<LocalTrack>, Int) -> Unit) {
    DetailHead(kind.label, if (tracks == null) "" else songsText(tracks.size), onBack,
        if (tracks.isNullOrEmpty()) null else ({ onPlay(tracks, 0) }))
    if (tracks == null) Loading()
    else if (tracks.isEmpty()) Text(
        if (kind == SmartKind.FORGOTTEN) tr("听过但超过 30 天没再听的歌会出现在这里", "Songs you haven't played for over 30 days appear here") else tr("这里还没有歌曲", "No songs here yet"),
        color = Muted, modifier = Modifier.padding(vertical = 24.dp),
    )
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, t -> SongRow(t.toRef(), t) { onPlay(tracks, i) } }
    }
}

/** A stored entry together with its file, or null when that is not on the phone. */
private class ResolvedEntry(val ref: TrackRef, val track: LocalTrack?)

@Composable
private fun PlaylistDetail(p: Playlist, library: List<LocalTrack>, onBack: () -> Unit, onPlay: (List<LocalTrack>, Int) -> Unit) {
    val ctx = LocalContext.current
    val index by produceState<Pair<RefIndex, List<LocalTrack>>?>(null, library) {
        value = withContext(Dispatchers.Default) { RefIndex(library.map { it.toRef() }) to library }
    }
    val rows = remember(p.entries, index) {
        index?.let { (refs, tracks) -> p.entries.map { ref -> ResolvedEntry(ref, refs.find(ref)?.let { tracks[it] }) } }
    }
    val playable = rows.orEmpty().mapNotNull { it.track }
    DetailHead(p.name,
        if (rows == null || playable.size == rows.size) songsText(p.entries.size)
        else songsText(p.entries.size) + (p.entries.size - playable.size).let { tr(" · $it 首不在手机上", " · $it not on this phone") },
        onBack, if (playable.isEmpty()) null else ({ onPlay(playable, 0) }),
    ) { PlaylistMenu(p) }
    if (rows == null) Loading()
    else if (rows.isEmpty()) Text(tr("歌单还是空的，在歌曲的菜单里选「加入歌单」", "This playlist is empty. Choose “Add to playlist” in a song's menu"), color = Muted, modifier = Modifier.padding(vertical = 24.dp))
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(rows) { i, row ->
            SongRow(row.ref, row.track, trailing = {
                IconButton(enabled = i > 0, onClick = {
                    PlaylistStore.update(ctx) { moveInPlaylist(it, p.id, i, -1, row.ref) }
                }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.KeyboardArrowUp, tr("上移", "Move up")) }
                IconButton(enabled = i < rows.lastIndex, onClick = {
                    PlaylistStore.update(ctx) { moveInPlaylist(it, p.id, i, 1, row.ref) }
                }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.KeyboardArrowDown, tr("下移", "Move down")) }
                IconButton(onClick = {
                    PlaylistStore.update(ctx) { removeFromPlaylist(it, p.id, i, row.ref) }
                }, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.Close, tr("移出歌单", "Remove from playlist"), tint = Muted) }
            }) { onPlay(playable, rows.take(i).count { it.track != null }) }
        }
    }
}

/** [track] is null when the file is gone; the row is then greyed and cannot be played. */
@Composable
private fun SongRow(ref: TrackRef, track: LocalTrack?, trailing: @Composable () -> Unit = {}, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = track != null, onClick = onPlay).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).alpha(if (track == null) 0.45f else 1f), verticalAlignment = Alignment.CenterVertically) {
            TrackArt(track?.uri, 48.dp, 14.dp, maxPx = 144)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track?.title ?: ref.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val meta = if (track == null) listOf(tr("文件不在手机上", "File not on this phone"), ref.artist)
                    else listOf(track.artist, LakeTime.formatTime(track.durationMs))
                Text(meta.filter { it.isNotBlank() }.joinToString(" · "), color = Muted, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
        trailing()
    }
}

/** Adds [track] to an existing playlist or to a new one, then closes. */
@Composable
fun AddToPlaylistDialog(track: LocalTrack, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val lists by PlaylistStore.state.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { PlaylistStore.load(ctx) } }
    val ref = remember(track) { track.toRef() }
    if (naming) {
        NameDialog(tr("新建歌单", "New playlist"), "", tr("创建并加入", "Create and add"), { naming = false }) { name ->
            val id = UUID.randomUUID().toString()
            PlaylistStore.update(ctx) { addToPlaylist(createPlaylist(it, id, name), id, ref) }
            toast(ctx, tr("已加入新歌单", "Added to the new playlist"))
            onDismiss()
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss, shape = DialogShape, title = { Text(tr("加入歌单", "Add to playlist")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item(key = "new") { ListRow(Icons.Filled.Add, tr("新建歌单", "New playlist"), track.title) { naming = true } }
                items(lists, key = { it.id }) { p ->
                    ListRow(Icons.Filled.LibraryMusic, p.name, songsText(p.entries.size)) {
                        val already = p.entries.any { sameSong(it, ref) }
                        if (!already) PlaylistStore.update(ctx) { addToPlaylist(it, p.id, ref) }
                        toast(ctx, if (already) tr("「${p.name}」里已经有这首歌", "Already in “${p.name}”") else tr("已加入「${p.name}」", "Added to “${p.name}”"))
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

private fun toast(ctx: Context, text: String) = Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_SHORT).show()

private class PendingRestore(val data: BackupData, val library: List<LocalTrack>, val found: Int)

private const val MAX_BACKUP_BYTES = 16 * 1024 * 1024

/**
 * Export and restore buttons. [onRestored] runs after a restore, so that screens holding favourites
 * or search history in memory can read them again.
 */
@Composable
fun BackupSection(onRestored: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<PendingRestore?>(null) }
    fun work(failed: String, block: suspend () -> Unit) {
        busy = true
        note = ""
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note = failed
            } finally {
                busy = false
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) work(tr("导出失败，请换个位置再试", "Export failed. Try another location")) {
            val data = withContext(Dispatchers.IO) {
                collectBackup(ctx, LocalLibrary.load(ctx)).also { write(ctx, uri, encodeBackup(it, System.currentTimeMillis())) }
            }
            note = tr("已导出：", "Exported: ") + summary(data)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work(tr("无法读取。请选择由本应用导出的备份文件", "Couldn't read the file. Choose a backup exported by this app")) {
            pending = withContext(Dispatchers.IO) {
                val data = decodeBackup(read(ctx, uri))
                val library = LocalLibrary.load(ctx)
                PendingRestore(data, library, matchFavourites(data.favourites, library.map { it.toRef() }).size)
            }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Text(tr("备份", "Backup"), style = MaterialTheme.typography.titleMedium)
        Text(tr("保存收藏、歌单、播放记录和搜索记录，不含歌曲文件和密钥。", "Saves favourites, playlists, play history and search history. Song files and keys are not included."), color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(enabled = !busy, onClick = { save.launch(tr("里乐备份-${LocalDate.now()}.json", "Liyue-backup-${LocalDate.now()}.json")) }) { Text(tr("导出备份", "Export")) }
            FilledTonalButton(enabled = !busy, onClick = {
                pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }) { Text(tr("从备份恢复", "Restore")) }
        }
        if (note.isNotEmpty()) Text(note, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
    pending?.let { p ->
        fun restore(replace: Boolean) {
            pending = null
            work(tr("恢复没有完成，请再试一次", "The restore didn't finish. Please try again")) {
                // Leaving the screen must not stop a restore half way.
                withContext(NonCancellable + Dispatchers.IO) { restoreBackup(ctx, p.data, p.library, replace) }
                note = tr("已恢复", "Restored")
                onRestored()
            }
        }
        AlertDialog(
            onDismissRequest = { pending = null }, shape = DialogShape, title = { Text(tr("从备份恢复", "Restore from backup")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(summary(p.data))
                    if (p.found < p.data.favourites.size) Text(
                        tr("手机上只找到 ${p.found} 首收藏的歌，其余不会恢复收藏。", "Only ${p.found} of the favourite songs ${if (p.found == 1) "is" else "are"} on this phone. The rest won't be restored as favourites."), color = Danger)
                    Text(tr("追加：保留手机上现有的内容，再加上备份里的。\n替换：先清空现有的收藏、歌单和记录，无法撤销。", "Add: keeps what is on this phone and adds the backup to it.\nReplace: first clears your favourites, playlists and history. This can't be undone."),
                        color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { restore(replace = true) }) { Text(tr("替换", "Replace"), color = Danger) }
                TextButton(onClick = { restore(replace = false) }) { Text(tr("追加", "Add")) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(tr("取消", "Cancel")) } },
        )
    }
}

private fun summary(d: BackupData) = d.playlists.sumOf { it.entries.size }.let { inLists ->
    tr("收藏 ${d.favourites.size} 首，歌单 ${d.playlists.size} 个（共 $inLists 首），" +
        "播放记录 ${d.events.size} 条，搜索记录 ${d.history.size} 条",
        "${pluralText(d.favourites.size, "favourite")}, ${pluralText(d.playlists.size, "playlist")} (${songsText(inLists)}), " +
            "${pluralText(d.events.size, "play")}, ${d.history.size} recent ${if (d.history.size == 1) "search" else "searches"}")
}

private fun write(ctx: Context, uri: Uri, text: String) =
    requireNotNull(ctx.contentResolver.openOutputStream(uri, "wt")).use { it.write(text.toByteArray()) }

private fun read(ctx: Context, uri: Uri): String = requireNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
        require(out.size() <= MAX_BACKUP_BYTES) { "too large" }
    }
    String(out.toByteArray(), Charsets.UTF_8)
}
