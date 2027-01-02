package com.wshuai.liyue.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.DlState
import com.wshuai.liyue.DownloadItem
import com.wshuai.liyue.DownloadQueue
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.SecondSource
import com.wshuai.liyue.SoundCloud
import com.wshuai.liyue.Source
import com.wshuai.liyue.Track
import com.wshuai.liyue.cleanTagsFor
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.player.Favourites
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.QueueEntry
import com.wshuai.liyue.player.StreamItem
import com.wshuai.liyue.player.isStreamId
import com.wshuai.liyue.player.singerOf
import com.wshuai.liyue.player.streamPage
import com.wshuai.liyue.player.streamUri
import com.wshuai.liyue.tr
import com.wshuai.liyue.videoQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// The one menu that every song in the app has, wherever it is listed.

/** What can be done with a song, in the order the menu shows it. */
internal enum class SongAction {
    PLAY, CANCEL, RETRY, NEXT, QUEUE, DOWNLOAD, VIDEO, PLAYLIST, FAVOURITE, SONG, ARTIST, TAGS, SHARE_FILE, COPY_LINK, SHARE_LINK, PAGE, SELECT, REMOVE, DELETE
}

/** Where the song was pressed: in the queue and in the player it does not have to be queued once more. */
internal enum class Place { LIST, QUEUE, PLAYING }

/**
 * The actions that work for a song. [local]: it is a file on the phone. [page]: it has an address on the web, which
 * can be played from when [streams]. [task]: the state of its download, for a row of the task list.
 */
internal fun actionsFor(
    local: Boolean, page: Boolean, streams: Boolean, artist: Boolean, place: Place = Place.LIST, task: DlState? = null,
    plays: Boolean = false, selects: Boolean = false, video: Boolean = true,
): Set<SongAction> = buildSet {
    val busy = task == DlState.QUEUED || task == DlState.RUNNING
    val saved = task == DlState.DONE || task == DlState.EXISTED
    if (busy) add(SongAction.CANCEL)
    if (task != null && !busy && !saved) add(SongAction.RETRY)
    val queueing = place == Place.LIST && (local || streams)
    if (place == Place.LIST && (plays || streams && !local)) add(SongAction.PLAY)
    if (queueing) { add(SongAction.NEXT); add(SongAction.QUEUE) }
    if (local) { add(SongAction.PLAYLIST); add(SongAction.FAVOURITE); add(SongAction.TAGS); add(SongAction.SHARE_FILE); add(SongAction.DELETE) }
    else {
        if (task == null) add(SongAction.DOWNLOAD)
        if (video && !busy && !saved) add(SongAction.VIDEO)
        if (!page) add(SongAction.SONG)
    }
    if (artist) add(SongAction.ARTIST)
    if (page) { add(SongAction.COPY_LINK); add(SongAction.SHARE_LINK); add(SongAction.PAGE) }
    if (selects) add(SongAction.SELECT)
    if (task != null && !busy) add(SongAction.REMOVE)
}

/** Something only one list can do with its songs, such as taking them out of a playlist. */
internal class MenuExtra(val icon: ImageVector, val label: String, val run: () -> Unit)

/** A pressed song. [find] looks for its file on the phone when the list does not know it. */
internal class MenuSong(
    val title: String, val artist: String, val local: LocalTrack? = null, val online: Track? = null, val task: DownloadItem? = null,
    val place: Place = Place.LIST, val find: (suspend () -> LocalTrack?)? = null, val onPlay: (() -> Unit)? = null,
    val onSelect: (() -> Unit)? = null, val onDownload: ((picture: Boolean) -> Unit)? = null, val extra: List<MenuExtra> = emptyList(),
)

internal fun menuOf(t: LocalTrack, onSelect: (() -> Unit)? = null, place: Place = Place.LIST, extra: List<MenuExtra> = emptyList()) =
    MenuSong(t.title, t.artist, local = t, onSelect = onSelect, place = place, extra = extra)

/** A song in the player: a file of the [library] or something streamed. */
internal fun menuOf(e: QueueEntry, library: List<LocalTrack>, place: Place, extra: List<MenuExtra> = emptyList()): MenuSong =
    if (isStreamId(e.mediaId)) MenuSong(e.title, e.artist, online = Track(e.title, e.artist, url = streamPage(e.mediaId)), place = place, extra = extra)
    else MenuSong(e.title, e.artist, local = library.firstOrNull { it.id.toString() == e.mediaId }, place = place, extra = extra)

/** Opens the menu and what follows from it. One for the whole screen, see [LocalSongDesk]. */
@Stable
internal class SongDesk(private val vm: MainViewModel, private val scope: CoroutineScope, private val turnTo: suspend (Page) -> Unit) {
    /** Messages about removed songs, with their undo. */
    val messages = SnackbarHostState()

    internal var pressed by mutableStateOf<Pair<MenuSong, LocalTrack?>?>(null)
    internal var adding by mutableStateOf<LocalTrack?>(null)
    internal var editing by mutableStateOf<LocalTrack?>(null)
    internal var doomed by mutableStateOf<List<LocalTrack>>(emptyList())

    fun open(song: MenuSong) {
        val find = song.find
        if (song.local != null || find == null) pressed = song to song.local
        // Looked up first, so that the menu does not change under the finger.
        else scope.launch { pressed = song to find() }
    }

    fun open(track: LocalTrack) = open(menuOf(track))

    fun show(page: Page) { scope.launch { turnTo(page) } }

    /** Asks before it removes anything. */
    fun delete(tracks: List<LocalTrack>) { doomed = tracks }

    /** Searches online for [words], on the search page. */
    fun search(words: String) {
        vm.editQuery(words)
        vm.shared.value++
        vm.runSearch()
    }
}

internal val LocalSongDesk = staticCompositionLocalOf<SongDesk> { error("no song desk") }

/** Who sings a song, as well as its title and its uploader tell; empty when they do not. */
private fun singerFor(title: String, artist: String): String =
    singerOf(title, artist) ?: cleanTagsFor(title, artist)?.artist ?: artist.removeSuffix(" - Topic").trim()

private fun toast(ctx: Context, text: String) = Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_SHORT).show()

/** [Intent]s that another app has to answer; says so when there is none. */
private fun launch(ctx: Context, intent: Intent) {
    try {
        ctx.startActivity(intent)
    } catch (e: android.content.ActivityNotFoundException) {
        toast(ctx, tr("没有应用可以打开", "No app can open this"))
    }
}

private fun share(ctx: Context, title: String, fill: Intent.() -> Unit) =
    launch(ctx, Intent.createChooser(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TITLE, title).apply(fill), null))

/** The menu, and the dialogs it leads to. [leave] closes the full player, which would cover what comes next. */
@Composable
internal fun SongDeskHost(desk: SongDesk, vm: MainViewModel, leave: () -> Unit) {
    val remover = rememberRemover(desk.messages, vm::refreshLibrary)
    // A scope of its own: an undo offered by a message outlives the dialog that led to it.
    val scope = rememberCoroutineScope()
    desk.pressed?.let { (song, local) -> SongSheet(desk, vm, song, local, leave) { desk.pressed = null } }
    desk.adding?.let { AddToPlaylistDialog(it) { desk.adding = null } }
    desk.editing?.let { t -> TagEditorDialog(t, onDone = { desk.editing = null; vm.refreshLibrary() }, onDismiss = { desk.editing = null }) }
    if (desk.doomed.isNotEmpty()) DeleteDialog(desk.doomed, onDismiss = { desk.doomed = emptyList() }) {
        val uris = desk.doomed.map { it.uri }
        desk.doomed = emptyList()
        leave()
        scope.launch { remover.remove(uris) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongSheet(desk: SongDesk, vm: MainViewModel, song: MenuSong, local: LocalTrack?, leave: () -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val online = song.online
    val page = online?.url
    val open = online?.source == Source.ARCHIVE
    val streams = page != null && !open
    val singer = remember(song) { singerFor(local?.title ?: song.title, local?.artist ?: song.artist) }
    val stars by Favourites.stars(ctx).collectAsState()
    val starred = local != null && local.uri.toString() in stars
    val actions = remember(song, local) {
        actionsFor(local != null, page != null, streams, singer.isNotBlank(), song.place, song.task?.state,
            plays = song.onPlay != null, selects = song.onSelect != null, video = !open && online != null && !SoundCloud.owns(page.orEmpty()))
    }
    // The next thing opens when this sheet is gone: two of them moving at once look broken.
    fun then(next: () -> Unit) { scope.launch { sheet.hide() }.invokeOnCompletion { close(); next() } }
    val stream = if (page != null) StreamItem(song.title, song.artist, page) else null

    fun run(action: SongAction) = then {
        if (stream != null && online != null) SecondSource.note(stream.pageUrl, online.title, online.artist, online.durationSec)
        when (action) {
            SongAction.PLAY -> song.onPlay?.invoke() ?: stream?.let { PlayerConnection.playStreams(ctx.applicationContext, listOf(it)) }
            SongAction.NEXT -> {
                if (local != null) PlayerConnection.playNext(ctx, local) else if (stream != null) PlayerConnection.playNext(ctx, stream)
                toast(ctx, tr("下一首就放它", "Plays next"))
            }
            SongAction.QUEUE -> {
                if (local != null) PlayerConnection.addToQueue(ctx, local) else if (stream != null) PlayerConnection.addToQueue(ctx, stream)
                toast(ctx, tr("已加到队列末尾", "Added to the queue"))
            }
            SongAction.DOWNLOAD, SongAction.VIDEO -> {
                val picture = action == SongAction.VIDEO
                val own = song.onDownload
                if (own != null) own(picture)
                else if (online != null) DownloadQueue.enqueue(ctx, listOf(online), if (open) "" else if (picture) videoQuality(ctx) else vm.quality.value, if (open) "Open" else null)
                toast(ctx, tr("已加入任务，开始下载", "Added to Tasks, downloading"))
            }
            SongAction.RETRY -> song.task?.let(vm::retry)
            SongAction.CANCEL -> song.task?.let(vm::cancel)
            SongAction.PLAYLIST -> desk.adding = local
            SongAction.FAVOURITE -> if (local != null) Favourites.toggle(ctx, local.uri.toString())
            SongAction.TAGS -> desk.editing = local
            SongAction.SHARE_FILE -> if (local != null) share(ctx, local.title) {
                type = ctx.contentResolver.getType(local.uri) ?: "audio/*"
                putExtra(Intent.EXTRA_STREAM, local.uri)
                clipData = ClipData.newRawUri(local.title, local.uri)   // carries the permission to read it
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            SongAction.SONG -> { leave(); desk.search("${song.artist} ${song.title}".trim()) }
            SongAction.ARTIST -> { leave(); desk.search(singer) }
            SongAction.COPY_LINK -> {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(song.title, page))
                // Android 13 and later show what was copied themselves.
                if (android.os.Build.VERSION.SDK_INT < 33) toast(ctx, tr("链接已复制", "Link copied"))
            }
            SongAction.SHARE_LINK -> share(ctx, song.title) { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, page) }
            SongAction.PAGE -> launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(page)))
            SongAction.SELECT -> song.onSelect?.invoke()
            SongAction.REMOVE -> song.task?.let { DownloadQueue.remove(it.jobId) }
            SongAction.DELETE -> if (local != null) desk.delete(listOf(local))
        }
    }

    ModalBottomSheet(onDismissRequest = close, sheetState = sheet, containerColor = Surface1, shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (local == null && online?.thumbnail != null) Thumb(online.thumbnail, online.source, 56.dp, 56.dp)
                else TrackArt(local?.uri ?: page?.let(::streamUri), 56.dp, 12.dp, maxPx = 192)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(local?.title ?: song.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    val length = local?.let { formatDuration((it.durationMs / 1000).toInt()) } ?: formatDuration(online?.durationSec)
                    Text(listOf(local?.artist ?: song.artist, length, if (local == null && page != null) online.site else "").filter { it.isNotBlank() }.joinToString(" · "),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(14.dp))
            // The most used ones side by side, the others below each other.
            val first = actions.filter { it in quick }.take(4)
            if (first.size > 1) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                first.forEach { a -> Tile(iconOf(a, starred), labelOf(a, starred, singer), Modifier.weight(1f)) { run(a) } }
            }
            Spacer(Modifier.height(6.dp))
            song.extra.forEach { MenuRow(it.icon, it.label) { then(it.run) } }
            (if (first.size > 1) actions - first.toSet() else actions).sorted().forEach { a ->
                if (a == SongAction.DELETE) HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                MenuRow(iconOf(a, starred), labelOf(a, starred, singer), if (a == SongAction.DELETE) Danger else Color.Unspecified) { run(a) }
            }
        }
    }
}

private val quick = setOf(SongAction.PLAY, SongAction.NEXT, SongAction.QUEUE, SongAction.DOWNLOAD, SongAction.PLAYLIST, SongAction.FAVOURITE)

private fun iconOf(a: SongAction, starred: Boolean): ImageVector = when (a) {
    SongAction.PLAY -> Icons.Filled.PlayArrow
    SongAction.CANCEL -> Icons.Filled.Close
    SongAction.RETRY -> Icons.Filled.Refresh
    SongAction.NEXT -> Icons.AutoMirrored.Filled.PlaylistPlay
    SongAction.QUEUE -> Icons.Filled.QueueMusic
    SongAction.DOWNLOAD -> Icons.Filled.Download
    SongAction.VIDEO -> Icons.Filled.Videocam
    SongAction.PLAYLIST -> Icons.AutoMirrored.Filled.PlaylistAdd
    SongAction.FAVOURITE -> if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder
    SongAction.SONG -> Icons.Filled.Search
    SongAction.ARTIST -> Icons.Filled.Person
    SongAction.TAGS -> Icons.Filled.Edit
    SongAction.SHARE_FILE, SongAction.SHARE_LINK -> Icons.Filled.Share
    SongAction.COPY_LINK -> Icons.Filled.ContentCopy
    SongAction.PAGE -> Icons.Filled.Explore
    SongAction.SELECT -> Icons.Filled.CheckCircle
    SongAction.REMOVE -> Icons.Filled.Close
    SongAction.DELETE -> Icons.Filled.Delete
}

private fun labelOf(a: SongAction, starred: Boolean, singer: String): String = when (a) {
    SongAction.PLAY -> tr("播放", "Play now")
    SongAction.CANCEL -> tr("取消下载", "Cancel download")
    SongAction.RETRY -> tr("重新下载", "Try again")
    SongAction.NEXT -> tr("下一首播放", "Play next")
    SongAction.QUEUE -> tr("加入队列", "Add to queue")
    SongAction.DOWNLOAD -> tr("下载", "Download")
    SongAction.VIDEO -> tr("下载 MP4 视频", "Download MP4 video")
    SongAction.PLAYLIST -> tr("加入歌单", "Add to playlist")
    SongAction.FAVOURITE -> if (starred) tr("取消收藏", "Unfavourite") else tr("收藏", "Favourite")
    SongAction.SONG -> tr("在线搜索这首歌", "Search for this song")
    SongAction.ARTIST -> tr("搜索歌手「$singer」", "Search for $singer")
    SongAction.TAGS -> tr("编辑歌名、歌手和专辑", "Edit title, artist and album")
    SongAction.SHARE_FILE -> tr("分享歌曲文件", "Share the file")
    SongAction.COPY_LINK -> tr("复制链接", "Copy link")
    SongAction.SHARE_LINK -> tr("分享链接", "Share link")
    SongAction.PAGE -> tr("打开原网页", "Open the page")
    SongAction.SELECT -> tr("多选", "Select several")
    SongAction.REMOVE -> tr("从任务里去掉", "Remove from the list")
    SongAction.DELETE -> tr("删除", "Delete")
}

/** A large button of the menu or of the selection bar: an icon over a word. As high as its row, which needs a height. */
@Composable
internal fun Tile(icon: ImageVector, label: String, modifier: Modifier, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    val color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint
    Column(
        modifier.fillMaxHeight().heightIn(min = 72.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = color)
        Spacer(Modifier.height(4.dp))
        Text(label, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (tint == Color.Unspecified) Muted else tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DeleteDialog(list: List<LocalTrack>, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (list.size == 1) tr("删除这首歌？", "Delete this song?") else tr("删除这 ${list.size} 首歌？", "Delete these ${list.size} songs?")) },
    text = {
        Text((if (list.size == 1) list.first().title else tr("包括「${list.first().title}」等。", "Including “${list.first().title}”.")) + "\n" +
            if (LocalLibrary.canTrash) tr("移到回收站，30 天内可恢复。", "Moves to the trash, where it can be restored for 30 days.")
            else tr("文件会从手机上删除，无法恢复。", "Deleted from the phone for good. This can't be undone."))
    },
    confirmButton = { TextButton(onClick = onConfirm) { Text(tr("删除", "Delete"), color = Danger) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
)
