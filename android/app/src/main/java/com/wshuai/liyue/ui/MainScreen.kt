package com.wshuai.liyue.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.wshuai.liyue.versionHint
import com.wshuai.liyue.VIDEO_HEIGHTS
import com.wshuai.liyue.heightName
import com.wshuai.liyue.setVideoQuality
import com.wshuai.liyue.videoHeight
import com.wshuai.liyue.videoQuality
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
import androidx.compose.material.icons.filled.Videocam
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
import androidx.compose.material3.FilterChip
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
import com.wshuai.liyue.I18n
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.Source
import com.wshuai.liyue.Storage
import com.wshuai.liyue.Suggestion
import com.wshuai.liyue.Track
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.label
import com.wshuai.liyue.suggest
import com.wshuai.liyue.suggestNames
import com.wshuai.liyue.tr
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.formatBytes
import com.wshuai.liyue.player.libraryKey
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.platform.LocalContext

private val QUALITIES get() = listOf(
    com.wshuai.liyue.ORIGINAL to tr("原始音质 M4A · 推荐，不转码，每首 4–6 MB", "Original sound, M4A · recommended, not converted, 4 to 6 MB per song"),
    com.wshuai.liyue.SMALL to tr("省空间 M4A · 同样不转码，音质略低，每首约 3 MB", "Space saver, M4A · not converted either, slightly lower quality, about 3 MB per song"),
    "320" to tr("MP3 320 kbps · 每首约 10 MB", "MP3 320 kbps · about 10 MB per song"),
    "192" to tr("MP3 192 kbps · 每首约 6 MB", "MP3 192 kbps · about 6 MB per song"),
    "128" to tr("MP3 128 kbps · 每首约 4 MB", "MP3 128 kbps · about 4 MB per song"),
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
    // Pages in the order of the tab bar; swiping sideways moves between them.
    val pager = androidx.compose.foundation.pager.rememberPagerState { TAB_ORDER.size }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val tab = TAB_ORDER[pager.currentPage]
    val go: (Int) -> Unit = { id -> scope.launch { pager.animateScrollToPage(TAB_ORDER.indexOf(id)) } }
    var showSettings by remember { mutableStateOf(false) }
    val player by PlayerConnection.state.collectAsStateWithLifecycle()
    val showPlayer by openPlayer.collectAsStateWithLifecycle()
    val downloads by DownloadQueue.items.collectAsStateWithLifecycle()
    val active = downloads.count { !it.finished }
    val shared by vm.shared.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { if (shared > 0) pager.scrollToPage(TAB_ORDER.indexOf(0)) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(when (tab) { 0 -> tr("搜索", "Search"); 3 -> tr("发现", "Discover"); 1 -> tr("任务", "Tasks"); else -> tr("曲库", "Library") },
                        style = MaterialTheme.typography.headlineMedium)
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Outlined.Settings, contentDescription = tr("设置", "Settings"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
          Column {
            MiniPlayer(player, onExpand = { openPlayer.value = true })
            FloatingTabBar(tab, active, go)
          }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().onPreviewKeyEvent(::handleMediaKey)) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), key = { TAB_ORDER[it] }) { page ->
                Box(Modifier.fillMaxSize()) {
                    when (TAB_ORDER[page]) {
                        0 -> SearchTab(vm, onShowDownloads = { go(1) })
                        1 -> DownloadsTab(vm, downloads, onOpen)
                        3 -> Discover(discovery,vm) { keyDialog=true }
                        else -> LibraryTab(vm)
                    }
                }
            }
        }
    }

    if (showPlayer && player.current != null) NowPlayingSheet(player) { openPlayer.value = false }

    if (showSettings) SettingsSheet(vm, { showSettings=false;keyDialog=true }) { showSettings = false }
    if (keyDialog) KeyDialog(discovery) { keyDialog=false }
}

/** Tab ids from left to right, as the tab bar shows them: search, discover, tasks, library. */
private val TAB_ORDER = listOf(0, 3, 1, 2)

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
                Text(label, color = tint, fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item(0, tr("搜索", "Search"), Icons.Filled.Search)
        item(3, tr("发现", "Discover"), Icons.Filled.Explore)
        item(1, tr("任务", "Tasks"), Icons.Filled.Download, active)
        item(2, tr("曲库", "Library"), Icons.Filled.LibraryMusic)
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
    val video by vm.video.collectAsStateWithLifecycle()
    // The state of a row's button is that of the kind of file it would fetch.
    val byTrack = remember(downloads, video) {
        downloads.filter { (videoHeight(it.quality) != null) == video }.groupBy { it.track.id }.mapValues { it.value.first() }
    }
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
                placeholder = { Text(tr("歌名、歌手或链接", "Song, artist or link"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                    IconButton(enabled = query.isNotBlank() && !s.loading,
                        onClick = { focus.clearFocus(); vm.runSearch() }) {
                        Icon(Icons.Filled.Search, tr("搜索", "Search"), tint = Accent)
                    }
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.editQuery("") }) { Icon(Icons.Filled.Close, tr("清空", "Clear")) }
                    } else {
                        IconButton(onClick = {
                            clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let {
                                vm.editQuery(it.take(2048))
                            }
                        }) { Icon(Icons.Filled.ContentPaste, tr("粘贴", "Paste")) }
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
                Text(tr("▶  本地 · ", "▶  On device · ") + track.title + "  " + track.artist,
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
                        tr("$it（首次启动可能需要一分钟）", "$it (the first launch can take a minute)"),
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
                    if (s.loading) tr("正在查找相关歌曲…", "Searching for songs…") else tr("点放大镜或键盘搜索，查找在线结果", "Tap the magnifier or the keyboard's search key to look online"),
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
                    Text(tr("${result.tracks.size} 条结果", "${result.tracks.size} result${if (result.tracks.size == 1) "" else "s"}"), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                FilterChip(video, { vm.video.value = !video }, { Text(tr("MP4 视频", "MP4 video")) },
                    leadingIcon = { Icon(Icons.Filled.Videocam, null, Modifier.size(18.dp)) })
                if (result.tracks.size > 1) {
                    val all = result.tracks.isNotEmpty() && selected.size == result.tracks.size
                    TextButton(onClick = vm::toggleAll) { Text(if (all) tr("取消全选", "Deselect all") else tr("全选", "Select all"), color = Accent) }
                }
            }

            if (result.tracks.isEmpty()) {
                Text(
                    tr("没找到，试试歌手名加歌名，或去掉版本关键词。", "Nothing found. Try artist plus title, or leave out version words."),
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
                        onDevice = !video && libraryKey(t.fileName) in downloaded, video = video,
                        onCheck = { vm.toggle(t.id) },
                        onDownload = { vm.download(listOf(t)) },
                        onPlayDevice = { vm.playDownloadedTrack(t) },
                        onStream = t.url?.let { page -> {
                            com.wshuai.liyue.SecondSource.note(page, t.title, t.artist, t.durationSec)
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
                text = { Text(tr("下载选中的 ${selected.size} 首", "Download ${selected.size} song${if (selected.size == 1) "" else "s"}"), fontWeight = FontWeight.SemiBold) },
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
                Text(tr("最近搜索", "Recent searches"), Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = onClear) { Text(tr("清空历史", "Clear history"), color = Muted) }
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
                    Icon(Icons.Filled.Close, tr("删除 ${s.text}", "Remove ${s.text}"), tint = Muted, modifier = Modifier.size(20.dp))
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
        Text(tr("发现音乐", "Find music"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            tr("输入歌名、歌手或粘贴链接", "Type a song or artist, or paste a link"),
            color = Muted, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        listOf(
            tr("▶  YouTube 视频或播放列表", "▶  YouTube videos or playlists"),
            tr("●  Spotify 单曲、专辑或歌单", "●  Spotify songs, albums or playlists"),
            tr("↗  也可在 YouTube / Spotify 中点「分享」，再选择里乐", "↗  Or tap Share in YouTube / Spotify and choose Liyue"),
        ).forEach {
            Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(tr("按原始音质保存，带封面；也可以存 MP4 视频。", "Saved in original quality with cover art, or as MP4 video."), color = Accent, style = MaterialTheme.typography.bodyMedium)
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
private fun SourceBadge(track: Track) {
    Text(
        track.site,
        color = Muted, maxLines = 1, style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun ResultRow(
    track: Track,
    checked: Boolean,
    dl: DownloadItem?,
    onDevice: Boolean,
    video: Boolean,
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
                SourceBadge(track)
                val hint = remember(track.title) { versionHint(track.title) }
                if (hint != null && track.source == Source.YOUTUBE)
                    Text(" · ${label(hint)}", color = Accent, maxLines = 1, style = MaterialTheme.typography.bodySmall)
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
            Icon(Icons.Filled.PlayArrow, tr("直接播放", "Play now"), tint = Accent)
        }
        RowAction(dl, onDevice, video, onDownload, onPlayDevice)
    }
}

@Composable
private fun RowAction(dl: DownloadItem?, onDevice: Boolean, video: Boolean, onDownload: () -> Unit, onPlayDevice: () -> Unit) {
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
                Icon(Icons.Filled.CheckCircle, tr("已保存", "Saved"), tint = Accent, modifier = Modifier.size(24.dp))
            else -> {
                val failed = dl?.state == DlState.FAILED
                IconButton(onClick = if (onDevice) onPlayDevice else onDownload) {
                    Icon(
                        when {
                            onDevice -> Icons.Filled.PlayArrow
                            failed -> Icons.Filled.Refresh
                            video -> Icons.Filled.Videocam
                            else -> Icons.Filled.Download
                        },
                        when {
                            onDevice -> tr("播放已下载的歌曲", "Play downloaded song")
                            failed -> tr("重试下载", "Retry download")
                            video -> tr("下载 MP4 视频", "Download MP4 video")
                            else -> tr("下载", "Download")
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
        Text(tr("已保存", "Saved"), color = Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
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
                Text(tr("任务", "Tasks"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        if (active > 0) tr("$active 个进行中", "$active in progress") else null,
                        if (done > 0) tr("$done 个已完成", "$done finished") else null,
                        tr("保存到 ${Storage.displayPath}", "Saving to ${Storage.displayPath}"),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                )
            }
            if (downloads.any { it.interrupted }) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = { DownloadQueue.resumeInterrupted(ctx) }) { Text(tr("继续未完成", "Resume"), color = Accent, maxLines = 1) }
            }
            if (downloads.any { !it.finished }) {
                TextButton(onClick = vm::cancelAll) { Text(tr("全部取消", "Cancel all"), color = Danger, maxLines = 1) }
            }
            if (downloads.any { it.finished }) {
                TextButton(onClick = vm::clearFinished) { Text(tr("清除已完成", "Clear done"), color = Muted, maxLines = 1) }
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
                Text(tr("还没有任务", "No tasks yet"), color = Muted)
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
            !d.finished -> IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, tr("取消", "Cancel"), tint = Muted) }
            d.succeeded -> IconButton(onClick = onOpen) { Icon(Icons.Filled.PlayArrow, tr("播放", "Play"), tint = Accent) }
            else -> IconButton(onClick = onRetry) {
                Icon(Icons.Filled.Refresh, tr("重试", "Retry"),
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
            Text(tr("设置", "Settings"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))

            SettingsSection("语言 / Language") {
                val ctx = LocalContext.current
                val current = remember { I18n.mode(ctx) }
                // The two languages are always named in their own language.
                val languages = listOf(I18n.SYSTEM to tr("跟随系统", "System"), I18n.CHINESE to "中文", I18n.ENGLISH to "English")
                languages.forEachIndexed { i, (mode, name) ->
                    if (i > 0) SettingsDivider()
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = current == mode, role = Role.RadioButton) {
                                if (current != mode) {
                                    I18n.setMode(ctx, mode)
                                    activityOf(ctx)?.recreate()
                                }
                            }
                            .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == mode, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(name)
                    }
                }
            }

            SettingsSection(tr("下载", "Downloads")) {
                Text(
                    tr("音频格式（转成 MP3 会再压缩一次，只适合不支持 M4A 的老设备）", "Audio format (an MP3 is compressed a second time; only for old devices that cannot play M4A)"), style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                )
                (QUALITIES + listOf("256", "96").filter { it == quality }.map { it to "MP3 $it kbps" }).forEach { (value, label) ->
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
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    val settingsCtx = androidx.compose.ui.platform.LocalContext.current
                    var height by remember { mutableStateOf(videoHeight(videoQuality(settingsCtx))) }
                    Text(tr("MP4 视频最高清晰度", "Largest MP4 video"))
                    Text(tr("搜索结果上方打开「MP4 视频」后，下载会带画面，存到 ${Storage.videoPath}", "With “MP4 video” on above the search results, downloads keep the picture and go to ${Storage.videoPath}"),
                        style = MaterialTheme.typography.bodySmall, color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VIDEO_HEIGHTS.forEach { h -> FilterChip(height == h, { setVideoQuality(settingsCtx, h); height = h }, { Text(heightName(h)) }) }
                    }
                }
                SettingsDivider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("歌单文件夹", "Playlist folders"))
                        Text(
                            tr("按歌单和专辑分别存放", "Keep each playlist and album in its own folder"),
                            style = MaterialTheme.typography.bodySmall, color = Muted,
                        )
                    }
                    Switch(checked = subfolder, onCheckedChange = vm::setSubfolder)
                }
            }

            SettingsSection(tr("播放", "Playback")) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
                var skip by remember { mutableStateOf(prefs.getBoolean("skip_silence", false)) }
                var level by remember { mutableStateOf(prefs.getBoolean("normalize", false)) }
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("下载时统一音量", "Even out volume when downloading"))
                        Text(tr("新下载的歌响度拉到同一水平，不同来源不再忽大忽小", "Brings new downloads to the same loudness, whatever their source"), color = Muted, style = MaterialTheme.typography.bodySmall)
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
                        Text(tr("播放缓存", "Streaming cache"))
                        Text(
                            (if (cacheBytes < 0) tr("正在计算…", "Calculating…") else tr("已用 ${com.wshuai.liyue.player.formatBytes(cacheBytes)}", "${com.wshuai.liyue.player.formatBytes(cacheBytes)} used")) +
                                tr(" · 上限 512 MB。直接播放过的歌再听不用重新加载，满了自动清最久没听的", " · 512 MB limit. Streamed songs replay without loading again; the least recently played are removed when it is full"),
                            color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = cacheBytes > 0, onClick = {
                        cacheScope.launch {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.wshuai.liyue.player.StreamCache.clear(ctx) }
                            cacheBytes = 0
                        }
                    }) { Text(tr("清空", "Clear")) }
                }
                SettingsDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("跳过静音", "Skip silence"))
                        Text(tr("跳过歌曲里长时间的无声段落", "Skips long silent parts within songs"), color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.material3.Switch(checked = skip, onCheckedChange = {
                        skip = it; prefs.edit().putBoolean("skip_silence", it).apply()
                        com.wshuai.liyue.player.PlaybackService.live?.setSkipSilence(it)
                    })
                }
            }

            SettingsSection(tr("存储", "Storage")) {
                SettingsInfo(tr("存储位置", "Location"), Storage.displayPath)
                SettingsDivider()
                val lib = library
                SettingsInfo(
                    tr("本机歌曲", "Songs on this phone"),
                    if (lib == null) tr("正在扫描…", "Scanning…") else tr("${lib.size} 首 · ${formatBytes(lib.sumOf { it.sizeBytes })}", "${lib.size} song${if (lib.size == 1) "" else "s"} · ${formatBytes(lib.sumOf { it.sizeBytes })}"),
                )
                SettingsDivider()
                Text(
                    tr("这些歌曲会出现在任何音乐播放器中，无需联网即可播放。", "These songs show up in any music player and play offline."),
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
                    Text(tr("Keenable 账号与用量", "Keenable account and usage"), Modifier.weight(1f))
                    Text("›", color = Muted, style = MaterialTheme.typography.titleLarge)
                }
            }

            Box(Modifier.padding(top = 20.dp)) { AiSettingsSection() }

            Box(Modifier.padding(top = 20.dp)) { BackupSection(onRestored = vm::reloadAfterRestore) }

            Text(
                tr("个人版 · 不自动更新", "Personal build · no automatic updates"), color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp),
            )
        }
    }
}

/** The activity behind [ctx], which may be wrapped by a theme or a dialog. */
private tailrec fun activityOf(ctx: android.content.Context): android.app.Activity? = when (ctx) {
    is android.app.Activity -> ctx
    is android.content.ContextWrapper -> activityOf(ctx.baseContext)
    else -> null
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
