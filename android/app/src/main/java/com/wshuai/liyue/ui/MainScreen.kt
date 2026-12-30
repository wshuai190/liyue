package com.wshuai.liyue.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.wshuai.liyue.versionHint
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.libraryTerms
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.wshuai.liyue.DlState
import com.wshuai.liyue.DownloadItem
import com.wshuai.liyue.DownloadQueue
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.Source
import com.wshuai.liyue.Storage
import com.wshuai.liyue.Suggestion
import com.wshuai.liyue.Track
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.suggest
import com.wshuai.liyue.suggestNames
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.formatBytes
import com.wshuai.liyue.player.libraryKey
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.platform.LocalContext

private val QUALITIES = listOf(
    "320" to "320 kbps · 音质最好，每首约 10 MB",
    "256" to "256 kbps",
    "192" to "192 kbps · 默认，每首约 6 MB",
    "128" to "128 kbps · 每首约 4 MB",
    "96" to "96 kbps · 文件最小",
)

/** Headset, Bluetooth and TV-remote media keys work anywhere in the app. */
private fun handleMediaKey(e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    return when (e.key) {
        Key.MediaPlayPause -> { PlayerConnection.togglePlay(); true }
        Key.MediaPlay -> { PlayerConnection.play(); true }
        Key.MediaPause -> { PlayerConnection.pause(); true }
        Key.MediaNext -> { PlayerConnection.next(); true }
        Key.MediaPrevious -> { PlayerConnection.previous(); true }
        Key.MediaRewind -> { PlayerConnection.seekBy(-10_000); true }
        Key.MediaFastForward -> { PlayerConnection.seekBy(10_000); true }
        else -> false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel, onOpen: (String) -> Unit, openPlayer: MutableStateFlow<Boolean>) {
    val discovery: com.wshuai.liyue.DiscoveryVM = androidx.lifecycle.viewmodel.compose.viewModel()
    var keyDialog by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    val player by PlayerConnection.state.collectAsStateWithLifecycle()
    val showPlayer by openPlayer.collectAsStateWithLifecycle()
    val downloads by DownloadQueue.items.collectAsStateWithLifecycle()
    val active = downloads.count { !it.finished }
    val shared by vm.shared.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { if (shared > 0) tab = 0 }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(when (tab) { 0 -> "搜索"; 3 -> "发现"; 1 -> "任务"; else -> "曲库" },
                        style = MaterialTheme.typography.headlineMedium)
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Outlined.Settings, contentDescription = "设置")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
          Column {
            MiniPlayer(player, onExpand = { openPlayer.value = true })
            FloatingTabBar(tab, active) { tab = it }
          }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().onPreviewKeyEvent(::handleMediaKey)) {
            when (tab) {
                0 -> SearchTab(vm, onShowDownloads = { tab = 1 })
                1 -> DownloadsTab(vm, downloads, onOpen)
                3 -> Discover(discovery,vm) { keyDialog=true }
                else -> LibraryTab(vm)
            }
        }
    }

    if (showPlayer && player.current != null) NowPlayingSheet(player) { openPlayer.value = false }

    if (showSettings) SettingsSheet(vm, { showSettings=false;keyDialog=true }) { showSettings = false }
    if (keyDialog) KeyDialog(discovery) { keyDialog=false }
}

/** Floating pill navigation: one rounded bar with the selected tab highlighted inside it. */
@Composable
private fun FloatingTabBar(tab: Int, active: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp)
            .fillMaxWidth().height(64.dp)
            .shadow(18.dp, shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), shape).padding(6.dp),
    ) {
        @Composable
        fun item(id: Int, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, badge: Int = 0) {
            val selected = tab == id
            val tint = if (selected) Accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(shape)
                    .background(if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color.Transparent)
                    .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.Tab) { onSelect(id) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
                }
                Text(label, color = tint, fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        item(0, "搜索", Icons.Filled.Search)
        item(3, "发现", Icons.Filled.Explore)
        item(1, "任务", Icons.Filled.Download, active)
        item(2, "曲库", Icons.Filled.LibraryMusic)
    }
}

// --------------------------------------------------------------------------- Search
@Composable
private fun SearchTab(vm: MainViewModel, onShowDownloads: () -> Unit) {
    val query by vm.query.collectAsStateWithLifecycle()
    val s by vm.search.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val prep by vm.prepStatus.collectAsStateWithLifecycle()
    val downloads by DownloadQueue.items.collectAsStateWithLifecycle()
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val byTrack = remember(downloads) { downloads.groupBy { it.track.id }.mapValues { it.value.first() } }
    val library by vm.library.collectAsStateWithLifecycle()
    val index = remember(library) { library.orEmpty().map {
        it to localSearchKey(listOfNotNull(it.title, it.artist, it.album, it.folder).joinToString(" "))
    } }
    val local = remember(index, query) {
        val terms = libraryTerms(query)
        if (terms.isEmpty()) emptyList() else index.asSequence()
            .filter { (_, key) -> terms.all { it in key } }.take(3).map { it.first }.toList()
    }
    val history by vm.history.collectAsStateWithLifecycle()
    val names = remember(library) {
        suggestNames(library.orEmpty().map { it.artist } + library.orEmpty().map { it.title })
    }
    val suggestions = remember(query, history, names) { suggest(query, history, names) }
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.editQuery(it) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                placeholder = { Text("歌名、歌手或链接", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                    IconButton(enabled = query.isNotBlank() && !s.loading,
                        onClick = { focus.clearFocus(); vm.runSearch() }) {
                        Icon(Icons.Filled.Search, "搜索", tint = Accent)
                    }
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.editQuery("") }) { Icon(Icons.Filled.Close, "清空") }
                    } else {
                        IconButton(onClick = {
                            clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let {
                                vm.editQuery(it.take(2048))
                            }
                        }) { Icon(Icons.Filled.ContentPaste, "粘贴") }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(50),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.runSearch() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = Accent,
                    cursorColor = Accent,
                ),
            )

            local.take(if (s.result == null) 3 else 1).forEachIndexed { i, track ->
                Text("▶  本地 · " + track.title + "  " + track.artist,
                    modifier = Modifier.fillMaxWidth().clickable {
                        focus.clearFocus()
                        vm.play(local, i)
                    }.padding(horizontal = 24.dp, vertical = 12.dp),
                    color = Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (s.loading || prep != null) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).clip(RoundedCornerShape(2.dp)),
                    color = Accent, trackColor = Surface3,
                )
                prep?.let {
                    Text(
                        "$it（首次启动可能需要一分钟）",
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }

            s.error?.let { ErrorBanner(it) }

            val result = s.result
            if (result == null) {
                if (!s.loading && s.error == null && suggestions.isNotEmpty()) SearchSuggestions(
                    suggestions, recent = query.isBlank(), modifier = Modifier.weight(1f),
                    onPick = { focus.clearFocus(); vm.runSearch(it) },
                    onForget = vm::forgetSearch, onClear = vm::clearHistory,
                )
                else if (query.isBlank()) EmptySearch()
                else if (s.error == null) Text(
                    if (s.loading) "正在查找相关歌曲…" else "点放大镜或键盘搜索，查找在线结果",
                    color = Muted, modifier = Modifier.padding(20.dp))
                return@Column
            }

            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        result.title, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text("${result.tracks.size} 条结果", style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                if (result.tracks.size > 1) {
                    val all = result.tracks.isNotEmpty() && selected.size == result.tracks.size
                    TextButton(onClick = vm::toggleAll) { Text(if (all) "取消全选" else "全选", color = Accent) }
                }
            }

            if (result.tracks.isEmpty()) {
                Text(
                    "没找到，试试歌手名加歌名，或去掉版本关键词。",
                    color = Muted, modifier = Modifier.padding(24.dp),
                )
            }
            // With few results an AI key can suggest other ways to phrase the search.
            RewriteSuggestions(query.trim(), visible = result.tracks.size < 5) { vm.runSearch(it) }

            val streamCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 96.dp),
            ) {
                items(result.tracks, key = { it.id }) { t ->
                    ResultRow(
                        track = t,
                        checked = t.id in selected,
                        dl = byTrack[t.id],
                        onDevice = libraryKey(t.fileName) in downloaded,
                        onCheck = { vm.toggle(t.id) },
                        onDownload = { vm.download(listOf(t)) },
                        onPlayDevice = { vm.playDownloadedTrack(t) },
                        onStream = t.url?.let { page -> {
                            PlayerConnection.playStreams(streamCtx, listOf(
                                com.wshuai.liyue.player.StreamItem(t.title, t.artist, page)))
                        } },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = selected.isNotEmpty(),
            enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = { vm.downloadSelected(); onShowDownloads() },
                containerColor = Accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Filled.Download, null) },
                text = { Text("下载选中的 ${selected.size} 首", fontWeight = FontWeight.SemiBold) },
            )
        }
    }
}

/** Rows under the search field: recent searches, or matches for what is being typed. */
@Composable
private fun SearchSuggestions(
    rows: List<Suggestion>, recent: Boolean, modifier: Modifier,
    onPick: (String) -> Unit, onForget: (String) -> Unit, onClear: () -> Unit,
) {
    // Extra scroll room so the last rows can be reached above the keyboard.
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp + keyboard)) {
        if (recent) item {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("最近搜索", Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = onClear) { Text("清空历史", color = Muted) }
            }
        }
        items(rows) { s ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(s.text) }.heightIn(min = 48.dp)
                    .padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (s.fromHistory) Icons.Filled.History else Icons.Filled.Search, null,
                    tint = Muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(16.dp))
                Text(s.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.fromHistory) IconButton(onClick = { onForget(s.text) }) {
                    Icon(Icons.Filled.Close, "删除 ${s.text}", tint = Muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptySearch() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(88.dp).clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Accent, AccentDark))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.LibraryMusic, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("发现音乐", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "输入歌名、歌手或粘贴链接",
            color = Muted, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        listOf(
            "▶  YouTube 视频或播放列表",
            "●  Spotify 单曲、专辑或歌单",
            "↗  也可在 YouTube / Spotify 中点「分享」，再选择里乐",
        ).forEach {
            Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("全部保存为 MP3，并附带封面。", color = Accent, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ErrorBanner(msg: String) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(10.dp))
            Text(msg, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun Thumb(url: String?, source: Source, width: Dp, height: Dp) {
    Box(
        Modifier.size(width, height).clip(RoundedCornerShape(14.dp))
            .background(
                if (source == Source.SPOTIFY) Brush.linearGradient(listOf(Color(0xFF1DB954), Color(0xFF0D3D20)))
                else Brush.linearGradient(listOf(Surface3, Surface1))
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        if (url != null) {
            AsyncImage(
                model = url, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun SourceBadge(source: Source) {
    Text(
        when (source) {
            Source.SPOTIFY -> "Spotify"
            Source.ARCHIVE -> "Internet Archive"
            Source.YOUTUBE -> "YouTube"
        },
        color = Muted, maxLines = 1, style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun ResultRow(
    track: Track,
    checked: Boolean,
    dl: DownloadItem?,
    onDevice: Boolean,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onPlayDevice: () -> Unit,
    onStream: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(
                if (checked) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f) else Color.Transparent
            )
            .toggleable(value = checked, role = Role.Checkbox) { onCheck() }
            .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp)) {
            Thumb(track.thumbnail, track.source, 48.dp, 48.dp)
            if (checked) Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                // The row itself announces its checked state.
                Icon(Icons.Filled.CheckCircle, null, tint = Accent, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDevice) {
                    DownloadedChip()
                    Spacer(Modifier.width(6.dp))
                }
                SourceBadge(track.source)
                val hint = remember(track.title) { versionHint(track.title) }
                if (hint != null && track.source == Source.YOUTUBE)
                    Text(" · $hint", color = Accent, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                val meta = listOf(track.artist, formatDuration(track.durationSec)).filter { it.isNotBlank() }
                if (meta.isNotEmpty()) {
                    Text(
                        " · " + meta.joinToString(" · "), color = Muted, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        // Listen now, straight from the page; the download button next to it keeps a copy.
        if (onStream != null && !onDevice) IconButton(onClick = onStream) {
            Icon(Icons.Filled.PlayArrow, "直接播放", tint = Accent)
        }
        RowAction(dl, onDevice, onDownload, onPlayDevice)
    }
}

@Composable
private fun RowAction(dl: DownloadItem?, onDevice: Boolean, onDownload: () -> Unit, onPlayDevice: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        when (dl?.state) {
            DlState.QUEUED -> CircularProgressIndicator(Modifier.size(24.dp), color = Muted, strokeWidth = 2.5.dp)
            DlState.RUNNING ->
                if (dl.progress >= 0) CircularProgressIndicator(
                    progress = { dl.progress / 100f }, modifier = Modifier.size(24.dp),
                    color = Accent, trackColor = Surface3, strokeWidth = 2.5.dp,
                )
                else CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 2.5.dp)
            DlState.DONE, DlState.EXISTED ->
                Icon(Icons.Filled.CheckCircle, "已保存", tint = Accent, modifier = Modifier.size(24.dp))
            else -> {
                val failed = dl?.state == DlState.FAILED
                IconButton(onClick = if (onDevice) onPlayDevice else onDownload) {
                    Icon(
                        when {
                            onDevice -> Icons.Filled.PlayArrow
                            failed -> Icons.Filled.Refresh
                            else -> Icons.Filled.Download
                        },
                        when {
                            onDevice -> "播放已下载的歌曲"
                            failed -> "重试下载"
                            else -> "下载"
                        },
                        tint = when {
                            onDevice -> Accent
                            failed -> MaterialTheme.colorScheme.error
                            else -> Muted
                        },
                    )
                }
            }
        }
    }
}

/** Small badge on a search result that is already saved on the phone. */
@Composable
private fun DownloadedChip() {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.DownloadDone, null, tint = Accent, modifier = Modifier.size(10.dp))
        Spacer(Modifier.width(3.dp))
        Text("已保存", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

// --------------------------------------------------------------------------- Downloads
@Composable
private fun DownloadsTab(vm: MainViewModel, downloads: List<DownloadItem>, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                val active = downloads.count { !it.finished }
                val done = downloads.count { it.succeeded }
                Text("任务", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        if (active > 0) "$active 个进行中" else null,
                        if (done > 0) "$done 个已完成" else null,
                        "保存到 ${Storage.displayPath}",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                )
            }
            if (downloads.any { it.interrupted }) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = { DownloadQueue.resumeInterrupted(ctx) }) { Text("继续未完成", color = Accent) }
            }
            if (downloads.any { !it.finished }) {
                TextButton(onClick = vm::cancelAll) { Text("全部取消", color = Danger) }
            }
            if (downloads.any { it.finished }) {
                TextButton(onClick = vm::clearFinished) { Text("清除已完成", color = Muted) }
            }
        }

        if (downloads.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Outlined.DownloadDone, null, tint = Muted, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("还没有任务", color = Muted)
            }
            return@Column
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 16.dp),
        ) {
            items(downloads, key = { it.jobId }) { d ->
                DownloadRow(d, onCancel = { vm.cancel(d) }, onRetry = { vm.retry(d) }, onOpen = { d.uri?.let(onOpen) })
            }
        }
    }
}

@Composable
private fun DownloadRow(d: DownloadItem, onCancel: () -> Unit, onRetry: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .clickable(enabled = d.succeeded, onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(d.track.thumbnail, d.track.source, 48.dp, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                d.track.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            if (d.state == DlState.RUNNING) {
                Spacer(Modifier.height(6.dp))
                val barMod = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                if (d.progress >= 0)
                    LinearProgressIndicator(progress = { d.progress / 100f }, modifier = barMod, color = Accent, trackColor = Surface3)
                else LinearProgressIndicator(barMod, color = Accent, trackColor = Surface3)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                d.status, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = when (d.state) {
                    DlState.DONE, DlState.EXISTED -> Accent
                    DlState.FAILED -> MaterialTheme.colorScheme.error
                    else -> Muted
                },
            )
        }
        Spacer(Modifier.width(4.dp))
        when {
            !d.finished -> IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, "取消", tint = Muted) }
            d.succeeded -> IconButton(onClick = onOpen) { Icon(Icons.Filled.PlayArrow, "播放", tint = Accent) }
            else -> IconButton(onClick = onRetry) {
                Icon(Icons.Filled.Refresh, "重试",
                    tint = if (d.state == DlState.FAILED) MaterialTheme.colorScheme.error else Muted)
            }
        }
    }
}

// --------------------------------------------------------------------------- Settings
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(vm: MainViewModel, keys:()->Unit, onDismiss: () -> Unit) {
    val quality by vm.quality.collectAsStateWithLifecycle()
    val subfolder by vm.subfolder.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Darker than the Surface1 sections, so the groups stand out.
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
        ) {
            Text("设置", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))

            SettingsSection("下载") {
                Text(
                    "MP3 音质", style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                )
                QUALITIES.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = quality == value, role = Role.RadioButton) { vm.setQuality(value) }
                            .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = quality == value, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label)
                    }
                    SettingsDivider()
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("歌单文件夹")
                        Text(
                            "按歌单和专辑分别存放",
                            style = MaterialTheme.typography.bodySmall, color = Muted,
                        )
                    }
                    Switch(checked = subfolder, onCheckedChange = vm::setSubfolder)
                }
            }

            SettingsSection("播放") {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
                var skip by remember { mutableStateOf(prefs.getBoolean("skip_silence", false)) }
                var level by remember { mutableStateOf(prefs.getBoolean("normalize", false)) }
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("下载时统一音量")
                        Text("新下载的歌响度拉到同一水平，不同来源不再忽大忽小", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.material3.Switch(checked = level, onCheckedChange = {
                        level = it; prefs.edit().putBoolean("normalize", it).apply()
                    })
                }
                SettingsDivider()
                var showEq by remember { mutableStateOf(false) }
                EqualizerEntryRow { showEq = true }
                if (showEq) EqualizerSheet { showEq = false }
                SettingsDivider()
                var cacheBytes by remember { mutableStateOf(-1L) }
                LaunchedEffect(Unit) {
                    cacheBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.wshuai.liyue.player.StreamCache.used(ctx) }
                }
                val cacheScope = androidx.compose.runtime.rememberCoroutineScope()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("播放缓存")
                        Text(
                            (if (cacheBytes < 0) "正在计算…" else "已用 ${com.wshuai.liyue.player.formatBytes(cacheBytes)}") +
                                " · 上限 512 MB。直接播放过的歌再听不用重新加载，满了自动清最久没听的",
                            color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = cacheBytes > 0, onClick = {
                        cacheScope.launch {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.wshuai.liyue.player.StreamCache.clear(ctx) }
                            cacheBytes = 0
                        }
                    }) { Text("清空") }
                }
                SettingsDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("跳过静音")
                        Text("跳过歌曲里长时间的无声段落", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.material3.Switch(checked = skip, onCheckedChange = {
                        skip = it; prefs.edit().putBoolean("skip_silence", it).apply()
                        com.wshuai.liyue.player.PlaybackService.live?.setSkipSilence(it)
                    })
                }
            }

            SettingsSection("存储") {
                SettingsInfo("存储位置", Storage.displayPath)
                SettingsDivider()
                val lib = library
                SettingsInfo(
                    "本机歌曲",
                    if (lib == null) "正在扫描…" else "${lib.size} 首 · ${formatBytes(lib.sumOf { it.sizeBytes })}",
                )
                SettingsDivider()
                Text(
                    "这些歌曲会出现在任何音乐播放器中，无需联网即可播放。",
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            SettingsSection("Keenable") {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = keys)
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Keenable 账号与用量", Modifier.weight(1f))
                    Text("›", color = Muted, style = MaterialTheme.typography.titleLarge)
                }
            }

            Box(Modifier.padding(top = 20.dp)) { AiSettingsSection() }

            Box(Modifier.padding(top = 20.dp)) { BackupSection(onRestored = vm::reloadAfterRestore) }

            Text(
                "个人版 · 不自动更新", color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp),
            )
        }
    }
}

/** A titled, rounded group of settings rows. */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title, style = MaterialTheme.typography.titleSmall, color = Accent,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1), content = content)
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SettingsInfo(label: String, value: String) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label)
        Text(value, style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}
