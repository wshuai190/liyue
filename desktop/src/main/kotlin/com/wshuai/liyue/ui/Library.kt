package com.wshuai.liyue.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.*
import com.wshuai.liyue.ai.*
import com.wshuai.liyue.player.*
import java.text.Collator
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val STARRED = "★"
private fun length(ms: Long) = formatDuration((ms / 1000).toInt())

/** Everything a right-click on a library song offers. */
@Composable
internal fun songMenu(main: MainViewModel, t: LocalTrack, onDelete: (LocalTrack) -> Unit): List<Pair<String, () -> Unit>> {
    val app = App.instance
    val lists by PlaylistStore.state.collectAsState()
    val starred = Favourites.isStarred(app, t.uri.toString())
    return listOf(
        tr("下一首播放", "Play next") to { PlayerConnection.playNext(app, t) },
        tr("加入队列", "Add to queue") to { PlayerConnection.addToQueue(app, t) },
        (if (starred) tr("取消收藏", "Remove from favourites") else tr("收藏", "Add to favourites")) to { Favourites.toggle(app, t.uri.toString()); Unit },
    ) + lists.take(12).map { p ->
        tr("添加到「${p.name}」", "Add to “${p.name}”") to { PlaylistStore.update(app) { l -> addToPlaylist(l, p.id, t.toRef()) }; Notices.show(tr("已添加", "Added")) }
    } + listOf(
        tr("在文件夹中显示", "Show in folder") to { runCatching { java.awt.Desktop.getDesktop().let { d -> if (d.isSupported(java.awt.Desktop.Action.BROWSE_FILE_DIR)) d.browseFileDirectory(t.file) else d.open(t.file.parentFile) } }; Unit },
        tr("移到废纸篓", "Move to trash") to { onDelete(t) },
    )
}

@Composable
internal fun LibraryScreen(main: MainViewModel) {
    val app = App.instance
    val scope = rememberCoroutineScope()
    val library by main.library.collectAsState()
    val stars by Favourites.stars(app).collectAsState()
    val currentId by PlayerConnection.currentId.collectAsState()
    val prefs = remember { app.getSharedPreferences("local_music", 0) }
    var sort by remember { mutableStateOf(LibrarySort.of(prefs.getString("sort", null))) }
    var filter by remember { mutableStateOf("") }
    var group by remember { mutableStateOf<String?>(null) }
    var spec by remember { mutableStateOf<LibraryFilterSpec?>(null) }
    var asking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    val all = library ?: return Hint(tr("正在读取曲库…", "Reading your library…"))
    val groups = rememberLibraryWork(all, "groups ${I18n.english}") { libraryGroups(all) }.orEmpty()
    val choice = listOf(filter, group, spec, sort)
    val found = produceState(LibraryWork.ready<List<LocalTrack>>(all, "by $sort")?.takeIf { filter.isBlank() && group == null && spec == null }?.let { choice to it },
        all, choice, if (group == STARRED) stars else null) { value = choice to librarySongs(all, filter, group, spec, sort, stars) }.value
    val shown = found?.second.orEmpty()
    val list = rememberLazyListState()
    // A list stays with the song at its top when others come in above it; another choice begins at the beginning.
    remember(found?.first) { list.requestScrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 8.dp)) {
        Heading(tr("曲库", "Library")) {
            Text(tr("${all.size} 首 · ", "${all.size} songs · ") + formatBytes(all.sumOf { it.sizeBytes }), color = Muted, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(8.dp))
            Act(Icons.Filled.Refresh, tr("重新扫描", "Scan again")) { main.refreshLibrary() }
            Act(Icons.Filled.FolderOpen, tr("打开音乐文件夹", "Open music folder")) { Storage.root(app).let { it.mkdirs(); runCatching { java.awt.Desktop.getDesktop().open(it) } } }
        }
        Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(filter, { filter = it; spec = null }, Modifier.weight(1f), singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                placeholder = { Text(if (AiEngine.configured(app)) tr("筛选，或写一句话让 AI 挑歌", "Filter, or describe what you want and let AI pick") else tr("筛选歌名、歌手、专辑", "Filter by title, artist or album"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (filter.isNotEmpty()) Act(Icons.Filled.Close, tr("清空", "Clear")) { filter = ""; spec = null } })
            if (AiEngine.configured(app) && filter.isNotBlank()) OutlinedButton({
                asking = true
                scope.launch {
                    try { spec = requestFilter(filter) ?: null.also { Notices.show(tr("没听懂这句话，按关键词筛选", "Could not read that; filtering by words")) } }
                    catch (e: AiException) { Notices.show(e.message.orEmpty()) }
                    finally { asking = false }
                }
            }, enabled = !asking) { Text(if (asking) tr("AI 正在想…", "Thinking…") else tr("AI 挑歌", "Ask AI")) }
            Box {
                var open by remember { mutableStateOf(false) }
                TextButton({ open = true }) { Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp)); Text(" " + sort.label) }
                DropdownMenu(open, { open = false }) { LibrarySort.entries.forEach { s -> DropdownMenuItem({ Text(s.label) }, { sort = s; open = false; prefs.edit().putString("sort", s.name).apply() }) } }
            }
            FilledTonalButton({ main.play(shown, shuffle = true) }, enabled = shown.isNotEmpty()) { Icon(Icons.Filled.Shuffle, null, Modifier.size(18.dp)); Text(tr(" 随机播放", " Shuffle")) }
        }
        LazyRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(group == null, { group = null }, { Text(tr("全部", "All")) }) }
            item { FilterChip(group == STARRED, { group = if (group == STARRED) null else STARRED }, { Text(tr("收藏", "Favourites")) }) }
            items(groups) { (name, n) -> FilterChip(group == name, { group = if (group == name) null else name }, { Text("${label(name)} $n") }) }
        }
        if (selected.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("已选 ${selected.size} 首", "${selected.size} selected"), Modifier.weight(1f).padding(start = 10.dp))
            TextButton({ selected = shown.map { it.id }.toSet() }) { Text(tr("全选", "Select all")) }
            TextButton({ val s = selected; main.play(shown.filter { it.id in s }); selected = emptySet() }) { Text(tr("播放", "Play")) }
            TextButton({ val s = selected; deleting = all.filter { it.id in s } }) { Text(tr("移到废纸篓", "Move to trash"), color = Danger) }
            TextButton({ selected = emptySet() }) { Text(tr("取消", "Cancel")) }
        }
        if (all.isEmpty()) Hint(tr("还没有歌。去「发现」下载，或把音乐文件放进音乐文件夹。", "No songs yet. Download some in Discover, or put music files in the music folder."))
        else if (found != null && shown.isEmpty()) Hint(tr("没有符合的歌", "No matching songs"))
        ScrollList(Modifier.fillMaxSize(), list) {
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                val star = t.uri.toString() in stars
                SongRow(t.title, listOfNotNull(t.artist.ifBlank { null }, t.album, if (t.isVideo) tr("视频", "Video") else null).joinToString(" · "), t.id.toString(), length(t.durationMs),
                    currentId == t.id.toString(), { if (selected.isEmpty()) main.play(shown, i) else selected = selected.flip(t.id) }, t.id in selected,
                    menu = listOf(tr("选择", "Select") to { selected = selected.flip(t.id) }) + songMenu(main, t) { deleting = listOf(it) }) { hovered ->
                    if (hovered) Act(Icons.AutoMirrored.Filled.PlaylistAdd, tr("加入队列", "Add to queue")) { PlayerConnection.addToQueue(app, t) }
                    if (hovered || star) Act(if (star) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, tr("收藏", "Favourite"), tint = if (star) MaterialTheme.colorScheme.primary else Muted) { Favourites.toggle(app, t.uri.toString()) }
                }
            }
        }
    }
    if (deleting.isNotEmpty()) AlertDialog({ deleting = emptyList() }, title = { Text(tr("移到废纸篓？", "Move to trash?")) },
        text = { Text(if (deleting.size == 1) deleting[0].title else tr("共 ${deleting.size} 首，可以从系统废纸篓恢复。", "${deleting.size} songs. You can restore them from the system trash.")) },
        confirmButton = { TextButton({
            val doomed = deleting
            deleting = emptyList(); selected = emptySet()
            scope.launch {
                val n = withContext(Dispatchers.IO) { LocalLibrary.trash(doomed) }
                Notices.show(if (n == doomed.size) tr("已移到废纸篓", "Moved to trash") else tr("${doomed.size - n} 首没能移动", "${doomed.size - n} could not be moved"))
                main.refreshLibrary()
            }
        }) { Text(tr("移到废纸篓", "Move to trash"), color = Danger) } },
        dismissButton = { TextButton({ deleting = emptyList() }) { Text(tr("取消", "Cancel")) } })
}

/** The library in the order of [sort], of which only what fits the other choices. */
private suspend fun librarySongs(all: List<LocalTrack>, filter: String, group: String?, spec: LibraryFilterSpec?, sort: LibrarySort, stars: Set<String>): List<LocalTrack> = withContext(Dispatchers.Default) {
    fun ordered(plays: List<Int> = emptyList()) = sortedPositions(all.map { it.toSortRow() }, sort, Collator.getInstance(Locale.CHINA)::compare, plays).map(all::get)
    // How often songs were played changes while the library does not.
    val rows = if (sort == LibrarySort.PLAYS) ordered(playCounts(all.map { it.toRef() }, PlayStats.load(App.instance))) else LibraryWork.get(all, "by $sort") { ordered() }
    val terms = libraryTerms(filter)
    val asked = spec?.let { s -> applyFilter(s, all.map { TrackInfo(it.title, it.artist, it.album, it.folder, it.durationMs) }).mapTo(HashSet()) { all[it].id } }
    val keys = if (terms.isEmpty() || asked != null) emptyMap() else LibraryWork.get(all, "keys") { all.associate { it.id to localSearchKey("${it.title} ${it.artist} ${it.album.orEmpty()} ${it.fileName}") } }
    if (asked == null && group == null && terms.isEmpty()) rows else rows.filter { t ->
        (asked == null || t.id in asked) && (group == null || (if (group == STARRED) t.uri.toString() in stars else inGroup(t, group))) &&
            (asked != null || terms.all { it in keys.getValue(t.id) })
    }
}

private fun Set<Long>.flip(id: Long) = if (id in this) this - id else this + id

// ---------------------------------------------------------------------- playlists

@Composable
internal fun PlaylistsScreen(main: MainViewModel) {
    val app = App.instance
    val lists = PlaylistStore.state.collectAsState().value
    val library = main.library.collectAsState().value.orEmpty()
    val currentId by PlayerConnection.currentId.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<Playlist?>(null) }
    val smart by produceState(emptyMap<SmartKind, List<Int>>(), library) {
        value = withContext(Dispatchers.IO) { smartLists(library.map { it.toRef() }, library.map { it.dateAdded }, PlayStats.load(app), System.currentTimeMillis()) }
    }
    val index = remember(library) { RefIndex(library.map { it.toRef() }) }
    val own = lists.firstOrNull { it.id == open }
    val kind = SmartKind.entries.firstOrNull { it.name == open }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 8.dp)) {
        if (own == null && kind == null) {
            Heading(tr("歌单", "Playlists")) { FilledTonalButton({ naming = Playlist("", "") }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text(tr(" 新建歌单", " New playlist")) } }
            ScrollList(Modifier.fillMaxSize()) {
                items(lists, key = { it.id }) { p ->
                    val first = p.entries.firstNotNullOfOrNull(index::find)?.let { library[it].id.toString() }
                    ListRow(p.name, tr("${p.entries.size} 首", "${p.entries.size} songs"), first) { open = p.id }
                }
                item { Heading(tr("自动歌单", "Automatic")) }
                items(SmartKind.entries) { k -> ListRow(k.label, tr("${smart[k].orEmpty().size} 首", "${smart[k].orEmpty().size} songs"), smart[k]?.firstOrNull()?.let { library.getOrNull(it)?.id?.toString() }) { open = k.name } }
            }
        } else {
            // A song that is not in the library any more stays in its playlist, greyed out.
            val rows: List<Pair<TrackRef?, LocalTrack?>> = own?.entries?.map { it to index.find(it)?.let(library::getOrNull) } ?: smart[kind].orEmpty().mapNotNull(library::getOrNull).map { null to it }
            val playable = rows.mapNotNull { it.second }
            Row(Modifier.padding(top = 14.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Act(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back")) { open = null }
                Text(own?.name ?: kind!!.label, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                if (own != null) {
                    Act(Icons.Filled.Edit, tr("改名", "Rename")) { naming = own }
                    Act(Icons.Filled.Delete, tr("删除歌单", "Delete playlist")) { PlaylistStore.update(app) { deletePlaylist(it, own.id) }; open = null; Notices.show(tr("歌单已删除，歌曲文件还在", "Playlist deleted; the songs are kept")) }
                }
                FilledTonalButton({ main.play(playable, shuffle = true) }, enabled = playable.isNotEmpty()) { Text(tr("随机", "Shuffle")) }
                Spacer(Modifier.width(8.dp))
                Button({ main.play(playable) }, enabled = playable.isNotEmpty()) { Text(tr("播放", "Play")) }
            }
            if (rows.isEmpty()) Hint(if (own != null) tr("在曲库里右键点歌曲，就能加到这里", "Right-click a song in the library to add it here") else tr("这里还没有歌", "No songs here yet"))
            ScrollList(Modifier.fillMaxSize().padding(top = 8.dp)) {
                itemsIndexed(rows) { i, (ref, t) ->
                    SongRow(t?.title ?: ref!!.title, t?.artist ?: tr("文件不在曲库里", "File is not in the library"), t?.id?.toString(), t?.let { length(it.durationMs) }.orEmpty(),
                        t != null && currentId == t.id.toString(), { if (t != null) main.play(playable, playable.indexOf(t)) }) { hovered ->
                        if (hovered && own != null && ref != null) {
                            Act(Icons.Filled.KeyboardArrowUp, tr("上移", "Move up"), i > 0) { PlaylistStore.update(app) { moveInPlaylist(it, own.id, i, -1, ref) } }
                            Act(Icons.Filled.KeyboardArrowDown, tr("下移", "Move down"), i < rows.lastIndex) { PlaylistStore.update(app) { moveInPlaylist(it, own.id, i, 1, ref) } }
                            Act(Icons.Filled.Close, tr("移出歌单", "Remove")) { PlaylistStore.update(app) { removeFromPlaylist(it, own.id, i, ref) } }
                        }
                    }
                }
            }
        }
    }
    naming?.let { p ->
        var name by remember(p) { mutableStateOf(p.name) }
        AlertDialog({ naming = null }, title = { Text(if (p.id.isEmpty()) tr("新建歌单", "New playlist") else tr("改名", "Rename")) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr("名称", "Name")) }) },
            confirmButton = { TextButton({
                PlaylistStore.update(app) { if (p.id.isEmpty()) createPlaylist(it, UUID.randomUUID().toString(), name) else renamePlaylist(it, p.id, name) }
                naming = null
            }, enabled = name.isNotBlank()) { Text(tr("保存", "Save")) } },
            dismissButton = { TextButton({ naming = null }) { Text(tr("取消", "Cancel")) } })
    }
}

@Composable
private fun ListRow(name: String, detail: String, cover: String?, onOpen: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(cover, 52.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, null, tint = Muted)
    }
