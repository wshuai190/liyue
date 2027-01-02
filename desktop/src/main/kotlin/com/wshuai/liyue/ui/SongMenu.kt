package com.wshuai.liyue.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.wshuai.liyue.*
import com.wshuai.liyue.player.*
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// What a right click or a long press on a song offers. It is the same wherever the song is listed.

/** One line of a menu; [more] are the lines it leads to. */
internal class Choice(val label: String, val icon: ImageVector, val danger: Boolean = false, val more: List<Choice> = emptyList(), val act: () -> Unit = {})

/**
 * Opens a menu where the pointer is: for a right click by itself, and when [content] calls the function it is given, which
 * it does for a long press. [choices] is only asked when the menu opens.
 */
@Composable
internal fun MenuArea(choices: (() -> List<Choice>)?, content: @Composable (open: (() -> Unit)?) -> Unit) {
    if (choices == null) return content(null)
    var at by remember { mutableStateOf<Offset?>(null) }
    val pressed = remember { arrayOf(Offset.Zero) }
    Box(Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type != PointerEventType.Press) continue
                pressed[0] = e.changes.first().position
                if (e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; at = pressed[0] }
            }
        }
    }, propagateMinConstraints = true) {
        content { at = pressed[0] }
        at?.let { place -> Box(Modifier.wrapContentSize(androidx.compose.ui.Alignment.TopStart).offset { place.round() }.size(0.dp)) { ChoiceMenu(choices) { at = null } } }
    }
}

@Composable
private fun ChoiceMenu(choices: () -> List<Choice>, onClose: () -> Unit) {
    val all = remember { choices() }
    var inside by remember { mutableStateOf<Choice?>(null) }
    DropdownMenu(true, onClose, Modifier.widthIn(min = 210.dp, max = 320.dp)) {
        inside?.let { Line(tr("返回", "Back"), Icons.AutoMirrored.Filled.ArrowBack) { inside = null }; HorizontalDivider() }
        (inside?.more ?: all).forEach { c -> Line(c.label, c.icon, c.danger, c.more.isNotEmpty()) { if (c.more.isNotEmpty()) inside = c else { onClose(); c.act() } } }
    }
}

@Composable
private fun Line(label: String, icon: ImageVector, danger: Boolean = false, leads: Boolean = false, onClick: () -> Unit) = DropdownMenuItem(
    { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge) }, onClick, Modifier.height(36.dp),
    leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) }, trailingIcon = if (leads) ({ Icon(Icons.Filled.ChevronRight, null, Modifier.size(18.dp)) }) else null,
    colors = if (danger) MenuDefaults.itemColors(textColor = Danger, leadingIconColor = Danger) else MenuDefaults.itemColors(leadingIconColor = Muted),
    contentPadding = PaddingValues(horizontal = 14.dp),
)

// ---------------------------------------------------------------------- what there is to choose

/** Who to look for to find more like this song: a singer the app knows, else the channel without what YouTube adds to its name. */
internal fun artistName(title: String, artist: String): String = singerOf(title, artist) ?: artist.removeSuffix(" - Topic").trim()

private fun artistChoice(title: String, artist: String, onArtist: ((String) -> Unit)?, label: (String) -> String = { tr("搜索「$it」", "Search for “$it”") }): Choice? {
    val name = if (onArtist == null) "" else artistName(title, artist)
    return if (name.isEmpty()) null else Choice(label(name), Icons.Filled.Search) { onArtist!!(name) }
}

private fun listChoice(song: TrackRef): Choice {
    fun add(id: String, name: String, change: (List<Playlist>) -> List<Playlist> = { it }) {
        PlaylistStore.update(App.instance) { addToPlaylist(change(it), id, song) }
        Notices.show(tr("已添加到「$name」", "Added to “$name”"))
    }
    return Choice(tr("加入歌单", "Add to playlist"), Icons.AutoMirrored.Filled.PlaylistAdd, more = PlaylistStore.state.value.map { p -> Choice(p.name, Icons.AutoMirrored.Filled.QueueMusic) { add(p.id, p.name) } } +
        Choice(tr("新建歌单", "New playlist"), Icons.Filled.Add) {
            val id = UUID.randomUUID().toString()
            add(id, tr("新歌单", "New playlist")) { createPlaylist(it, id, "") }
        })
}

private fun starChoice(uri: String): Choice {
    val starred = Favourites.isStarred(App.instance, uri)
    return Choice(if (starred) tr("取消收藏", "Remove from favourites") else tr("收藏", "Add to favourites"), if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder) { Favourites.toggle(App.instance, uri) }
}

private fun folderChoice(file: java.io.File) = Choice(tr("在文件夹中显示", "Show in folder"), Icons.Filled.FolderOpen) {
    runCatching { java.awt.Desktop.getDesktop().let { d -> if (d.isSupported(java.awt.Desktop.Action.BROWSE_FILE_DIR)) d.browseFileDirectory(file) else d.open(file.parentFile) } }
}

private fun pageChoices(page: String) = listOf(
    Choice(tr("复制链接", "Copy link"), Icons.Filled.Link) {
        val ok = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(page), null) }.isSuccess
        Notices.show(if (ok) tr("链接已复制", "Link copied") else tr("没能复制", "Could not copy"))
    },
    Choice(tr("打开网页", "Open the page"), Icons.AutoMirrored.Filled.OpenInNew) {
        if (runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(page)) }.isFailure) Notices.show(tr("没能打开浏览器", "Could not open the browser"))
    },
)

/** A song of the library. In the library itself [onlyArtist] narrows the list; elsewhere [onArtist] starts a search. */
internal fun songChoices(t: LocalTrack, onArtist: ((String) -> Unit)? = null, onlyArtist: ((String) -> Unit)? = null, select: Choice? = null, onDelete: (LocalTrack) -> Unit): List<Choice> = listOfNotNull(
    Choice(tr("下一首播放", "Play next"), Icons.AutoMirrored.Filled.PlaylistPlay) { PlayerConnection.playNext(App.instance, t) },
    Choice(tr("加入队列", "Add to queue"), Icons.AutoMirrored.Filled.QueueMusic) { PlayerConnection.addToQueue(App.instance, t) },
    listChoice(t.toRef()),
    starChoice(t.uri.toString()),
    artistChoice(t.title, t.artist, onArtist),
    artistChoice(t.title, t.artist, onlyArtist) { tr("只看「$it」", "Show only “$it”") },
    folderChoice(t.file),
    select,
    Choice(tr("移到废纸篓", "Move to trash"), Icons.Filled.Delete, danger = true) { onDelete(t) },
)

/** Begins choosing songs with this one, or takes it back. */
internal fun selectChoice(selected: Boolean, onSelect: () -> Unit) =
    Choice(if (selected) tr("取消选择", "Deselect") else tr("选择多首", "Select several"), Icons.Filled.CheckCircle, act = onSelect)

/** A song on a page; [there] says that the library has it, [task] that it is in the download list already. */
internal fun onlineChoices(main: MainViewModel, t: Track, there: Boolean, task: Boolean = false, onArtist: ((String) -> Unit)? = null): List<Choice> {
    val item = t.stream()
    return listOfNotNull(
        // A song without an address, as from Spotify, is played by searching for it, which needs the search page.
        if (item == null && !there && task) null else Choice(tr("播放", "Play now"), Icons.Filled.PlayArrow) { main.listen(t, there) },
        item?.let { Choice(tr("下一首播放", "Play next"), Icons.AutoMirrored.Filled.PlaylistPlay) { playNext(it) } },
        item?.let { Choice(tr("加入队列", "Add to queue"), Icons.AutoMirrored.Filled.QueueMusic) { PlayerConnection.addStreams(App.instance, listOf(it)) } },
        if (there || task) null else Choice(tr("下载", "Download"), Icons.Filled.Download) { main.download(listOf(t)); Notices.show(tr("已加入下载", "Added to downloads")) },
        if (!t.hasVideo || task) null else Choice(tr("下载 MP4 视频", "Download MP4 video"), Icons.Filled.Videocam) { saveVideo(t) },
        artistChoice(t.title, t.artist, onArtist),
    ) + t.url?.let(::pageChoices).orEmpty()
}

/** Puts a page's song behind the playing one. */
internal fun playNext(item: StreamItem) {
    val first = PlayerConnection.state.value.queue.isEmpty()
    PlayerConnection.addStreams(App.instance, listOf(item))
    val s = PlayerConnection.state.value
    if (!first) PlayerConnection.move(s.queue.last().index, s.index + 1 - s.queue.lastIndex)
}

/** A song of the queue, which may be of either kind; [place] is where it is, or null for the one that is playing. */
internal fun queueChoices(e: QueueEntry, place: Int?, onArtist: ((String) -> Unit)? = null): List<Choice> {
    val s = PlayerConnection.state.value
    val file = e.mediaId.toLongOrNull()?.let(LocalLibrary::fileOf)
    val page = if (isStreamId(e.mediaId)) streamPage(e.mediaId) else null
    return listOfNotNull(
        place?.let { Choice(tr("播放", "Play now"), Icons.Filled.PlayArrow) { PlayerConnection.skipTo(it) } },
        place?.takeIf { it != s.index && it != s.index + 1 }?.let { Choice(tr("下一首播放", "Play next"), Icons.AutoMirrored.Filled.PlaylistPlay) { PlayerConnection.move(e.index, if (it > s.index) s.index + 1 - it else s.index - it) } },
        file?.let { listChoice(TrackRef(e.title, e.artist, if (e.mediaId == s.current?.mediaId) s.durationMs else 0, e.mediaId.toLong())) },
        file?.let { starChoice(Uri.fromFile(it).toString()) },
        page?.let { Choice(tr("下载", "Download"), Icons.Filled.Download) {
            val quality = App.instance.getSharedPreferences("settings", 0).getString("quality", DEFAULT_QUALITY) ?: DEFAULT_QUALITY
            DownloadQueue.enqueue(App.instance, listOf(Track(e.title, e.artist, url = it)), quality, null)
            Notices.show(tr("已加入下载", "Added to downloads"))
        } },
        artistChoice(e.title, e.artist, onArtist),
        file?.let(::folderChoice),
    ) + page?.let(::pageChoices).orEmpty() +
        listOfNotNull(if (place != null && place != s.index) Choice(tr("移出队列", "Remove from queue"), Icons.Filled.Close, danger = true) { PlayerConnection.removeAt(e.index) } else null)
}

/** A download: what can be done with the task first, then with its song. */
internal fun taskChoices(main: MainViewModel, d: DownloadItem, saved: LocalTrack?, onDelete: (LocalTrack) -> Unit): List<Choice> = when {
    !d.finished -> listOf(Choice(tr("取消下载", "Cancel download"), Icons.Filled.Close, danger = true) { main.cancel(d) })
    d.succeeded -> listOf(offTheList(d))
    else -> listOf(Choice(tr("重试", "Retry"), Icons.Filled.Refresh) { main.retry(d) }, offTheList(d))
} + (if (saved != null) songChoices(saved, main::lookFor, onDelete = onDelete) else onlineChoices(main, d.track, there = false, task = true, onArtist = main::lookFor))

private fun offTheList(d: DownloadItem) = Choice(tr("从列表移除", "Remove from this list"), Icons.Filled.Close) { DownloadQueue.remove(d.jobId) }

/** A chart only names its songs; what can be played or saved is found by a search. */
internal fun chartChoices(main: MainViewModel, c: ChartSong, go: (String) -> Unit): List<Choice> = listOfNotNull(
    Choice(tr("搜索这首歌", "Search for this song"), Icons.Filled.Search) { go(c.query) },
    Choice(tr("搜索「${c.artist}」", "Search for “${c.artist}”"), Icons.Filled.Person) { go(c.artist) },
    if (BulkDownload.running) null else Choice(tr("下载最匹配的一首", "Download the best match"), Icons.Filled.Download) {
        BulkDownload.start(App.instance, listOf(c.query), 1, main.quality.value, main.downloaded.value, main.library.value.orEmpty())
    },
)

/** Asks before [songs] go to the trash, and takes them there. */
@Composable
internal fun TrashDialog(main: MainViewModel, songs: List<LocalTrack>, onClose: (moved: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    if (songs.isNotEmpty()) AlertDialog({ onClose(false) }, title = { Text(tr("移到废纸篓？", "Move to trash?")) },
        text = { Text(if (songs.size == 1) songs[0].title else tr("共 ${songs.size} 首，可以从系统废纸篓恢复。", "${songs.size} songs. You can restore them from the system trash.")) },
        confirmButton = { TextButton({
            onClose(true)
            scope.launch {
                val n = withContext(Dispatchers.IO) { LocalLibrary.trash(songs) }
                Notices.show(if (n == songs.size) tr("已移到废纸篓", "Moved to trash") else tr("${songs.size - n} 首没能移动", "${songs.size - n} could not be moved"))
                main.refreshLibrary()
            }
        }) { Text(tr("移到废纸篓", "Move to trash"), color = Danger) } },
        dismissButton = { TextButton({ onClose(false) }) { Text(tr("取消", "Cancel")) } })
}
