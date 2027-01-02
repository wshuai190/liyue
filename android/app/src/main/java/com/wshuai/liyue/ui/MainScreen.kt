package com.wshuai.liyue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.DownloadQueue
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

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

/** The pages in the order of the tab bar; swiping sideways moves between them. */
internal enum class Page { SEARCH, DISCOVER, TASKS, LIBRARY }

@Composable
fun MainScreen(vm: MainViewModel, onOpen: (String) -> Unit, openPlayer: MutableStateFlow<Boolean>) {
    val discovery: com.wshuai.liyue.DiscoveryVM = androidx.lifecycle.viewmodel.compose.viewModel()
    var keyDialog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val pager = androidx.compose.foundation.pager.rememberPagerState { Page.entries.size }
    val scope = rememberCoroutineScope()
    val desk = remember { SongDesk(vm, scope) { page -> pager.animateScrollToPage(page.ordinal) } }
    val place = rememberMiniPlace()
    val shared by vm.shared.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { if (shared > 0) pager.scrollToPage(Page.SEARCH.ordinal) }

    val density = LocalDensity.current
    var tabs by remember { mutableStateOf(0.dp) }
    val dock = tabs + place.space()
    val settings = { showSettings = true }
    CompositionLocalProvider(LocalSongDesk provides desk, LocalDockSpace provides dock, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).onPreviewKeyEvent(::handleMediaKey)) {
            androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
                Box(Modifier.fillMaxSize()) {
                    when (Page.entries[page]) {
                        Page.SEARCH -> SearchTab(vm, settings)
                        Page.DISCOVER -> Discover(discovery, vm, { keyDialog = true }, settings)
                        Page.TASKS -> TasksTab(vm, onOpen, settings)
                        Page.LIBRARY -> LibraryTab(vm, settings)
                    }
                }
            }
            // The content fades out behind the dock instead of ending above it.
            val ground = MaterialTheme.colorScheme.background
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(dock + 20.dp)
                .background(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.3f to ground.copy(alpha = 0.9f), 0.5f to ground)))
            SnackbarHost(desk.messages, Modifier.align(Alignment.BottomCenter).padding(bottom = dock)) {
                Snackbar(it, shape = RoundedCornerShape(18.dp), containerColor = Surface3, contentColor = MaterialTheme.colorScheme.onSurface, actionColor = Accent)
            }
            TabBar(pager, desk::show, Modifier.align(Alignment.BottomCenter).onSizeChanged { tabs = with(density) { it.height.toDp() } })
            MiniPlayer(place, tabs, onExpand = { openPlayer.value = true }) {
                PlayerConnection.state.value.current?.let { desk.open(menuOf(it, vm.library.value.orEmpty(), Place.PLAYING)) }
            }
        }
        FullPlayer(vm, openPlayer)
        SongDeskHost(desk, vm) { openPlayer.value = false }
    }

    if (showSettings) SettingsSheet(vm, { showSettings = false; keyDialog = true }) { showSettings = false }
    if (keyDialog) KeyDialog(discovery) { keyDialog = false }
}

/** Apart from the rest of the screen, because the player's state changes twice a second while it is open. */
@Composable
private fun FullPlayer(vm: MainViewModel, open: MutableStateFlow<Boolean>) {
    val shown by open.collectAsStateWithLifecycle()
    if (!shown) return
    val player by PlayerConnection.state.collectAsStateWithLifecycle()
    if (player.current != null) NowPlayingSheet(player, { vm.library.value.orEmpty() }) { open.value = false }
}

/** Floating pill navigation: one rounded bar with the selected tab highlighted inside it. A finger drawn along it changes the page, too. */
@Composable
private fun TabBar(pager: androidx.compose.foundation.pager.PagerState, onSelect: (Page) -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(50)
    val tab = pager.targetPage
    val active by remember { DownloadQueue.items.map { list -> list.count { !it.finished } }.distinctUntilChanged() }.collectAsStateWithLifecycle(0)
    val haptics = LocalHapticFeedback.current
    Row(
        modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp)
            .fillMaxWidth().height(64.dp)
            .shadow(18.dp, shape).clip(shape).background(Surface1)
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), shape)
            .pointerInput(Unit) {
                var at = -1
                detectHorizontalDragGestures(onDragStart = { at = -1 }) { change, _ ->
                    change.consume()
                    val over = (change.position.x / size.width * Page.entries.size).toInt().coerceIn(0, Page.entries.size - 1)
                    if (over != at) {
                        if (at >= 0 || over != pager.targetPage) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(Page.entries[over])
                        }
                        at = over
                    }
                }
            }
            .padding(6.dp),
    ) {
        @Composable
        fun item(page: Page, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, badge: Int = 0) {
            val selected = tab == page.ordinal
            val tint = if (selected) Accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(shape)
                    .background(if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab) { onSelect(page) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
                }
                Text(label, color = tint, fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item(Page.SEARCH, tr("搜索", "Search"), Icons.Filled.Search)
        item(Page.DISCOVER, tr("发现", "Discover"), Icons.Filled.Explore)
        item(Page.TASKS, tr("任务", "Tasks"), Icons.Filled.Download, active)
        item(Page.LIBRARY, tr("曲库", "Library"), Icons.Filled.LibraryMusic)
    }
}
