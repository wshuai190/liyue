package com.wshuai.liyue.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.player.Favourites
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlayerState
import com.wshuai.liyue.tr
import kotlin.math.abs
import kotlin.math.roundToInt

private fun fmt(ms: Long) = formatDuration((ms / 1000).toInt()).ifEmpty { "0:00" }

@Composable
private fun PlayPauseButton(s: PlayerState, size: Int, onAccent: Boolean) {
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .background(if (onAccent) Accent else Color.Transparent)
            .clickable { PlayerConnection.togglePlay() },
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (onAccent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        if (s.buffering) CircularProgressIndicator(Modifier.size((size / 2).dp), color = tint, strokeWidth = 2.dp)
        else Icon(
            if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            if (s.isPlaying) tr("暂停", "Pause") else tr("播放", "Play"),
            tint = tint, modifier = Modifier.size((size * 0.55f).dp),
        )
    }
}

// --------------------------------------------------------------------------- Full player
/** Two background colours taken from the cover: its average hue, darkened. Neutral without a cover. */
@Composable
private fun artColors(uri: android.net.Uri): Pair<Color, Color> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val neutral = MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.background
    val target by androidx.compose.runtime.produceState(neutral, uri) {
        val art = EmbeddedArt.load(ctx, uri, 64) ?: run { value = neutral; return@produceState }
        val px = art.toPixelMap()
        var r = 0f; var g = 0f; var b = 0f; var n = 0
        for (y in 0 until px.height step 4) for (x in 0 until px.width step 4) {
            val c = px[x, y]; r += c.red; g += c.green; b += c.blue; n++
        }
        if (n == 0) { value = neutral; return@produceState }
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV((r / n * 255).toInt(), (g / n * 255).toInt(), (b / n * 255).toInt(), hsv)
        val sat = hsv[1].coerceAtMost(0.55f)
        value = Color.hsv(hsv[0], sat, 0.42f) to Color.hsv(hsv[0], sat * 0.9f, 0.10f)
    }
    val top by androidx.compose.animation.animateColorAsState(target.first, androidx.compose.animation.core.tween(420), label = "top")
    val bottom by androidx.compose.animation.animateColorAsState(target.second, androidx.compose.animation.core.tween(420), label = "bottom")
    return top to bottom
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NowPlayingSheet(s: PlayerState, library: () -> List<LocalTrack>, onDismiss: () -> Unit) {
    val cur = s.current ?: return
    val desk = LocalSongDesk.current
    val menu = { PlayerConnection.state.value.current?.let { desk.open(menuOf(it, library(), Place.PLAYING)) }; Unit }
    val (top, bottom) = artColors(cur.uri)
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = bottom,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        dragHandle = null,
    ) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.97f)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, bottom)))
                .focusRequester(focus).focusable().onPreviewKeyEvent(::handlePlayerKey)
                .padding(horizontal = 20.dp),
        ) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.KeyboardArrowDown, tr("收起", "Close player"), modifier = Modifier.size(30.dp)) }
                Spacer(Modifier.weight(1f))
                Text(if (showLyrics) tr("歌词", "Lyrics") else tr("正在播放", "Now playing"), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showLyrics = !showLyrics }) {
                    Icon(Icons.Filled.Lyrics, tr("歌词", "Lyrics"), tint = if (showLyrics) Accent else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = menu) { Icon(Icons.Filled.MoreVert, tr("更多操作", "More options")) }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (showLyrics) LyricsPane(s)
                else SwipeCover(cur.uri, hasNext = s.index < s.queue.lastIndex || s.repeatMode == Player.REPEAT_MODE_ALL, hasPrevious = s.index > 0, onLong = menu) { showLyrics = true }
            }
            NowPlayingHeader(s)
            PlayerTools(s, onQueue = { showQueue = true })
            Spacer(Modifier.height(18.dp))
        }
    }
    if (showQueue) QueueSheet(s, onMenu = { e, own -> desk.open(menuOf(e, library(), if (e.index == s.current?.index) Place.PLAYING else Place.QUEUE, own)) }) { showQueue = false }
}

/** The cover follows the finger: to the left comes the next song, to the right the one before. */
@Composable
private fun SwipeCover(uri: android.net.Uri, hasNext: Boolean, hasPrevious: Boolean, onLong: () -> Unit, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    var shift by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(1) }
    val fast = with(LocalDensity.current) { 1000.dp.toPx() }
    val next by rememberUpdatedState(hasNext)
    val previous by rememberUpdatedState(hasPrevious)
    val drag = rememberDraggableState { by ->
        // At either end of the queue it gives way only a little.
        shift += if (shift + by < 0 && !next || shift + by > 0 && !previous) by * 0.25f else by
    }
    TrackArt(uri, size = null, corner = 24.dp, maxPx = 1024, modifier = Modifier.fillMaxWidth().aspectRatio(1f)
        .onSizeChanged { width = it.width }
        .graphicsLayer {
            translationX = shift
            alpha = 1f - abs(shift) / width * 0.6f
        }
        .draggable(drag, Orientation.Horizontal, onDragStopped = { speed ->
            val left = shift < 0
            val far = abs(shift) > width * 0.28f || abs(speed) > fast && (speed < 0) == left
            if (far && if (left) next else previous) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                val out = if (left) -width.toFloat() else width.toFloat()
                animate(shift, out, animationSpec = tween(140)) { v, _ -> shift = v }
                if (left) PlayerConnection.next() else PlayerConnection.previousSong()
                shift = -out
            }
            animate(shift, 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> shift = v }
        })
        .semantics {
            customActions = listOf(
                CustomAccessibilityAction(tr("下一首", "Next")) { PlayerConnection.next(); true },
                CustomAccessibilityAction(tr("上一首", "Previous")) { PlayerConnection.previousSong(); true },
            )
        }
        .songTap(onLong, onClick = onClick))
}

/** Scrolling lyrics with their tools; see LyricsUi.kt. */
@Composable
private fun LyricsPane(s: PlayerState) = LyricsContent(s)

/** Speeds the tool row steps through; one set elsewhere goes back to normal first. */
private val speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)

internal fun nextSpeed(now: Float): Float {
    val at = speeds.indexOfFirst { abs(it - now) < 0.01f }
    return if (at < 0) 1f else speeds[(at + 1) % speeds.size]
}

internal fun playbackSpeedLabel(speed: Float): String =
    String.format(java.util.Locale.ROOT, "%.2f", speed).trimEnd('0').trimEnd('.') + "x"

/** One tool: an icon over a short label, so that four of them fit a narrow screen. */
@Composable
private fun ToolButton(
    icon: ImageVector, label: String, description: String, modifier: Modifier = Modifier,
    active: Boolean = false, onClick: () -> Unit,
) {
    val tint = if (active) Accent else MaterialTheme.colorScheme.onSurface
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }.padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Bottom tool row: sleep timer, speed, volume and queue. */
@Composable
private fun PlayerTools(s: PlayerState, onQueue: () -> Unit) {
    val sleepAt by PlayerConnection.sleepAt.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var volume by remember { mutableStateOf(false) }
    if (volume) VolumeBar(s)
    val radioNow by com.wshuai.liyue.ListenRadio.now.collectAsStateWithLifecycle()
    radioNow?.let { now ->
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("随便听听", "Radio"), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { com.wshuai.liyue.ListenRadio.dislikeCurrent(com.wshuai.liyue.DislikeScope.SONG) }) {
                Text(tr("不喜欢这首", "Dislike song"), color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            }
            if (now.singer != null) TextButton(onClick = { com.wshuai.liyue.ListenRadio.dislikeCurrent(com.wshuai.liyue.DislikeScope.SINGER) }) {
                Text(tr("不喜欢${now.singer}", "Dislike ${now.singer}"), color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(30.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.40f))
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(30.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            val afterTrack = sleepAt == PlayerConnection.SLEEP_AFTER_TRACK
            // positionMs ticks while playing, which keeps this countdown fresh.
            val left = sleepAt?.takeIf { !afterTrack }?.let { ((it - System.currentTimeMillis()).coerceAtLeast(0) + 59_999) / 60_000 }
            ToolButton(
                Icons.Filled.Bedtime,
                label = if (afterTrack) tr("播完停", "After song") else if (left != null) tr("$left 分钟", "$left min") else tr("定时", "Timer"),
                description = if (afterTrack) tr("定时停止：播完这首停", "Sleep timer: stops after this song") else if (left != null) tr("定时停止：$left 分钟后停", "Sleep timer: stops in $left min") else tr("定时停止", "Sleep timer"),
                modifier = Modifier.fillMaxWidth(), active = sleepAt != null,
            ) { menu = true }
            androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                for (m in listOf(15, 30, 45, 60, 90)) androidx.compose.material3.DropdownMenuItem(
                    text = { Text(tr("$m 分钟后停止", "Stop in $m minutes")) }, onClick = { PlayerConnection.sleepIn(m); menu = false })
                androidx.compose.material3.DropdownMenuItem(text = { Text(tr("播完这首停止", "Stop after this song")) }, onClick = { PlayerConnection.sleepAfterTrack(); menu = false })
                if (sleepAt != null) androidx.compose.material3.DropdownMenuItem(text = { Text(tr("取消定时", "Turn off timer"), color = Danger) }, onClick = { PlayerConnection.sleepIn(0); menu = false })
            }
        }
        val normal = abs(s.speed - 1f) < 0.01f
        ToolButton(
            Icons.Filled.Speed, label = if (normal) tr("倍速", "Speed") else playbackSpeedLabel(s.speed),
            description = tr("播放速度 ${playbackSpeedLabel(s.speed)}，点按切换到 ${playbackSpeedLabel(nextSpeed(s.speed))}", "Playback speed ${playbackSpeedLabel(s.speed)}, tap for ${playbackSpeedLabel(nextSpeed(s.speed))}"),
            modifier = Modifier.weight(1f), active = !normal,
        ) { PlayerConnection.setSpeed(nextSpeed(s.speed)) }
        ToolButton(
            if (s.volume == 0f) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, label = tr("音量", "Volume"),
            description = if (volume) tr("收起音量", "Hide volume") else tr("调节音量", "Adjust volume"), modifier = Modifier.weight(1f), active = volume,
        ) { volume = !volume }
        ToolButton(
            Icons.Filled.QueueMusic, label = tr("队列 ${s.queue.size}", "Queue ${s.queue.size}"),
            description = tr("播放队列，${s.queue.size} 首", "Queue, ${s.queue.size} ${if (s.queue.size == 1) "song" else "songs"}"), modifier = Modifier.weight(1f), onClick = onQueue,
        )
    }
}

/** Hardware-keyboard and headset controls while the player is open. */
private fun handlePlayerKey(e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    return when (e.key) {
        Key.Spacebar, Key.MediaPlayPause -> { PlayerConnection.togglePlay(); true }
        Key.DirectionLeft -> { PlayerConnection.seekBy(-5_000); true }
        Key.DirectionRight -> { PlayerConnection.seekBy(5_000); true }
        Key.DirectionUp -> { PlayerConnection.volumeStep(0.05f); true }
        Key.DirectionDown -> { PlayerConnection.volumeStep(-0.05f); true }
        Key.MediaNext -> { PlayerConnection.next(); true }
        Key.MediaPrevious -> { PlayerConnection.previous(); true }
        Key.N -> { PlayerConnection.next(); true }
        Key.P -> { PlayerConnection.previous(); true }
        Key.S -> { PlayerConnection.toggleShuffle(); true }
        Key.R -> { PlayerConnection.cycleRepeat(); true }
        else -> false
    }
}

@Composable
private fun FavouriteButton(uri: String) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val stars by Favourites.stars(ctx).collectAsStateWithLifecycle()
    val starred = uri in stars
    IconButton(onClick = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        Favourites.toggle(ctx, uri)
    }) {
        Icon(
            if (starred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            if (starred) tr("取消收藏", "Remove from favourites") else tr("收藏", "Add to favourites"),
            tint = if (starred) Accent else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun NowPlayingHeader(s: PlayerState) {
    val cur = s.current ?: return
    Column {
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(cur.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(cur.artist.ifBlank { tr("未知歌手", "Unknown artist") }, style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Favourites are files in the library, so a streamed song has no heart.
            if (cur.mediaId.toLongOrNull() != null) FavouriteButton(cur.uri.toString())
        }
        s.message?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        SeekBar(s)
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = MaterialTheme.colorScheme.onSurface
            IconButton(onClick = { PlayerConnection.toggleShuffle() }) {
                Icon(Icons.Filled.Shuffle, tr("随机播放", "Shuffle"), tint = if (s.shuffle) Accent else on.copy(alpha = 0.6f))
            }
            IconButton(onClick = { PlayerConnection.previous() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipPrevious, tr("上一首", "Previous"), modifier = Modifier.size(38.dp))
            }
            PlayPauseButton(s, size = 76, onAccent = false)
            IconButton(onClick = { PlayerConnection.next() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipNext, tr("下一首", "Next"), modifier = Modifier.size(38.dp))
            }
            IconButton(onClick = { PlayerConnection.cycleRepeat() }) {
                Icon(
                    if (s.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    tr("循环", "Repeat"), tint = if (s.repeatMode == Player.REPEAT_MODE_OFF) on.copy(alpha = 0.6f) else Accent,
                )
            }
        }
    }
}

@Composable
private fun VolumeBar(s: PlayerState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (s.volume == 0f) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
            contentDescription = tr("音量", "Volume"),
            tint = Muted,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Slider(
            value = s.volume,
            onValueChange = { PlayerConnection.setVolume(it) },
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.onSurface, activeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f), inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)),
        )
        Spacer(Modifier.width(8.dp))
        Text("${(s.volume * 100).roundToInt()}%", color = Muted, fontSize = 12.sp, modifier = Modifier.width(40.dp))
    }
}

@Composable
private fun SeekBar(s: PlayerState) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = s.durationMs.coerceAtLeast(1)
    val value = dragging ?: (s.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    Slider(
        value = value,
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { PlayerConnection.seekTo((it * dur).toLong()) }
            dragging = null
        },
        enabled = s.durationMs > 0,
        colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.onSurface, activeTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f), inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)),
    )
    Row(Modifier.fillMaxWidth()) {
        Text(fmt((value * dur).toLong()), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(fmt(s.durationMs), color = Muted, fontSize = 12.sp)
    }
}

@Composable
fun OfflineChip() {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.DownloadDone, null, tint = Accent, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(tr("离线", "Offline"), color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
