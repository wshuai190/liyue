package com.wshuai.liyue.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import com.wshuai.liyue.player.LakeTime
import com.wshuai.liyue.player.LibrarySort
import com.wshuai.liyue.player.LocalLibrary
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
import com.wshuai.liyue.player.rankMix
import com.wshuai.liyue.player.rememberLibraryWork
import com.wshuai.liyue.player.sortedPositions
import com.wshuai.liyue.player.toRef
import com.wshuai.liyue.player.toSortRow
import com.wshuai.liyue.tr
import java.text.Collator
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.libraryPrefs() = getSharedPreferences("local_music", Context.MODE_PRIVATE)
private fun Context.savedStars(): Set<String> = libraryPrefs().getStringSet("stars", null).orEmpty().toSet()

/** English only: "1 song", "2 songs". */
internal fun pluralText(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

/** "3 首" or "3 songs". */
internal fun songsText(n: Int) = tr("$n 首", pluralText(n, "song"))

/** Everything already downloaded to this phone — plays without internet. */
@Composable
fun LibraryTab(vm: MainViewModel) {
    val ctx = LocalContext.current
    val library by vm.library.collectAsStateWithLifecycle()
    val restored by vm.restoreTick.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshLibrary() }

    // Everything below up to the early returns has to survive the library becoming empty,
    // so that deleting the last song can still be undone.
    val stars = remember { mutableStateOf(ctx.savedStars()) }
    LaunchedEffect(restored) { stars.value = ctx.savedStars() }
    // The player's heart button changes the same favourites; follow the shared store so this
    // screen never writes an out-of-date copy back over them.
    val sharedStars by com.wshuai.liyue.player.Favourites.stars(ctx).collectAsStateWithLifecycle()
    LaunchedEffect(sharedStars) { stars.value = sharedStars }
    val scope = rememberCoroutineScope()
    val host = remember { SnackbarHostState() }
    val asked = rememberSaveable { Bundle() }
    val remover = remember { Remover(ctx.applicationContext, host, stars, asked, vm::refreshLibrary) }
    val systemConfirm = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch { remover.answered(result.resultCode == Activity.RESULT_OK) }
    }
    SideEffect { remover.ask = { systemConfirm.launch(IntentSenderRequest.Builder(it).build()) } }
    val access = rememberAudioAccess(vm::refreshLibrary)

    var showLists by remember { mutableStateOf(false) }
    if (showLists) PlaylistsScreen(library.orEmpty(), onPlay = { list, start -> vm.play(list, start) }, onClose = { showLists = false })

    val all = library
    when {
        all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
        all.isEmpty() -> Box(Modifier.fillMaxSize()) {
            EmptyLibrary(access, onRefresh = vm::refreshLibrary, onLists = { showLists = true })
            SnackbarHost(host, Modifier.align(Alignment.BottomCenter))
        }
        else -> LibraryContent(vm, all, stars, host, access, onLists = { showLists = true }) { doomed ->
            scope.launch { remover.remove(doomed.map { it.uri }) }
        }
    }
}

/**
 * Moves songs to the system recycle bin and offers to undo that; before Android 11 it deletes them.
 * [asked] keeps what the system is asking about, so a rotation behind its dialog loses nothing.
 */
private class Remover(
    private val app: Context, private val host: SnackbarHostState, private val stars: MutableState<Set<String>>,
    private val asked: Bundle, private val refresh: () -> Unit,
) {
    var ask: (IntentSender) -> Unit = {}

    suspend fun remove(uris: List<Uri>, before: List<Uri> = emptyList()) =
        settle(LocalLibrary.trash(app, uris), before, restoring = false, favourites = emptySet())

    private suspend fun restore(uris: List<Uri>, favourites: Set<String>) =
        settle(LocalLibrary.restore(app, uris), emptyList(), restoring = true, favourites = favourites)

    private suspend fun settle(moved: LocalLibrary.Moved, before: List<Uri>, restoring: Boolean, favourites: Set<String>) {
        val done = before + moved.done
        val prompt = moved.prompt
        if (prompt == null) {
            finish(done, restoring, favourites, declined = false)
            return
        }
        asked.putStringArrayList("done", ArrayList(done.map { it.toString() }))
        asked.putStringArrayList("waiting", ArrayList(moved.waiting.map { it.toString() }))
        asked.putStringArrayList("stars", ArrayList(favourites))
        asked.putBoolean("restoring", restoring)
        ask(prompt)
    }

    /** The system's own confirmation was answered. */
    suspend fun answered(ok: Boolean) {
        fun uris(name: String) = asked.getStringArrayList(name).orEmpty().map(Uri::parse)
        val done = uris("done")
        val waiting = uris("waiting")
        val favourites = asked.getStringArrayList("stars").orEmpty().toSet()
        val restoring = asked.getBoolean("restoring")
        asked.clear()
        if (ok && !LocalLibrary.canTrash) {
            // Android 10 only granted access to the file; now it can really be deleted.
            remove(waiting, done)
            return
        }
        finish(if (ok) done + waiting else done, restoring, favourites, declined = !ok)
    }

    private suspend fun finish(uris: List<Uri>, restoring: Boolean, favourites: Set<String>, declined: Boolean) {
        refresh()
        val keys = uris.map { it.toString() }.toSet()
        if (restoring) {
            val back = favourites intersect keys
            if (back.isNotEmpty()) save(stars.value + back)
            say(if (uris.isEmpty()) tr("没有恢复，歌曲还在系统回收站里", "Nothing restored. The songs are still in the system trash") else tr("已恢复 ${uris.size} 首", "Restored ${songsText(uris.size)}"))
            return
        }
        // Only what was really removed loses its favourite.
        val lost = stars.value intersect keys
        if (lost.isNotEmpty()) save(stars.value - lost)
        if (uris.isEmpty()) {
            if (!declined) say(tr("没能删除，请刷新曲库后再试", "Couldn't delete. Refresh the library and try again"))
            return
        }
        if (!LocalLibrary.canTrash) return
        val answer = say(if (uris.size == 1) tr("已移到回收站", "Moved to trash") else tr("已把 ${uris.size} 首移到回收站", "Moved ${songsText(uris.size)} to trash"), tr("撤销", "Undo"))
        if (answer == SnackbarResult.ActionPerformed) restore(uris, lost)
    }

    /** Replaces whatever message is still showing. */
    private suspend fun say(text: String, action: String? = null): SnackbarResult {
        host.currentSnackbarData?.dismiss()
        return host.showSnackbar(text, action, duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long)
    }

    private fun save(next: Set<String>) {
        stars.value = next
        app.libraryPrefs().edit().putStringSet("stars", next).apply()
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
private fun LibraryContent(
    vm: MainViewModel, all: List<LocalTrack>, starState: MutableState<Set<String>>, host: SnackbarHostState,
    access: AudioAccess, onLists: () -> Unit, onRemove: (List<LocalTrack>) -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.libraryPrefs()
    val scope = rememberCoroutineScope()
    // The player state changes several times a second; only these two parts matter here.
    val player = PlayerConnection.state.collectAsStateWithLifecycle()
    val playingId by remember { derivedStateOf { player.value.current?.mediaId } }
    val isPlaying by remember { derivedStateOf { player.value.isPlaying } }
    var stars by starState
    fun saveStars(next: Set<String>) {
        stars = next
        prefs.edit().putStringSet("stars", next).apply()
    }

    var query by rememberSaveable { mutableStateOf("") }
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
    val searchKeys = rememberLibraryWork(all, "keys") { all.associate { it.id to searchKey(it) } }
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
    BackHandler(enabled = selecting) { selected = emptySet() }

    var asking by remember { mutableStateOf(false) }
    if (asking) AskLibraryDialog(all, onPlay = { vm.play(it) }, onDismiss = { asking = false })
    var showWorks by remember { mutableStateOf(false) }
    if (showWorks) WorksScreen(all, onPlay = { list, start -> vm.play(list, start) },
        // Looking for a missing song: fill the search box, switch to the search page and search.
        onSearch = { q -> vm.editQuery(q); vm.shared.value++; vm.runSearch() }, onClose = { showWorks = false })
    var showBrowse by remember { mutableStateOf(false) }
    if (showBrowse) BrowseScreen(all, onPlay = { list, start -> vm.play(list, start) }, onClose = { showBrowse = false })
    var showStats by remember { mutableStateOf(false) }
    if (showStats) StatsScreen(all, onPlay = { list, start -> vm.play(list, start) }, onClose = { showStats = false })
    // AI clean-up of messy titles, for the tracks currently listed; only offered when a key is set.
    var cleaning by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    val aiCtx = LocalContext.current
    if (cleaning.isNotEmpty()) CleanLibraryTitlesDialog(cleaning, onApply = { track, clean ->
        val now = com.wshuai.liyue.player.SongTags(
            clean.song ?: track.title, clean.singer ?: track.artist, clean.work ?: track.album.orEmpty())
        // Files that need the system's permission are left for the single-track tag editor.
        com.wshuai.liyue.player.TagWriter.write(aiCtx, track.uri, now) is com.wshuai.liyue.player.TagWriteResult.Saved
    }, onDismiss = { cleaning = emptyList(); vm.refreshLibrary() })
    var adding by remember { mutableStateOf<LocalTrack?>(null) }
    adding?.let { AddToPlaylistDialog(it) { adding = null } }
    var addingMany by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    if (addingMany.isNotEmpty()) {
        val list = addingMany
        AddManyDialog(list.size, onDismiss = { addingMany = emptyList() }) { id, name, isNew ->
            addingMany = emptyList()
            selected = emptySet()
            scope.launch {
                val added = withContext(Dispatchers.IO) { addAll(ctx, list, id, if (isNew) name else null) }
                val skipped = list.size - added
                val text = tr("已加入「$name」$added 首" + if (skipped > 0) "，$skipped 首已在里面" else "",
                    "Added ${songsText(added)} to “$name”" + if (skipped > 0) ", $skipped already there" else "")
                Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
            }
        }
    }
    var editing by remember { mutableStateOf<LocalTrack?>(null) }
    editing?.let { t -> TagEditorDialog(t, onDone = { editing = null; vm.refreshLibrary() }, onDismiss = { editing = null }) }
    var doomed by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    if (doomed.isNotEmpty()) DeleteDialog(doomed, onDismiss = { doomed = emptyList() }) {
        val list = doomed
        doomed = emptyList()
        selected = emptySet()
        onRemove(list)
    }

    val recent = remember(playingId, isPlaying, all) {
        prefs.getString("recent", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    }
    val mix by produceState(emptyList<LocalTrack>(), all, stars, recent) {
        value = withContext(Dispatchers.Default) {
            val byId = all.associateBy { it.id }
            val fav = all.filter { it.uri.toString() in stars }.map { it.id }.toSet()
            rankMix(byId.keys.toList(), all.associate { it.id to localSearchKey(it.artist) }, fav, recent)
                .take(30).mapNotNull { byId[it] }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(tr("搜歌名、歌手或专辑", "Search your library"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(selected = onlyStars, onClick = { onlyStars = !onlyStars },
                label = { Text(tr("收藏", "Favourites")) })
        }
        // Automatic categories: by kind of music first, then by artist.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = onLists, label = { Text(tr("歌单", "Playlists")) })
            AssistChip(onClick = { showWorks = true }, label = { Text(tr("作品", "Works")) })
            AssistChip(onClick = { showBrowse = true }, label = { Text(tr("歌手专辑", "Artists & albums")) })
            AssistChip(onClick = { showStats = true }, label = { Text(tr("听歌回顾", "Listening stats")) })
            AssistChip(onClick = { asking = true }, label = { Text(tr("一句话找歌", "Describe a song")) })
            if (aiConfigured(aiCtx)) AssistChip(onClick = { cleaning = tracks }, label = { Text(tr("AI 整理标题", "AI title clean-up")) })
            if (onlyDupes || !dupes.isNullOrEmpty()) FilterChip(selected = onlyDupes, onClick = { onlyDupes = !onlyDupes },
                label = { Text(tr("重复 ${dupes?.size ?: "…"}", "Duplicates ${dupes?.size ?: "…"}"), color = if (onlyDupes) Color.Unspecified else Danger) })
            FilterChip(selected = group.isEmpty(), onClick = { group = "" }, label = { Text(tr("全部 ${all.size}", "All ${all.size}")) })
            groups.orEmpty().forEach { (name, count) ->
                FilterChip(selected = group == name, onClick = { group = if (group == name) "" else name },
                    label = { Text("${label(name)} $count") })
            }
        }
        if (onlyDupes) Text(tr("这些看起来是同一首歌多出来的副本（按歌名和歌手判断，每首保留体积最大的一份）。请先核对列表，确认后再用垃圾桶删除。", "These look like extra copies of the same song, judged by title and artist; the largest file of each is kept. Check the list before deleting any."),
            color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tracks.isEmpty()) {
                if (waiting) CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center))
                else Text(if (query.isBlank()) tr("点歌曲右侧的爱心即可收藏", "Tap the heart next to a song to add it to your favourites") else tr("曲库中没有匹配的歌曲", "No matching songs in your library"),
                    modifier = Modifier.padding(vertical = 24.dp), color = Muted)
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "head") {
                        LibraryHeader(tracks.size, tracks.sumOf { it.sizeBytes }, sort,
                            onSort = { sort = it; prefs.edit().putString("sort", it.name).apply() },
                            onPlay = { vm.play(tracks) }, onShuffle = { vm.play(tracks, shuffle = true) },
                            onRefresh = vm::refreshLibrary, onDeleteAll = { doomed = tracks })
                    }
                    if (!access.granted) item(key = "access") {
                        Column {
                            Text(tr("没有读取音乐的权限，现在只能看到本应用保存的歌曲。", "Without permission to read music, only songs saved by this app are shown."), color = Muted, style = MaterialTheme.typography.bodySmall)
                            AccessButton(access)
                        }
                    }
                    if (tracks.size > 1 && query.isBlank() && !onlyStars && !onlyDupes &&
                        mix.isNotEmpty() && (recent.isNotEmpty() || stars.isNotEmpty())) item(key = "radio") {
                        FilledTonalButton(onClick = { vm.play(mix) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.PlayArrow, null)
                            Text(tr("为你播放 · ", "For you · ") + mix.first().title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                        val key = t.uri.toString()
                        fun toggle() { selected = if (t.id in selected) selected - t.id else selected + t.id }
                        LibraryRow(t, playing = t.id.toString() == playingId, starred = key in stars,
                            checked = if (selecting) t.id in selected else null,
                            onStar = { saveStars(if (key in stars) stars - key else stars + key) },
                            onLong = { toggle() }, onDelete = { doomed = listOf(t) }, onEdit = { editing = t },
                            onAdd = { adding = t }) { if (selecting) toggle() else vm.play(tracks, i) }
                    }
                }
            }
            SnackbarHost(host, Modifier.align(Alignment.BottomCenter))
        }
        if (selecting) {
            val keys = picked.map { it.uri.toString() }.toSet()
            val allStarred = stars.containsAll(keys)
            SelectionTray(
                count = picked.size, everything = picked.size == tracks.size, starred = allStarred,
                onClose = { selected = emptySet() },
                onAll = { selected = if (picked.size == tracks.size) emptySet() else tracks.map { it.id }.toSet() },
                onPlay = { vm.play(picked); selected = emptySet() },
                onNext = { playNext(ctx, vm, picked); selected = emptySet() },
                onAdd = { addingMany = picked },
                onStar = { saveStars(if (allStarred) stars - keys else stars + keys); selected = emptySet() },
                onDelete = { doomed = picked },
            )
        }
    }
}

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
                        shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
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
    count: Int, everything: Boolean, starred: Boolean, onClose: () -> Unit, onAll: () -> Unit, onPlay: () -> Unit,
    onNext: () -> Unit, onAdd: () -> Unit, onStar: () -> Unit, onDelete: () -> Unit,
) {
    Surface(Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(24.dp), color = Surface2) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("退出多选", "Exit selection")) }
                Text(tr("已选 $count 首", "$count selected"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onAll) { Text(if (everything) tr("取消全选", "Select none") else tr("全选", "Select all")) }
            }
            Row(Modifier.fillMaxWidth()) {
                TrayAction(Icons.Filled.PlayArrow, tr("播放", "Play"), Modifier.weight(1f), onClick = onPlay)
                TrayAction(Icons.AutoMirrored.Filled.PlaylistPlay, tr("下一首播放", "Play next"), Modifier.weight(1f), onClick = onNext)
                TrayAction(Icons.AutoMirrored.Filled.PlaylistAdd, tr("加入歌单", "Add to list"), Modifier.weight(1f), onClick = onAdd)
                TrayAction(if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    if (starred) tr("取消收藏", "Unfavourite") else tr("收藏", "Favourite"), Modifier.weight(1f), onClick = onStar)
                TrayAction(Icons.Filled.Delete, tr("删除", "Delete"), Modifier.weight(1f), Danger, onDelete)
            }
        }
    }
}

@Composable
private fun TrayAction(icon: ImageVector, label: String, modifier: Modifier, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    val color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint
    Column(modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = color)
        Spacer(Modifier.height(2.dp))
        Text(label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun LibraryHeader(
    count: Int,
    totalBytes: Long,
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onRefresh: () -> Unit,
    onDeleteAll: () -> Unit,
) {
    Column(Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("本地曲库", "Library"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${songsText(count)} · ${formatBytes(totalBytes)} · ${sort.label}",
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, tr("排序方式", "Sort by"), tint = Muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    LibrarySort.entries.forEach { s ->
                        DropdownMenuItem(text = { Text(s.label, color = if (s == sort) Accent else Color.Unspecified) },
                            trailingIcon = if (s == sort) ({ Icon(Icons.Filled.Check, tr("当前排序", "Current order"), tint = Accent) }) else null,
                            onClick = { menu = false; onSort(s) })
                    }
                }
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, tr("刷新曲库", "Refresh library"), tint = Muted) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPlay,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = MaterialTheme.colorScheme.onPrimary),
            ) {
                Icon(Icons.Filled.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text(tr("全部播放", "Play all"), fontWeight = FontWeight.SemiBold)
            }
            FilledTonalButton(
                onClick = onShuffle,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = Accent),
            ) {
                Icon(Icons.Filled.Shuffle, null)
                Spacer(Modifier.width(6.dp))
                Text(tr("随机播放", "Shuffle"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** [checked] is null outside selection mode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryRow(
    t: LocalTrack, playing: Boolean, starred: Boolean, checked: Boolean?, onStar: () -> Unit, onLong: () -> Unit,
    onDelete: () -> Unit, onEdit: () -> Unit, onAdd: () -> Unit, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Card(
        colors = CardDefaults.cardColors(containerColor = when {
            checked == true -> Surface3
            playing -> MaterialTheme.colorScheme.secondaryContainer
            else -> Surface1
        }),
        shape = shape,
        modifier = Modifier.fillMaxWidth().clip(shape)
            .combinedClickable(onClick = onClick, onLongClickLabel = tr("多选", "Select"), onLongClick = onLong),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TrackArt(t.uri, 48.dp, 8.dp, maxPx = 144)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
                    color = if (playing) Accent else Color.Unspecified,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(t.artist.ifBlank { null }, LakeTime.formatTime(t.durationMs), t.folder?.let(::label)).joinToString(" · "),
                    color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                )
            }
            if (checked == null) IconButton(onClick = onStar) {
                Icon(if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    if (starred) tr("取消收藏", "Unfavourite") else tr("收藏歌曲", "Add to favourites"), tint = if (starred) Accent else Muted)
            }
            if (playing) Icon(Icons.Filled.GraphicEq, tr("正在播放", "Now playing"), tint = Accent)
            if (checked != null) Icon(
                if (checked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                if (checked) tr("已选中", "Selected") else tr("未选中", "Not selected"), tint = if (checked) Accent else Muted, modifier = Modifier.padding(12.dp))
            else Box {
                var menu by remember { mutableStateOf(false) }
                val ctx = LocalContext.current
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("更多操作", "More options"), tint = Muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(tr("下一首播放", "Play next")) }, onClick = { menu = false; PlayerConnection.playNext(ctx, t) })
                    DropdownMenuItem(text = { Text(tr("加入队列末尾", "Add to queue")) }, onClick = { menu = false; PlayerConnection.addToQueue(ctx, t) })
                    DropdownMenuItem(text = { Text(tr("加入歌单", "Add to playlist")) }, onClick = { menu = false; onAdd() })
                    DropdownMenuItem(text = { Text(tr("编辑标签", "Edit tags")) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text(tr("删除", "Delete"), color = Danger) }, onClick = { menu = false; onDelete() })
                }
            }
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
