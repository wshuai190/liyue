package com.wshuai.liyue.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.label
import com.wshuai.liyue.player.Favourites
import com.wshuai.liyue.player.LibrarySort
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayStats
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlaylistStore
import com.wshuai.liyue.player.addToPlaylist
import com.wshuai.liyue.player.createPlaylist
import com.wshuai.liyue.player.duplicateIndexes
import com.wshuai.liyue.player.formatBytes
import com.wshuai.liyue.player.inGroup
import com.wshuai.liyue.player.libraryGroups
import com.wshuai.liyue.player.libraryTerms
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.playCounts
import com.wshuai.liyue.player.rememberLibraryWork
import com.wshuai.liyue.player.sortedPositions
import com.wshuai.liyue.player.toRef
import com.wshuai.liyue.player.toSortRow
import com.wshuai.liyue.tr
import java.text.Collator
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.libraryPrefs() = getSharedPreferences("local_music", Context.MODE_PRIVATE)

/** English only: "1 song", "2 songs". */
internal fun pluralText(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

/** "3 首" or "3 songs". */
internal fun songsText(n: Int) = tr("$n 首", pluralText(n, "song"))

/** What the library page shows: its songs, or one of the pages behind its buttons. */
private enum class Shelf { SONGS, PLAYLISTS, WORKS, BROWSE, STATS }

/** Everything already downloaded to this phone — plays without internet. */
@Composable
internal fun LibraryTab(vm: MainViewModel, onSettings: () -> Unit) {
    val library by vm.library.collectAsStateWithLifecycle()
    val desk = LocalSongDesk.current
    LaunchedEffect(Unit) { vm.refreshLibrary() }
    val access = rememberAudioAccess(vm::refreshLibrary)
    var shelf by rememberSaveable { mutableStateOf(Shelf.SONGS) }
    val list = rememberLazyListState()
    val all = library.orEmpty()
    val play: (List<LocalTrack>, Int) -> Unit = { songs, start -> vm.play(songs, start) }
    val back = { shelf = Shelf.SONGS }
    when (shelf) {
        Shelf.PLAYLISTS -> PlaylistsScreen(all, play, back)
        Shelf.WORKS -> WorksScreen(all, play, desk::search, back)
        Shelf.BROWSE -> BrowseScreen(all, play, back)
        Shelf.STATS -> StatsScreen(all, play, back)
        Shelf.SONGS -> when {
            library == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
            all.isEmpty() -> Column(Modifier.fillMaxSize()) {
                PageHeader(tr("曲库", "Library"), null, onSettings)
                EmptyLibrary(access, onRefresh = vm::refreshLibrary, onLists = { shelf = Shelf.PLAYLISTS })
            }
            else -> LibraryContent(vm, all, access, list, onSettings) { shelf = it }
        }
    }
}

/** Runs [compute] off the main thread. Null until the value for exactly these [keys] is ready. */
@Composable
private fun <T : Any> rememberAsync(vararg keys: Any?, compute: () -> T): T? {
    val state = remember(*keys) { mutableStateOf<T?>(null) }
    LaunchedEffect(state) { state.value = withContext(Dispatchers.Default) { compute() } }
    return state.value
}

@Composable
private fun LibraryContent(vm: MainViewModel, all: List<LocalTrack>, access: AudioAccess, list: LazyListState, onSettings: () -> Unit, onShelf: (Shelf) -> Unit) {
    val ctx = LocalContext.current
    val desk = LocalSongDesk.current
    val prefs = ctx.libraryPrefs()
    val scope = rememberCoroutineScope()
    val playingId = rememberPlayingId()
    val stars by Favourites.stars(ctx).collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var onlyStars by rememberSaveable { mutableStateOf(false) }
    var onlyDupes by rememberSaveable { mutableStateOf(false) }
    var group by rememberSaveable { mutableStateOf("") }
    var sort by remember { mutableStateOf(LibrarySort.of(prefs.getString("sort", null))) }

    // Regex-heavy work over the whole library; the chips appear when it is done.
    val groups = rememberLibraryWork(all, "groups") { libraryGroups(all) }
    // Extra copies of songs that are on the phone more than once (the largest file is kept).
    val dupes = rememberLibraryWork(all, "copies") {
        duplicateIndexes(all.map { Triple(it.title, it.artist, it.sizeBytes) }).map { all[it].id }.toSet()
    }
    val searchKeys = rememberSearchKeys(all)
    val groupIds = rememberAsync(all, group) {
        if (group.isEmpty()) emptySet() else all.filter { inGroup(it, group) }.map { it.id }.toSet()
    }
    LaunchedEffect(groups, dupes) {
        if (group.isNotEmpty() && groups != null && groups.none { it.first == group }) group = ""
        if (dupes != null && dupes.isEmpty()) onlyDupes = false
    }

    // Keeps the former order until the new one is ready, so the list does not jump back and forth.
    val order by produceState<List<Long>?>(null, all, sort) {
        value = if (sort == LibrarySort.ADDED) null else withContext(Dispatchers.IO) {
            val plays = if (sort == LibrarySort.PLAYS) playCounts(all.map { it.toRef() }, PlayStats.load(ctx)) else emptyList()
            val collator = Collator.getInstance(Locale.CHINA)
            sortedPositions(all.map { it.toSortRow() }, sort, { a, b -> collator.compare(a, b) }, plays).map { all[it].id }
        }
    }
    val ordered = remember(all, sort, order) {
        val ids = order
        if (sort == LibrarySort.ADDED || ids == null) all else {
            val byId = all.associateBy { it.id }
            val known = ids.toSet()
            ids.mapNotNull { byId[it] } + all.filter { it.id !in known }
        }
    }
    val waiting = (onlyDupes && dupes == null) || (group.isNotEmpty() && groupIds == null)
    val tracks = remember(ordered, query, if (onlyStars) stars else null, group, groupIds, onlyDupes, dupes, searchKeys) {
        val terms = libraryTerms(query)
        ordered.filter { t ->
            (!onlyStars || t.uri.toString() in stars) &&
                (group.isEmpty() || groupIds?.contains(t.id) == true) &&
                (!onlyDupes || dupes?.contains(t.id) == true) &&
                (terms.isEmpty() || (searchKeys?.get(t.id) ?: searchKey(t)).let { key -> terms.all { it in key } })
        }
    }

    // Starts over whenever the library or the filters change: only songs in view can be acted on.
    var selected by remember(all, query, onlyStars, group, onlyDupes) { mutableStateOf(emptySet<Long>()) }
    val picked = remember(tracks, selected) { if (selected.isEmpty()) emptyList() else tracks.filter { it.id in selected } }
    val selecting = picked.isNotEmpty()
    BackHandler(enabled = searching) { searching = false; query = "" }
    BackHandler(enabled = selecting) { selected = emptySet() }

    var asking by remember { mutableStateOf(false) }
    if (asking) AskLibraryDialog(all, onPlay = { vm.play(it) }, onDismiss = { asking = false })
    // AI clean-up of messy titles, for the tracks currently listed; only offered when a key is set.
    var cleaning by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    if (cleaning.isNotEmpty()) CleanLibraryTitlesDialog(cleaning, onApply = { track, clean ->
        val now = com.wshuai.liyue.player.SongTags(
            clean.song ?: track.title, clean.singer ?: track.artist, clean.work ?: track.album.orEmpty())
        // Files that need the system's permission are left for the single-track tag editor.
        com.wshuai.liyue.player.TagWriter.write(ctx, track.uri, now) is com.wshuai.liyue.player.TagWriteResult.Saved
    }, onDismiss = { cleaning = emptyList(); vm.refreshLibrary() })
    var adding by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    if (adding.isNotEmpty()) {
        val songs = adding
        AddManyDialog(songs.size, onDismiss = { adding = emptyList() }) { id, name, isNew ->
            adding = emptyList()
            selected = emptySet()
            scope.launch {
                val added = withContext(Dispatchers.IO) { addAll(ctx, songs, id, if (isNew) name else null) }
                val skipped = songs.size - added
                val text = tr("已加入「$name」$added 首" + if (skipped > 0) "，$skipped 首已在里面" else "",
                    "Added ${songsText(added)} to “$name”" + if (skipped > 0) ", $skipped already there" else "")
                Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val mix = rememberMix(all)
    val size = remember(tracks) { formatBytes(tracks.sumOf { it.sizeBytes }) }

    Column(Modifier.fillMaxSize()) {
        PageHeader(tr("曲库", "Library"), "${songsText(tracks.size)} · $size", onSettings) {
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                Icon(Icons.Filled.Search, tr("搜索曲库", "Search your library"), tint = if (searching) Accent else MaterialTheme.colorScheme.onSurface)
            }
            SortMenu(sort, onSort = { sort = it; prefs.edit().putString("sort", it.name).apply() }, onRefresh = vm::refreshLibrary)
        }
        if (searching) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
            SearchField(query, { query = it }, tr("搜歌名、歌手或专辑", "Song, artist or album"), Modifier.padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus))
        }
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = LocalDockSpace.current + if (selecting) 148.dp else 12.dp)) {
            if (!searching) item(key = "shelves") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShelfButton(Icons.AutoMirrored.Filled.PlaylistPlay, tr("歌单", "Playlists")) { onShelf(Shelf.PLAYLISTS) }
                    ShelfButton(Icons.Filled.Person, tr("歌手专辑", "Artists")) { onShelf(Shelf.BROWSE) }
                    ShelfButton(Icons.Filled.LibraryMusic, tr("作品", "Works")) { onShelf(Shelf.WORKS) }
                    ShelfButton(Icons.Filled.GraphicEq, tr("听歌回顾", "Stats")) { onShelf(Shelf.STATS) }
                }
            }
            item(key = "filters") {
                // Automatic categories: by kind of music first, then by artist.
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = group.isEmpty() && !onlyStars && !onlyDupes, onClick = { group = ""; onlyStars = false; onlyDupes = false }, label = { Text(tr("全部", "All")) })
                    FilterChip(selected = onlyStars, onClick = { onlyStars = !onlyStars }, label = { Text(tr("收藏", "Favourites")) })
                    if (onlyDupes || !dupes.isNullOrEmpty()) FilterChip(selected = onlyDupes, onClick = { onlyDupes = !onlyDupes },
                        label = { Text(tr("重复 ${dupes?.size ?: "…"}", "Duplicates ${dupes?.size ?: "…"}"), color = if (onlyDupes) Color.Unspecified else Danger) })
                    groups.orEmpty().forEach { (name, count) ->
                        FilterChip(selected = group == name, onClick = { group = if (group == name) "" else name }, label = { Text("${label(name)} $count") })
                    }
                    AssistChip(onClick = { asking = true }, label = { Text(tr("一句话找歌", "Describe a song")) })
                    if (aiConfigured(ctx)) AssistChip(onClick = { cleaning = tracks }, label = { Text(tr("AI 整理标题", "AI title clean-up")) })
                }
            }
            if (onlyDupes) item(key = "dupes") {
                Text(tr("这些看起来是同一首歌多出来的副本（按歌名和歌手判断，每首保留体积最大的一份）。请先核对列表，长按一首选「多选」，确认后再删除。", "These look like extra copies of the same song, judged by title and artist; the largest file of each is kept. Check the list, then press and hold one and choose “Select several” to delete them."),
                    color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
            }
            if (!access.granted) item(key = "access") {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(tr("没有读取音乐的权限，现在只能看到本应用保存的歌曲。", "Without permission to read music, only songs saved by this app are shown."), color = Muted, style = MaterialTheme.typography.bodySmall)
                    AccessButton(access)
                }
            }
            if (tracks.isEmpty()) item(key = "none") {
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 24.dp)) {
                    if (waiting) CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center))
                    else Text(if (query.isBlank()) tr("长按一首歌，点「收藏」，就会出现在这里", "Press and hold a song and choose Favourite to see it here") else tr("曲库中没有匹配的歌曲", "No matching songs in your library"), color = Muted)
                }
            } else item(key = "play") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.play(tracks) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("全部播放", "Play all"), maxLines = 1)
                    }
                    FilledTonalIconButton(onClick = { vm.play(tracks, shuffle = true) }) { Icon(Icons.Filled.Shuffle, tr("随机播放", "Shuffle"), Modifier.size(20.dp)) }
                    if (mix.isNotEmpty() && group.isEmpty() && !onlyStars && !onlyDupes && query.isBlank()) TextButton(onClick = { vm.play(mix) }, Modifier.weight(1f, fill = false)) {
                        Text(tr("为你播放 · ", "For you · ") + mix.first().title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                fun toggle() { selected = if (t.id in selected) selected - t.id else selected + t.id }
                LocalSongLine(
                    t, playing = t.id.toString() == playingId, starred = t.uri.toString() in stars, checked = if (selecting) t.id in selected else null, folder = true,
                    onLong = { if (selecting) toggle() else desk.open(menuOf(t, onSelect = { toggle() })) },
                ) { if (selecting) toggle() else vm.play(tracks, i) }
            }
        }
    }
    if (selecting) Box(Modifier.fillMaxSize()) {
        val keys = picked.map { it.uri.toString() }.toSet()
        val liked = stars.containsAll(keys)
        SelectionTray(
            picked.size, everything = picked.size == tracks.size, starred = liked,
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = LocalDockSpace.current + 6.dp),
            onClose = { selected = emptySet() },
            onAll = { selected = if (picked.size == tracks.size) emptySet() else tracks.map { it.id }.toSet() },
            onPlay = { vm.play(picked); selected = emptySet() },
            onNext = { playNext(ctx, vm, picked); selected = emptySet() },
            onAdd = { adding = picked },
            onStar = { keys.filter { (it in stars) == liked }.forEach { Favourites.toggle(ctx, it) }; selected = emptySet() },
            onDelete = { desk.delete(picked) },
        )
    }
}

/** What a typed word is looked for in, for every song by its id. Shared by all pages that search the library. */
@Composable
internal fun rememberSearchKeys(library: List<LocalTrack>): Map<Long, String>? =
    rememberLibraryWork(library, "keys") { library.associate { it.id to searchKey(it) } }

private fun searchKey(t: LocalTrack) =
    localSearchKey(listOfNotNull(t.title, t.artist, t.album, t.folder).joinToString(" "))

/** Queues [tracks] after the current song, in their own order. */
private fun playNext(ctx: Context, vm: MainViewModel, tracks: List<LocalTrack>) {
    val now = PlayerConnection.state.value
    when {
        now.queue.isEmpty() -> vm.play(tracks)
        // Behind the last song both places are the same, and this also works when the queue has finished.
        now.index == now.queue.lastIndex -> tracks.forEach { PlayerConnection.addToQueue(ctx, it) }
        else -> tracks.asReversed().forEach { PlayerConnection.playNext(ctx, it) }
    }
}

/** Returns how many were new to the playlist. [newName] creates it first. Off the main thread. */
private fun addAll(ctx: Context, tracks: List<LocalTrack>, id: String, newName: String?): Int {
    var added = 0
    PlaylistStore.update(ctx) { lists ->
        val start = if (newName == null) lists else createPlaylist(lists, id, newName)
        val before = start.firstOrNull { it.id == id }?.entries?.size ?: 0
        val next = tracks.fold(start) { l, t -> addToPlaylist(l, id, t.toRef()) }
        added = (next.firstOrNull { it.id == id }?.entries?.size ?: 0) - before
        next
    }
    return added
}

/** Picks one playlist for [count] songs. [onPick] gets its id, its name and whether it still has to be created. */
@Composable
private fun AddManyDialog(count: Int, onDismiss: () -> Unit, onPick: (String, String, Boolean) -> Unit) {
    val ctx = LocalContext.current
    val lists by PlaylistStore.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { PlaylistStore.load(ctx) } }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("把 $count 首加入歌单", "Add ${songsText(count)} to a playlist")) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text(tr("新歌单名称", "New playlist name")) },
                        shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f), colors = fieldColors())
                    TextButton(enabled = name.isNotBlank(),
                        onClick = { onPick(UUID.randomUUID().toString(), name.trim(), true) }) { Text(tr("新建", "Create")) }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(lists, key = { it.id }) { p ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp))
                            .clickable { onPick(p.id, p.name, false) }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(songsText(p.entries.size), color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

@Composable
private fun SelectionTray(
    count: Int, everything: Boolean, starred: Boolean, modifier: Modifier, onClose: () -> Unit, onAll: () -> Unit, onPlay: () -> Unit,
    onNext: () -> Unit, onAdd: () -> Unit, onStar: () -> Unit, onDelete: () -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Surface2, shadowElevation = 12.dp) {
        Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("退出多选", "Exit selection")) }
                Text(tr("已选 $count 首", "$count selected"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onAll) { Text(if (everything) tr("取消全选", "Select none") else tr("全选", "Select all")) }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tile(Icons.Filled.PlayArrow, tr("播放", "Play"), Modifier.weight(1f), onClick = onPlay)
                Tile(Icons.AutoMirrored.Filled.PlaylistPlay, tr("下一首播放", "Play next"), Modifier.weight(1f), onClick = onNext)
                Tile(Icons.AutoMirrored.Filled.PlaylistAdd, tr("加入歌单", "Add to list"), Modifier.weight(1f), onClick = onAdd)
                Tile(if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    if (starred) tr("取消收藏", "Unfavourite") else tr("收藏", "Favourite"), Modifier.weight(1f), onClick = onStar)
                Tile(Icons.Filled.Delete, tr("删除", "Delete"), Modifier.weight(1f), Danger, onDelete)
            }
        }
    }
}

/** A way to another page of the library. */
@Composable
private fun RowScope.ShelfButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Surface1).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun SortMenu(sort: LibrarySort, onSort: (LibrarySort) -> Unit, onRefresh: () -> Unit) {
    Box {
        var menu by remember { mutableStateOf(false) }
        IconButton(onClick = { menu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, tr("排序：${sort.label}", "Sorted by: ${sort.label}")) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            LibrarySort.entries.forEach { s ->
                DropdownMenuItem(text = { Text(s.label, color = if (s == sort) Accent else Color.Unspecified) },
                    trailingIcon = if (s == sort) ({ Icon(Icons.Filled.Check, tr("当前排序", "Current order"), tint = Accent) }) else null,
                    onClick = { menu = false; onSort(s) })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(tr("刷新曲库", "Refresh library")) }, leadingIcon = { Icon(Icons.Filled.Refresh, null) }, onClick = { menu = false; onRefresh() })
        }
    }
}

/** Whether music can be read, and how to ask for it. */
private class AudioAccess(val granted: Boolean, val request: () -> Unit)

private val audioPermission: String
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

private fun Context.canReadAudio() =
    ContextCompat.checkSelfPermission(this, audioPermission) == PackageManager.PERMISSION_GRANTED

private fun Context.findActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

@Composable
private fun rememberAudioAccess(onGranted: () -> Unit): AudioAccess {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ctx.canReadAudio()) }
    var askedAt by remember { mutableStateOf(0L) }
    var refusedBefore by remember { mutableStateOf(false) }
    fun update() {
        val now = ctx.canReadAudio()
        if (now && !granted) onGranted()
        granted = now
    }
    // Also covers coming back from the system settings.
    LifecycleResumeEffect(Unit) {
        update()
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        update()
        val mayAskAgain = ctx.findActivity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, audioPermission) } ?: false
        if (!ok && !mayAskAgain) {
            // A refusal nobody had time to tap means Android no longer shows its dialog. The first
            // slow one may just be a dismissed dialog, so only the next tap leads to the settings.
            if (refusedBefore || SystemClock.elapsedRealtime() - askedAt < 700) {
                runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                }
            }
            refusedBefore = true
        }
    }
    return AudioAccess(granted) {
        askedAt = SystemClock.elapsedRealtime()
        launcher.launch(audioPermission)
    }
}

@Composable
private fun AccessButton(access: AudioAccess) {
    Button(onClick = access.request) { Text(tr("授予读取音乐的权限", "Allow access to music"), fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun EmptyLibrary(access: AudioAccess, onRefresh: () -> Unit, onLists: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.LibraryMusic, null, tint = Muted, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(tr("本地曲库还是空的", "Your library is empty"), fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            if (access.granted) tr("下载歌曲，或将音频放入手机 Music 文件夹后刷新。", "Download songs, or put audio files in the phone's Music folder and refresh.")
            else tr("允许读取音乐和音频后，手机里的歌曲会显示在这里。", "Allow access to music and audio to see the songs on this phone here."),
            color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(14.dp))
        if (!access.granted) {
            AccessButton(access)
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(
                onClick = onRefresh,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Accent),
            ) {
                Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("刷新曲库", "Refresh"), fontWeight = FontWeight.SemiBold)
            }
            FilledTonalButton(onClick = onLists) { Text(tr("歌单", "Playlists"), fontWeight = FontWeight.SemiBold) }
        }
    }
}
