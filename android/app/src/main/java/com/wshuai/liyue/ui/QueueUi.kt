package com.wshuai.liyue.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlayerState
import com.wshuai.liyue.player.QueueEntry
import com.wshuai.liyue.player.isStreamId
import com.wshuai.liyue.player.queueMoveTarget
import com.wshuai.liyue.tr
import kotlin.math.abs
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// --------------------------------------------------------------------------- Pure logic

/** One key per row that stays with its song when rows move; a song queued twice gets a number. */
internal fun queueKeys(mediaIds: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return mediaIds.map { id ->
        val n = seen[id] ?: 0
        seen[id] = n + 1
        "$n|$id"
    }
}

/**
 * Where the row at [from] lands when dragged [offset] pixels (down is positive): it takes a
 * neighbour's place once it covers more than half of it.
 */
internal fun dropIndex(from: Int, offset: Float, count: Int, height: (Int) -> Int): Int {
    if (from !in 0 until count) return from
    var to = from
    var passed = 0f
    val step = if (offset > 0f) 1 else -1
    while (to + step in 0 until count) {
        val h = height(to + step)
        if (abs(offset) <= passed + h / 2f) break
        passed += h
        to += step
    }
    return to
}

/** How far [row] steps aside while a row of [height] is dragged from [from] to [to]. */
internal fun rowShift(row: Int, from: Int, to: Int, height: Int): Int = when (row) {
    in (from + 1)..to -> -height
    in to until from -> height
    else -> 0
}

/** The player indices behind two display positions, or null when there is nothing to move. */
internal fun realMove(rows: List<QueueEntry>, from: Int, to: Int): Pair<Int, Int>? {
    val a = rows.getOrNull(from) ?: return null
    val b = rows.getOrNull(to) ?: return null
    return if (from == to) null else a.index to b.index
}

/** The unshuffled queue as the player will report it after the move. */
internal fun moveRow(rows: List<QueueEntry>, from: Int, to: Int): List<QueueEntry> {
    if (from !in rows.indices || to !in rows.indices || from == to) return rows
    val out = rows.toMutableList()
    out.add(to, out.removeAt(from))
    return out.mapIndexed { i, e -> if (e.index == i) e else e.copy(index = i) }
}

/** Where the row at [index] ends up after another (or itself) moves from [from] to [to]. */
internal fun indexAfterMove(index: Int, from: Int, to: Int): Int = when (index) {
    from -> to
    in (from + 1)..to -> index - 1
    in to until from -> index + 1
    else -> index
}

/** Pixels to scroll this frame while a dragged row sticks out of the list; 0 inside it. */
internal fun edgeScroll(top: Float, bottom: Float, start: Float, end: Float, max: Float): Float = when {
    top < start -> ((top - start) * 0.2f).coerceAtLeast(-max)
    bottom > end -> ((bottom - end) * 0.2f).coerceAtMost(max)
    else -> 0f
}

/** Playing time left, or null as soon as one duration is unknown (streamed songs). */
internal fun remainingMs(currentLeft: Long?, upcoming: List<Long?>, speed: Float = 1f): Long? {
    var sum = currentLeft ?: return null
    for (ms in upcoming) sum += ms?.takeIf { it > 0 } ?: return null
    return if (speed > 0f) (sum / speed).toLong() else sum
}

internal fun remainingLabel(count: Int, ms: Long?): String {
    val songs = if (count == 0) tr("后面没有歌了", "Nothing up next") else tr("还剩 $count 首", "$count ${if (count == 1) "song" else "songs"} left")
    if (ms == null) return songs
    val minutes = ((ms + 30_000) / 60_000).coerceAtLeast(1)
    val time = when {
        minutes < 60 -> tr("$minutes 分钟", "$minutes min")
        minutes % 60 == 0L -> tr("${minutes / 60} 小时", "${minutes / 60} h")
        else -> tr("${minutes / 60} 小时 ${minutes % 60} 分钟", "${minutes / 60} h ${minutes % 60} min")
    }
    return tr("$songs · 约 $time", "$songs · about $time")
}

// --------------------------------------------------------------------------- Queue sheet

/** What the list shows; ahead of the player for the moment between a drop and its confirmation. */
private data class QueueView(val rows: List<QueueEntry>, val current: Int)

private class QueueDrag(val from: Int, val key: String, val startTop: Float, val height: Int) {
    var pointer by mutableFloatStateOf(0f)
    var scrolled by mutableFloatStateOf(0f)
    val offset: Float get() = pointer + scrolled
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueSheet(s: PlayerState, onMenu: (QueueEntry, List<MenuExtra>) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Half open, the undo bar at the bottom would be off screen.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Surface1,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) { QueueContent(s, onMenu) }
}

@Composable
private fun QueueContent(s: PlayerState, onMenu: (QueueEntry, List<MenuExtra>) -> Unit) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    // One finished song stays visible above the current one.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (s.index - 1).coerceAtLeast(0))
    var view by remember(s.queue, s.index, s.shuffle) { mutableStateOf(QueueView(s.queue, s.index)) }
    // Any change of the queue itself ends a drag: its positions no longer mean the same.
    var drag by remember(s.queue, s.shuffle) { mutableStateOf<QueueDrag?>(null) }
    val rows = view.rows
    val current = view.current
    val keys = remember(rows) { queueKeys(rows.map { it.mediaId }) }
    val heights = remember { HashMap<String, Int>() }
    val d = drag
    val target by remember(d, rows, keys) {
        derivedStateOf { if (d == null) -1 else dropIndex(d.from, d.offset, rows.size) { heights[keys[it]] ?: d.height } }
    }
    val canDrag = !s.shuffle && rows.size > 1

    val maxStep = with(LocalDensity.current) { 14.dp.toPx() }
    LaunchedEffect(d) {
        if (d == null) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val info = listState.layoutInfo
            val top = d.startTop + d.pointer
            val step = edgeScroll(top, top + d.height, info.viewportStartOffset.toFloat(), info.viewportEndOffset.toFloat(), maxStep)
            if (step != 0f) d.scrolled += listState.scrollBy(step)
        }
    }

    fun move(from: Int, to: Int) {
        val (a, b) = realMove(rows, from, to) ?: return
        // Otherwise the list would follow its first visible row when that is the one moved.
        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        view = QueueView(moveRow(rows, from, to), indexAfterMove(current, from, to))
        PlayerConnection.move(a, b)
    }

    /** Takes [entries] out and offers to put them back where they were. */
    fun remove(entries: List<QueueEntry>, message: String) {
        // From the back, so the indices of the others stay right.
        entries.sortedByDescending { it.index }.forEach { PlayerConnection.removeAt(it.index) }
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val answer = snackbar.showSnackbar(message, actionLabel = tr("撤销", "Undo"), duration = SnackbarDuration.Long)
            if (answer == SnackbarResult.ActionPerformed)
                entries.sortedBy { it.index }.forEach { PlayerConnection.insertAt(ctx, it.index, it) }
        }
    }

    Column(Modifier.fillMaxWidth().fillMaxHeight(0.7f)) {
        QueueHeader(s, rows, current) { upcoming -> remove(upcoming, tr("已清空后面的 ${upcoming.size} 首", "Removed ${upcoming.size} upcoming ${if (upcoming.size == 1) "song" else "songs"}")) }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(), state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            ) {
                itemsIndexed(rows, key = { i, _ -> keys[i] }) { i, e ->
                    val key = keys[i]
                    val lifted = d?.key == key
                    val aside = if (d == null || lifted) 0f else rowShift(i, d.from, target, d.height).toFloat()
                    val shift by animateFloatAsState(aside, if (d == null) snap<Float>() else tween<Float>(160), label = "queueRow")
                    QueueRow(
                        e, playing = i == current, lifted = lifted,
                        modifier = Modifier
                            .onSizeChanged { heights[key] = it.height }
                            .zIndex(if (lifted) 1f else 0f)
                            // On the drop the rows already are in their new places: no leftover shift.
                            .graphicsLayer { translationY = if (d == null) 0f else if (lifted) d.offset else shift },
                        onRemove = { remove(listOf(e), tr("已从队列移除", "Removed from queue")) },
                        onLong = {
                            onMenu(e, listOfNotNull(
                                if (canDrag && current >= 0 && i != current && i != current + 1) MenuExtra(Icons.AutoMirrored.Filled.PlaylistPlay, tr("移到下一首播放", "Play next")) { move(i, if (i > current) current + 1 else current) } else null,
                                if (i != current) MenuExtra(Icons.Filled.Close, tr("移出队列", "Remove from the queue")) { remove(listOf(e), tr("已从队列移除", "Removed from queue")) } else null,
                            ))
                        },
                        onClick = { PlayerConnection.skipTo(e.index) },
                    ) {
                        QueueDragHandle(
                            e.title, enabled = canDrag,
                            onStart = {
                                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                                if (item != null) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    drag = QueueDrag(i, key, item.offset.toFloat(), item.size)
                                }
                            },
                            onDrag = { dy -> drag?.let { it.pointer += dy } },
                            onEnd = {
                                val done = drag
                                drag = null
                                if (done != null) move(done.from, dropIndex(done.from, done.offset, rows.size) { heights[keys[it]] ?: done.height })
                            },
                            onCancel = { drag = null },
                            onUp = queueMoveTarget(i, -1, rows.size)?.let { to -> { move(i, to) } },
                            onDown = queueMoveTarget(i, 1, rows.size)?.let { to -> { move(i, to) } },
                        )
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun QueueHeader(s: PlayerState, rows: List<QueueEntry>, current: Int, onClear: (List<QueueEntry>) -> Unit) {
    val ctx = LocalContext.current
    // Queue entries carry no duration, so local ones are looked up once per opened sheet.
    val durations by produceState(emptyMap<String, Long>()) {
        value = LocalLibrary.load(ctx).associate { it.id.toString() to it.durationMs }
    }
    val upcoming = remember(rows, current) { if (current < 0) emptyList() else rows.drop(current + 1) }
    val times = remember(upcoming, durations) { upcoming.map { durations[it.mediaId] } }
    val left = if (s.durationMs > 0) (s.durationMs - s.positionMs).coerceAtLeast(0) else null
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("播放队列 · ${rows.size} 首", "Queue · ${rows.size} ${if (rows.size == 1) "song" else "songs"}"), style = MaterialTheme.typography.titleMedium)
                Text(remainingLabel(upcoming.size, remainingMs(left, times, s.speed)), color = Muted,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (upcoming.isNotEmpty()) TextButton(
                onClick = { onClear(upcoming) },
                modifier = Modifier.semantics { contentDescription = tr("清空当前歌曲后面的队列", "Clear the queue after the current song") },
            ) { Text(tr("清空后面的", "Clear upcoming")) }
        }
        if (s.shuffle) Text(tr("随机播放时不能拖动排序，关闭随机播放后即可", "Turn off shuffle to reorder the queue"), color = Muted,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    }
}

/** The playing row has no remove button. */
@Composable
private fun QueueRow(
    e: QueueEntry, playing: Boolean, lifted: Boolean, modifier: Modifier,
    onRemove: () -> Unit, onLong: () -> Unit, onClick: () -> Unit, handle: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (lifted) Surface3 else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).songTap(onLong, onClick = onClick).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArt(e.uri, 40.dp, 6.dp, maxPx = 128)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) Accent else Color.Unspecified,
                    fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                val online = isStreamId(e.mediaId)
                if (online || e.artist.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (online) {
                        Text(tr("在线", "Online"), color = Accent, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Surface3).padding(horizontal = 5.dp, vertical = 1.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(e.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (playing) Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.GraphicEq, tr("正在播放", "Now playing"), tint = Accent, modifier = Modifier.size(20.dp))
        } else IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.Close, tr("从队列移除 ${e.title}", "Remove ${e.title} from queue"), modifier = Modifier.size(18.dp))
        }
        handle()
    }
}

/** Long-press and drag to reorder. Screen readers get "move up" and "move down" actions instead. */
@Composable
private fun QueueDragHandle(
    title: String, enabled: Boolean,
    onStart: () -> Unit, onDrag: (Float) -> Unit, onEnd: () -> Unit, onCancel: () -> Unit,
    onUp: (() -> Unit)?, onDown: (() -> Unit)?,
) {
    val start by rememberUpdatedState(onStart)
    val dragBy by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    // Pinned while dragged: the list would otherwise drop the row, and the gesture with it,
    // once its own place scrolls out of view.
    val container = LocalPinnableContainer.current
    val pin = remember { arrayOfNulls<PinnableContainer.PinnedHandle>(1) }
    fun unpin() {
        val held = pin[0]
        pin[0] = null
        // Throws if the list has already let go of the row itself.
        runCatching { held?.release() }
    }
    DisposableEffect(enabled, container) { onDispose { unpin() } }
    val gesture = if (!enabled) Modifier else Modifier.pointerInput(container) {
        detectDragGesturesAfterLongPress(
            onDragStart = { unpin(); pin[0] = container?.pin(); start() },
            onDragEnd = { unpin(); end() },
            onDragCancel = { unpin(); cancel() },
            onDrag = { change, amount -> change.consume(); dragBy(amount.y) },
        )
    }
    Box(
        Modifier.size(40.dp).then(gesture).semantics {
            contentDescription = if (enabled) tr("长按拖动排序 $title", "Hold and drag to reorder $title") else tr("随机播放时不能排序", "Cannot reorder while shuffling")
            if (enabled) customActions = listOfNotNull(
                onUp?.let { CustomAccessibilityAction(tr("上移", "Move up")) { it(); true } },
                onDown?.let { CustomAccessibilityAction(tr("下移", "Move down")) { it(); true } },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.DragHandle, null, tint = if (enabled) Muted else Muted.copy(alpha = 0.35f), modifier = Modifier.size(22.dp))
    }
}
