package com.wshuai.liyue.ui

import android.content.SharedPreferences
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.tr
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Where the small player rests: the bar above the tabs, or a round cover at the [right] or left, [height] of the way down. */
internal data class MiniRest(val bubble: Boolean = false, val right: Boolean = true, val height: Float = 1f) {
    fun write() = "${if (bubble) "bubble" else "bar"}:${if (right) "right" else "left"}:$height"

    companion object {
        fun read(text: String?): MiniRest {
            val (kind, side, height) = text?.split(':')?.takeIf { it.size == 3 } ?: return MiniRest()
            return MiniRest(kind == "bubble", side != "left", height.toFloatOrNull()?.takeIf { it in 0f..1f } ?: 1f)
        }
    }
}

private val Ball = 56.dp
private val BarMargin = 16.dp
private val BallMargin = 10.dp
private const val KEY = "mini_player"

/** The small player's place, and the movements between its two shapes. */
@Stable
internal class MiniPlace(private val prefs: SharedPreferences, private val scope: CoroutineScope) {
    var rest by mutableStateOf(MiniRest.read(prefs.getString(KEY, null)))
        private set

    /** 0 is the bar, 1 the bubble. Follows the finger, so only layout and drawing may read it. */
    var shrink by mutableFloatStateOf(if (rest.bubble) 1f else 0f)
        private set

    /** How far the bubble was pulled from where it rests. */
    var pulled by mutableStateOf(Offset.Zero)
        private set

    /** Height of the bar in pixels, 0 before it was ever shown. */
    var bar by mutableIntStateOf(0)

    // The room the bubble can move in, from the last layout.
    internal var left = 0f
    internal var right = 0f
    internal var top = 0f
    internal var bottom = 0f

    private var moving: Job? = null
    private var dragged = 0f

    fun x(r: MiniRest = rest) = if (r.right) right else left
    fun y(r: MiniRest = rest) = lerp(top, bottom, r.height)

    private fun keep(next: MiniRest) {
        rest = next
        prefs.edit().putString(KEY, next.write()).apply()
    }

    fun grab() {
        moving?.cancel()
        dragged = 0f
    }

    /** The bar follows the finger sideways by becoming narrower. */
    fun squeeze(by: Float, room: Float) {
        dragged += by
        if (dragged != 0f && rest.right != dragged > 0) rest = rest.copy(right = dragged > 0)
        shrink = (abs(dragged) / room).coerceIn(0f, 1f)
    }

    fun pull(by: Offset) {
        val at = Offset((x() + pulled.x + by.x).coerceIn(left, right), (y() + pulled.y + by.y).coerceIn(top, bottom))
        pulled = at - Offset(x(), y())
    }

    /** The finger let go of the bar; true when it becomes a bubble. */
    fun dropBar(speed: Float, fast: Float): Boolean {
        val away = shrink > 0.22f || abs(speed) > fast && (speed > 0) == rest.right && shrink > 0.03f
        if (away) keep(rest.copy(bubble = true))
        settle(if (away) 1f else 0f)
        return away
    }

    /** The finger let go of the bubble: it goes to the nearer side and stays at that height. */
    fun dropBubble(speed: Float) {
        val at = Offset(x(), y()) + pulled
        val next = rest.copy(right = at.x + speed * 0.12f > (left + right) / 2, height = if (bottom > top) ((at.y - top) / (bottom - top)).coerceIn(0f, 1f) else 1f)
        pulled = at - Offset(x(next), y(next))
        keep(next)
        settle(1f)
    }

    fun toBar() { keep(rest.copy(bubble = false)); settle(0f) }
    fun toBubble(right: Boolean = rest.right) { keep(rest.copy(bubble = true, right = right)); settle(1f) }

    private fun settle(target: Float) {
        moving?.cancel()
        moving = scope.launch {
            launch { animate(shrink, target, animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { v, _ -> shrink = v } }
            launch { animate(Offset.VectorConverter, pulled, Offset.Zero, animationSpec = spring(0.8f, Spring.StiffnessMediumLow)) { v, _ -> pulled = v } }
        }
    }
}

@Composable
internal fun rememberMiniPlace(): MiniPlace {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember { MiniPlace(ctx.getSharedPreferences("settings", 0), scope) }
}

/**
 * The song in the player over the other content: a bar right above [tabs] (the height of the tab bar), which a swipe
 * to either side turns into a round cover. That one can be dragged anywhere and turns back into the bar at a tap.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MiniPlayer(place: MiniPlace, tabs: Dp, onExpand: () -> Unit, onMenu: () -> Unit) {
    val state = PlayerConnection.state.collectAsStateWithLifecycle()
    // The state also carries the position; only the drawing below looks at that.
    val song by remember { derivedStateOf { state.value.current } }
    val cur = song ?: return
    val playing by remember { derivedStateOf { state.value.isPlaying } }
    val buffering by remember { derivedStateOf { state.value.buffering } }
    val message by remember { derivedStateOf { state.value.message } }
    val whole by remember { derivedStateOf { place.shrink < 1f } }
    val round by remember { derivedStateOf { place.shrink > 0.6f } }
    val haptics = LocalHapticFeedback.current
    val expand by rememberUpdatedState(onExpand)
    val insets = WindowInsets.safeDrawing
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val accent = if (playing) Accent else Muted
    val bubble = place.rest.bubble

    Layout(content = {
        Box(
            Modifier
                .graphicsLayer {
                    val p = place.shrink
                    shadowElevation = 14.dp.toPx()
                    shape = RoundedCornerShape(lerp(22f, 28f, p).dp)
                    clip = true
                }
                .background(Surface1)
                .drawWithContent {
                    drawContent()
                    val p = place.shrink
                    val now = state.value
                    val part = if (now.durationMs > 0) (now.positionMs.toFloat() / now.durationMs).coerceIn(0f, 1f) else 0f
                    val corner = lerp(22f, 28f, p).dp.toPx()
                    drawRoundRect(line, cornerRadius = CornerRadius(corner), style = Stroke(1.dp.toPx()))
                    if (p < 1f) {
                        val inset = 16.dp.toPx()
                        val y = size.height - 1.dp.toPx()
                        if (part > 0f) drawLine(accent, Offset(inset, y), Offset(inset + (size.width - 2 * inset) * part, y), 2.dp.toPx(), StrokeCap.Round, alpha = 1f - p)
                    }
                    if (p > 0f) {
                        val wide = 3.dp.toPx()
                        val at = Offset(wide / 2, wide / 2)
                        val circle = Size(size.width - wide, size.height - wide)
                        drawArc(accent, 0f, 360f, false, at, circle, alpha = 0.25f * p, style = Stroke(wide))
                        drawArc(accent, -90f, 360f * part, false, at, circle, alpha = p, style = Stroke(wide, cap = StrokeCap.Round))
                    }
                }
                .semantics(mergeDescendants = bubble) {
                    if (bubble) contentDescription = (if (playing) tr("正在播放 ", "Playing ") else tr("已暂停 ", "Paused ")) + cur.title
                    customActions = listOf(
                        if (bubble) CustomAccessibilityAction(tr("移到另一边", "Move to the other side")) { place.toBubble(!place.rest.right); true }
                        else CustomAccessibilityAction(tr("收成圆球", "Shrink to a bubble")) { place.toBubble(); true },
                        CustomAccessibilityAction(if (playing) tr("暂停", "Pause") else tr("播放", "Play")) { PlayerConnection.togglePlay(); true },
                        CustomAccessibilityAction(tr("下一首", "Next")) { PlayerConnection.next(); true },
                        CustomAccessibilityAction(tr("上一首", "Previous")) { PlayerConnection.previous(); true },
                    )
                }
                .combinedClickable(
                    onClickLabel = if (bubble) tr("展开小播放器", "Bring the bar back") else tr("打开播放页", "Open the player"),
                    onLongClickLabel = tr("更多操作", "More options"),
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onMenu() },
                ) { if (place.rest.bubble) place.toBar() else onExpand() }
                .pointerInput(place) {
                    val speed = VelocityTracker()
                    var at = Offset.Zero
                    // Decided by the first movement: the bar goes sideways, or upwards into the full player.
                    var up: Boolean? = null
                    detectDragGestures(
                        onDragStart = { place.grab(); speed.resetTracking(); at = Offset.Zero; up = null },
                        onDragCancel = { if (place.rest.bubble) place.dropBubble(0f) else place.dropBar(0f, Float.MAX_VALUE) },
                        onDragEnd = {
                            val v = speed.calculateVelocity()
                            if (place.rest.bubble) place.dropBubble(v.x)
                            else if (up == true) { if (at.y < -36.dp.toPx() || v.y < -900.dp.toPx()) expand() }
                            else if (place.dropBar(v.x, 700.dp.toPx())) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                    ) { change, by ->
                        change.consume()
                        at += by
                        speed.addPosition(change.uptimeMillis, at)
                        if (place.rest.bubble) return@detectDragGestures place.pull(by)
                        if (up == null) up = abs(by.y) > abs(by.x)
                        if (up == false) place.squeeze(by.x, place.right - place.left)
                    }
                }
                // As wide as its state says, while the content keeps the width of the whole bar.
                .layout { content, c ->
                    val inner = content.measure(Constraints.fixedWidth(c.maxWidth))
                    val p = place.shrink
                    layout(lerp(c.maxWidth, Ball.roundToPx(), p), lerp(inner.height, Ball.roundToPx(), p)) { inner.place(0, 0) }
                }
                .onSizeChanged { place.bar = it.height },
        ) {
            if (whole) Row(
                Modifier.fillMaxWidth().padding(start = 62.dp, end = 6.dp, top = 9.dp, bottom = 9.dp)
                    .graphicsLayer { alpha = (1f - place.shrink * 2.2f).coerceIn(0f, 1f) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(cur.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    Text(message ?: cur.artist.ifBlank { tr("本机音乐", "On this device") }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (message != null) Danger else Muted, style = MaterialTheme.typography.bodySmall)
                }
                Box(Modifier.size(48.dp).clip(CircleShape).clickable { PlayerConnection.togglePlay() }, contentAlignment = Alignment.Center) {
                    if (buffering) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onSurface, strokeWidth = 2.dp)
                    else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) tr("暂停", "Pause") else tr("播放", "Play"))
                }
                IconButton(onClick = { PlayerConnection.next() }) { Icon(Icons.Filled.SkipNext, tr("下一首", "Next")) }
            } else Box(Modifier.height(Ball))
            // Grows from the bar's small square cover to the whole bubble.
            Box(
                Modifier.padding(5.dp).size(46.dp).graphicsLayer {
                    val p = place.shrink
                    val small = lerp(42f / 46f, 1f, p)
                    scaleX = small
                    scaleY = small
                    translationX = lerp(4.dp.toPx(), 0f, p)
                    translationY = lerp(place.bar / 2f - 28.dp.toPx(), 0f, p)
                    shape = RoundedCornerShape(lerp(12f, 23f, p).dp)
                    clip = true
                },
                contentAlignment = Alignment.Center,
            ) {
                TrackArt(cur.uri, 46.dp, 0.dp, maxPx = 128)
                if (round && (!playing || buffering)) Box(Modifier.size(46.dp).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    if (buffering) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    else Icon(Icons.Filled.PlayArrow, null, tint = Color.White)
                }
            }
        }
    }) { parts, c ->
        val margin = BarMargin.roundToPx()
        val from = insets.getLeft(this, direction)
        val until = c.maxWidth - insets.getRight(this, direction)
        val ball = Ball.toPx()
        val player = parts.single().measure(Constraints(maxWidth = (until - from - 2 * margin).coerceAtLeast(ball.roundToInt())))
        place.left = from + BallMargin.toPx()
        place.right = until - BallMargin.toPx() - ball
        place.top = insets.getTop(this) + BallMargin.toPx()
        place.bottom = (c.maxHeight - tabs.toPx() - ball).coerceAtLeast(place.top)
        layout(c.maxWidth, c.maxHeight) {
            val p = place.shrink
            val pull = place.pulled
            val barY = c.maxHeight - tabs.toPx() - place.bar.coerceAtLeast(ball.roundToInt())
            player.place(
                (lerp((from + margin).toFloat(), place.x(), p) + pull.x).roundToInt(),
                (lerp(barY, place.y(), p) + pull.y).roundToInt(),
            )
        }
    }
}

/** How much height the bar takes from the page below it; none while it is a bubble or nothing was played. */
@Composable
internal fun MiniPlace.space(): Dp {
    val player = PlayerConnection.state.collectAsStateWithLifecycle()
    val shown by remember { derivedStateOf { player.value.current != null } }
    return if (!shown || rest.bubble) 0.dp else with(LocalDensity.current) { bar.toDp() }
}
