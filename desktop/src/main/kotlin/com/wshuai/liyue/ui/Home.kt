package com.wshuai.liyue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.*
import com.wshuai.liyue.player.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Search, with suggestions and results, and below it what to listen to when nothing is typed. */
@Composable
internal fun HomeScreen(main: MainViewModel, web: DiscoveryVM) {
    val query by main.query.collectAsState()
    val search by main.search.collectAsState()
    val history by main.history.collectAsState()
    var online by remember { mutableStateOf(false) }
    var bulk by remember { mutableStateOf(false) }
    val webResult by web.result.collectAsState()
    val webBusy by web.busy.collectAsState()
    val asked by main.shared.collectAsState()
    LaunchedEffect(asked) { if (asked > 0) { online = false; web.clear() } }
    val go = { text: String -> if (online) { main.query.value = text; web.search(text, DiscoveryMode.PRO, "", openOnly = true) } else main.runSearch(text) }

    Column(Modifier.fillMaxSize().padding(start = 20.dp, top = 18.dp, end = 8.dp)) {
        Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                query, { if (online) main.query.value = it else main.editQuery(it) },
                Modifier.weight(1f).onPreviewKeyEvent { e ->
                    if (e.key == Key.Enter && e.type == KeyEventType.KeyDown && query.isNotBlank()) { go(query); true } else false
                },
                placeholder = { Text(if (online) tr("描述想找的歌，例如：仙侠动画的片尾曲", "Describe a song, e.g. ending theme of a fantasy show") else tr("歌名、歌手，或粘贴链接（YouTube、哔哩哔哩、网易云、QQ 音乐等）", "Song, artist, or a link from YouTube, Bilibili, NetEase, QQ Music and others"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                trailingIcon = { if (query.isNotEmpty()) Act(Icons.Filled.Close, tr("清空", "Clear")) { main.editQuery(""); web.clear() } },
            )
            Button({ go(query) }, enabled = query.isNotBlank()) { Text(tr("搜索", "Search")) }
            FilterChip(online, { online = !online; main.editQuery(query); web.clear() }, { Text(tr("网页搜索", "Web search")) })
        }
        when {
            online && (webBusy || webResult != null) -> WebResults(main, webResult, webBusy) { online = false; web.clear(); main.runSearch(it) }
            !online && (search.loading || search.result != null || search.error != null) -> Results(main, search, go)
            else -> Start(main, web, history, { go(it) }, { bulk = true })
        }
    }
    if (bulk) BulkDialog(main) { bulk = false }
}

@Composable
private fun Results(main: MainViewModel, ui: SearchUi, go: (String) -> Unit) {
    val app = App.instance
    val selected by main.selected.collectAsState()
    val have by main.downloaded.collectAsState()
    val currentId by PlayerConnection.currentId.collectAsState()
    val waiting by app.prepStatus.collectAsState()
    if (ui.loading) return Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(30.dp)); Hint(waiting ?: tr("正在搜索…", "Searching…"))
    }
    ui.error?.let { return Hint(it) }
    val tracks = ui.result?.tracks.orEmpty()
    if (tracks.isEmpty()) return Hint(tr("没有找到，换个说法试试", "Nothing found, try other words"))
    Heading(ui.result!!.title) {
        if (selected.isEmpty() && ui.result.collection != null) TextButton({ main.download(tracks); Notices.show(tr("已加入下载", "Added to downloads")) }) { Text(tr("全部下载", "Download all")) }
        if (selected.isNotEmpty()) Button({ main.downloadSelected(); Notices.show(tr("已加入下载", "Added to downloads")) }) { Text(tr("下载所选 ${selected.size} 首", "Download ${selected.size}")) }
        TextButton({ main.toggleAll() }) { Text(tr("全选", "Select all")) }
        TextButton({ PlayerConnection.playStreams(app, tracks.mapNotNull { it.stream() }) }, enabled = tracks.any { it.url != null }) { Text(tr("全部播放", "Play all")) }
    }
    val sites = remember(tracks) { tracks.map { it.site }.distinct() }
    var site by remember(ui.result.title) { mutableStateOf<String?>(null) }
    if (sites.size > 1) Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf<String?>(null) + sites).forEach { s -> FilterChip(site == s, { site = s }, { Text(s ?: tr("全部", "All")) }) }
    }
    ScrollList(Modifier.fillMaxSize()) {
        items(if (site == null) tracks else tracks.filter { it.site == site }, key = { it.id }) { t ->
            val there = libraryKey(t.fileName) in have
            val hint = versionHint(t.title)?.let(::label)
            SongRow(t.title, listOfNotNull(t.artist.ifBlank { null }, t.site.takeIf { site == null && sites.size > 1 }, hint).joinToString(" · "), t.thumbnail?.let(::secure), formatDuration(t.durationSec),
                t.url != null && currentId == streamMediaId(t.url), {
                    // In a list the songs after it follow.
                    if (ui.result.collection == null || t.url == null) main.listen(t, there)
                    else tracks.filter { it.url != null }.let { all -> PlayerConnection.playStreams(app, all.mapNotNull { it.stream() }, all.indexOf(t)) }
                }, t.id in selected,
                leading = { Checkbox(t.id in selected, { main.toggle(t.id) }, Modifier.size(30.dp)) },
                menu = { onlineChoices(main, t, there, onArtist = go) + selectChoice(t.id in selected) { main.toggle(t.id) } }) {
                if (there) Icon(Icons.Filled.CheckCircle, tr("已下载", "Downloaded"), Modifier.padding(7.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
                else Act(Icons.Filled.Download, tr("下载", "Download")) { main.download(listOf(t)); Notices.show(tr("已加入下载", "Added to downloads")) }
                if (t.hasVideo) Act(Icons.Filled.Videocam, tr("下载 MP4 视频", "Download MP4 video")) { saveVideo(t) }
                if (t.url != null) Act(Icons.AutoMirrored.Filled.PlaylistAdd, tr("加入队列", "Add to queue")) { PlayerConnection.addStreams(app, listOfNotNull(t.stream())) }
            }
        }
    }
}

internal val Track.hasVideo get() = source != Source.ARCHIVE && !SoundCloud.owns(url.orEmpty())

internal fun saveVideo(t: Track) {
    DownloadQueue.enqueue(App.instance, listOf(t), videoQuality(App.instance), null)
    Notices.show(tr("已加入下载（MP4 视频）", "Added to downloads (MP4 video)"))
}

internal fun Track.stream() = url?.takeIf { source != Source.ARCHIVE }?.let { rememberPicture(it, thumbnail); SecondSource.note(this); StreamItem(title, artist, it) }

/** Searches from any page; the results show on the first one. */
internal fun MainViewModel.lookFor(text: String) { shared.value++; runSearch(text) }

/** Plays a result: the saved copy when there is one, else straight from its page. */
internal fun MainViewModel.listen(t: Track, there: Boolean) {
    val item = t.stream()
    when {
        there -> playDownloadedTrack(t)
        item != null -> PlayerConnection.playStreams(App.instance, listOf(item))
        // A Spotify song has no address of its own: play the best match on YouTube.
        else -> { query.value = t.youtubeQuery; runSearch(t.youtubeQuery) }
    }
}

@Composable
private fun WebResults(main: MainViewModel, result: DiscoveryResult?, busy: Boolean, onArtist: (String) -> Unit) {
    if (busy) return Hint(tr("正在搜索网页…", "Searching the web…"))
    val rows = result?.rows.orEmpty()
    val currentId by PlayerConnection.currentId.collectAsState()
    Heading(tr("可以播放的网页结果", "Playable web results")) { Text(result?.info.orEmpty(), color = Muted, style = MaterialTheme.typography.bodySmall) }
    if (rows.isEmpty()) return Hint(result?.info.orEmpty())
    ScrollList(Modifier.fillMaxSize()) {
        items(rows, key = { it.identity }) { p ->
            val item = StreamItem(p.title, "", p.link)
            SongRow(p.title, p.source, streamThumbnail(p.link), "", currentId == streamMediaId(p.link), { PlayerConnection.playStreams(App.instance, listOf(item)) },
                menu = { onlineChoices(main, Track(p.title, url = p.link), there = false, onArtist = onArtist) }) {
                Act(Icons.Filled.Download, tr("下载", "Download")) { main.download(listOf(Track(p.title, url = p.link))); Notices.show(tr("已加入下载", "Added to downloads")) }
                Act(Icons.Filled.Videocam, tr("下载 MP4 视频", "Download MP4 video")) { saveVideo(Track(p.title, url = p.link)) }
                Act(Icons.AutoMirrored.Filled.PlaylistAdd, tr("加入队列", "Add to queue")) { PlayerConnection.addStreams(App.instance, listOf(item)) }
            }
        }
    }
}

@Composable
private fun Start(main: MainViewModel, web: DiscoveryVM, history: List<String>, go: (String) -> Unit, onBulk: () -> Unit) {
    val app = App.instance
    val library by main.library.collectAsState()
    val have by main.downloaded.collectAsState()
    val radio by ListenRadio.status.collectAsState()
    val radioOn by ListenRadio.active.collectAsState()
    val working by ListenRadio.working.collectAsState()
    val bulkStatus = BulkDownload.status.collectAsState().value
    val finished by DownloadQueue.items.collectAsState()
    // Plain values, see ScrollList.
    val chart = produceState(Charts.latest) {
        withContext(Dispatchers.Default) { while (true) { Charts.load(app) { value = it }; delay(30 * 60_000L) } }
    }.value
    val shelf = produceState(emptyList<LocalTrack>(), library, finished.size) {
        val songs = library.orEmpty()
        value = withContext(Dispatchers.Default) {
            val refs = songs.map { it.toRef() }
            val lists = smartLists(refs, songs.map { it.dateAdded }, runCatching { PlayStats.load(app) }.getOrDefault(emptyList()), System.currentTimeMillis())
            (lists[SmartKind.RECENT].orEmpty().take(6) + lists[SmartKind.MOST].orEmpty().take(6) + lists[SmartKind.ADDED].orEmpty()).distinct().take(14).map { songs[it] }
        }
    }.value
    val today = remember { LocalDate.now() }
    var deleting by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    TrashDialog(main, deleting) { deleting = emptyList() }
    ScrollList(Modifier.fillMaxSize().padding(top = 12.dp)) {
        if (history.isNotEmpty()) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history.take(12)) { h -> InputChip(false, { go(h) }, { Text(h, maxLines = 1) }, trailingIcon = { Icon(Icons.Filled.Close, tr("删除", "Remove"), Modifier.size(16.dp).clickable { main.forgetSearch(h) }) }) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(MaterialTheme.shapes.large)
                .background(Brush.horizontalGradient(listOf(Color(0xFF4F378B), Color(0xFF2A2440)))).padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("随便听听", "Radio"), style = MaterialTheme.typography.headlineSmall)
                    Text(radio ?: if (radioOn) tr("正在播放为你挑的歌", "Playing songs picked for you") else tr("按你常听的歌手和作品，一直放新歌", "Endless new songs based on what you listen to"),
                        color = Color(0xFFD5CBEA), style = MaterialTheme.typography.bodyMedium)
                }
                if (working) CircularProgressIndicator(Modifier.padding(end = 16.dp).size(22.dp), strokeWidth = 2.dp)
                OutlinedButton(onBulk, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEADDFF))) { Text(tr("批量下载", "Bulk download")) }   // the usual grey looks switched off here
                Spacer(Modifier.width(10.dp))
                Button({ if (radioOn) ListenRadio.stop() else startRadio(main, web) }) { Text(if (radioOn) tr("停止", "Stop") else tr("开始听", "Start")) }
            }
        }
        bulkStatus?.let { s -> item {
            Row(Modifier.padding(start = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(s, Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.bodySmall)
                TextButton({ BulkDownload.stop() }) { Text(tr("停止", "Stop")) }
            }
        } }
        if (shelf.isNotEmpty()) {
            item { Heading(tr("继续听", "Keep listening")) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(shelf, key = { _, t -> t.id }) { i, t ->
                        MenuArea({ songChoices(t, go) { deleting = listOf(it) } }) { open ->
                            Column(Modifier.clip(MaterialTheme.shapes.medium).combinedClickable(onLongClick = open) { main.play(shelf, i) }.padding(8.dp).width(132.dp)) {
                                Cover(t.id.toString(), 132.dp, corner = 12.dp)
                                Text(t.title, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Muted)
                            }
                        }
                    }
                }
            }
        }
        item {
            Heading(tr("各平台榜单", "Charts of other services"))
            FlowRow(Modifier.padding(start = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { publicLists().forEach { (name, link) -> AssistChip({ main.openList(link, name) }, { Text(name) }) } }
        }
        if (chart.isNotEmpty()) {
            item { Heading(tr("热门歌曲", "Top songs")) { Text(tr("Apple Music 台湾榜", "Apple Music, Taiwan"), Modifier.padding(end = 10.dp), color = Muted, style = MaterialTheme.typography.bodySmall) } }
            items(chart, key = { "c${it.rank}" }) { c ->
                val there = have.contains(libraryKey("${c.artist} - ${c.name}")) || have.contains(libraryKey(c.name))
                SongRow(c.name, c.artist, c.artwork.ifBlank { null }, if (c.isNew(today)) tr("新歌", "New") else "", false, { go(c.query) },
                    leading = { Text("${c.rank}", Modifier.width(30.dp), color = Muted, style = MaterialTheme.typography.titleSmall) }, menu = { chartChoices(main, c, go) }) {
                    if (there) Icon(Icons.Filled.CheckCircle, tr("已下载", "Downloaded"), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

private fun startRadio(main: MainViewModel, web: DiscoveryVM) {
    val app = App.instance
    val library = main.library.value.orEmpty()
    val have = main.downloaded.value
    ListenRadio.open(app, library) { seed, ticket ->
        web.searchRadio(seed, DiscoveryMode.PRO, LISTEN_OBJECTIVE) { found ->
            ListenRadio.offer(ticket, app, found.rows, have, library, main.quality.value) {
                Notices.show(found.info.takeIf { found.rows.isEmpty() && it.isNotBlank() } ?: tr("这次没找到新歌，再点一次换个方向", "No new songs this time. Try again for something else"))
            }
        }
    }
}

@Composable
private fun BulkDialog(main: MainViewModel, onClose: () -> Unit) {
    var words by remember { mutableStateOf("") }
    var each by remember { mutableStateOf(5) }
    val list = bulkKeywords(words)
    AlertDialog(onClose, title = { Text(tr("批量下载", "Bulk download")) }, text = {
        Column(Modifier.width(440.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth().height(180.dp), label = { Text(tr("歌手、作品或歌名，每行一个", "Artists, shows or songs, one per line")) })
            Text(tr("每个关键词下载几首", "Songs per keyword"), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(3, 5, 10, 20).forEach { n -> FilterChip(each == n, { each = n }, { Text("$n") }) } }
            Text(tr("最多 ${list.size * each} 首，已有的会跳过", "Up to ${list.size * each} songs; ones you have are skipped") + " · ≈ ${estimateMb(list.size * each, main.quality.value)} MB", color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = {
        Button({
            BulkDownload.start(App.instance, list, each, main.quality.value, main.downloaded.value, main.library.value.orEmpty())
            onClose()
        }, enabled = list.isNotEmpty() && !BulkDownload.running) { Text(tr("开始下载", "Download")) }
    }, dismissButton = { TextButton(onClose) { Text(tr("取消", "Cancel")) } })
}
