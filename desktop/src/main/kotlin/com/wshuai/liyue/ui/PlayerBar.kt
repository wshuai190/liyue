package com.wshuai.liyue.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.wshuai.liyue.App
import com.wshuai.liyue.DislikeScope
import com.wshuai.liyue.ListenRadio
import com.wshuai.liyue.ai.AiEngine
import com.wshuai.liyue.player.*
import com.wshuai.liyue.tr
import kotlinx.coroutines.launch

internal enum class Side { NONE, VIDEO, LYRICS, QUEUE, SOUND }

private fun clock(ms: Long) = (ms.coerceAtLeast(0) / 1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

@Composable
internal fun PlayerBar(side: Side, onSide: (Side) -> Unit) {
    val s by PlayerConnection.state.collectAsState()
    val sleep by PlayerConnection.sleepAt.collectAsState()
    var dragged by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxWidth().background(Bar)) {
        s.message?.let { Text(it, Modifier.fillMaxWidth().padding(top = 6.dp), color = Danger, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // ---- what is playing
            val now = s.current
            Box(Modifier.weight(1f)) {
                MenuArea(now?.let { { queueChoices(it, null) } }) { open ->
                    Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = open) { onSide(if (side == Side.LYRICS) Side.NONE else Side.LYRICS) }, verticalAlignment = Alignment.CenterVertically) {
                        Cover(now?.let { coverKey(it.mediaId) }, 54.dp)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(now?.title ?: tr("还没有播放", "Nothing playing"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(now?.artist.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                    }
                }
            }
            // ---- controls
            Column(Modifier.width(440.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val on = MaterialTheme.colorScheme.primary
                    Act(Icons.Filled.Shuffle, tr("随机播放", "Shuffle"), tint = if (s.shuffle) on else Muted) { PlayerConnection.toggleShuffle() }
                    Act(Icons.Filled.SkipPrevious, tr("上一首", "Previous"), s.current != null, Color.White) { PlayerConnection.previous() }
                    Box(Modifier.size(38.dp).clip(CircleShape).background(if (s.current == null) Muted else Color.White).clickable(s.current != null) { PlayerConnection.togglePlay() }, Alignment.Center) {
                        if (s.buffering) CircularProgressIndicator(Modifier.size(20.dp), Color.Black, 2.dp)
                        else Icon(if (s.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.isPlaying) tr("暂停", "Pause") else tr("播放", "Play"), tint = Color.Black)
                    }
                    Act(Icons.Filled.SkipNext, tr("下一首", "Next"), s.current != null, Color.White) { PlayerConnection.next() }
                    Act(if (s.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        when (s.repeatMode) { Player.REPEAT_MODE_ONE -> tr("单曲循环", "Repeat one"); Player.REPEAT_MODE_ALL -> tr("列表循环", "Repeat all"); else -> tr("不循环", "Repeat off") },
                        tint = if (s.repeatMode == Player.REPEAT_MODE_OFF) Muted else on) { PlayerConnection.cycleRepeat() }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val length = s.durationMs.coerceAtLeast(1)
                    val at = dragged ?: (s.positionMs.toFloat() / length).coerceIn(0f, 1f)
                    Text(clock((at * length).toLong().takeIf { s.durationMs > 0 } ?: s.positionMs), Modifier.width(46.dp), style = MaterialTheme.typography.labelSmall, color = Muted, textAlign = TextAlign.End)
                    Bar(at, Modifier.weight(1f).padding(horizontal = 8.dp), s.durationMs > 0, { dragged = it }) { dragged?.let { PlayerConnection.seekTo((it * length).toLong()) }; dragged = null }
                    Text(clock(s.durationMs), Modifier.width(46.dp), style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }
            // ---- panels and volume
            Row(Modifier.weight(1f), Arrangement.End, Alignment.CenterVertically) {
                @Composable fun panel(which: Side, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) =
                    Act(icon, label, tint = if (side == which) MaterialTheme.colorScheme.primary else Muted) { onSide(if (side == which) Side.NONE else which) }
                if (s.current?.let { videoOf(it.mediaId) } != null) panel(Side.VIDEO, Icons.Filled.Videocam, tr("画面", "Video"))
                panel(Side.LYRICS, Icons.Filled.Lyrics, tr("歌词", "Lyrics"))
                panel(Side.QUEUE, Icons.AutoMirrored.Filled.QueueMusic, tr("播放队列", "Queue"))
                panel(Side.SOUND, if (sleep != null) Icons.Filled.Bedtime else Icons.Filled.Tune, tr("音效、倍速与睡眠定时", "Sound, speed and sleep timer"))
                Act(if (s.volume == 0f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, tr("静音", "Mute")) { PlayerConnection.setVolume(if (s.volume == 0f) 0.7f else 0f) }
                Bar(s.volume, Modifier.width(96.dp), true, PlayerConnection::setVolume) {}
            }
        }
    }
}

/**
 * A slider drawn with two plain bars and a dot. Material's own draws paths, for which the graphics
 * library keeps some 150 MB of buffers as long as they change, and the song's position always does.
 */
@Composable
private fun Bar(value: Float, modifier: Modifier, enabled: Boolean, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val set by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val on = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.secondaryContainer
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Canvas(modifier.height(20.dp).hoverable(source).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
        if (enabled) setProgress { set(it.coerceIn(0f, 1f)); done(); true }
    }.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            fun at(x: Float) = ((x - DOT.toPx()) / (size.width - 2 * DOT.toPx())).coerceIn(0f, 1f)
            set(at(down.position.x))
            down.consume()
            drag(down.id) { set(at(it.position.x)); it.consume() }
            done()
        }
    }) {
        val r = DOT.toPx()
        val line = 4.dp.toPx()
        val round = CornerRadius(line / 2)
        val x = r + (size.width - 2 * r) * value.coerceIn(0f, 1f)
        drawRoundRect(rest, Offset(r, (size.height - line) / 2), Size(size.width - 2 * r, line), round)
        drawRoundRect(if (enabled) on else Muted, Offset(r, (size.height - line) / 2), Size(x - r, line), round)
        drawCircle(if (enabled) Color.White else Muted, if (hovered) r * 1.15f else r, Offset(x, size.height / 2))
    }
}
private val DOT = 6.dp

// ---------------------------------------------------------------------- right-hand panels

@Composable
internal fun SidePanel(side: Side, onClose: () -> Unit) {
    Column(Modifier.width(380.dp).fillMaxHeight().background(Bar).padding(start = 12.dp, end = 4.dp)) {
        Row(Modifier.padding(top = 12.dp, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when (side) { Side.LYRICS -> tr("歌词", "Lyrics"); Side.QUEUE -> tr("播放队列", "Queue"); else -> tr("声音", "Sound") },
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Act(Icons.Filled.Close, tr("关闭", "Close"), onClick = onClose)
        }
        when (side) { Side.LYRICS -> LyricsPanel(); Side.QUEUE -> QueuePanel(); Side.SOUND -> SoundPanel(); else -> Unit }
    }
}

@Composable
private fun QueuePanel() {
    val s by PlayerConnection.state.collectAsState()
    val radio by ListenRadio.now.collectAsState()
    val list = rememberLazyListState((s.index - 2).coerceAtLeast(0))
    if (radio != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton({ ListenRadio.dislikeCurrent(DislikeScope.SONG) }) { Text(tr("不喜欢这首", "Dislike song")) }
        if (radio?.singer != null) TextButton({ ListenRadio.dislikeCurrent(DislikeScope.SINGER) }) { Text(tr("不喜欢这位歌手", "Dislike artist")) }
    }
    // Not the whole state, which changes four times a second.
    val queue = s.queue
    val at = s.index
    if (queue.isEmpty()) return Hint(tr("队列是空的", "The queue is empty"))
    ScrollList(Modifier.fillMaxSize().padding(top = 8.dp), list) {
        itemsIndexed(queue, key = { _, e -> e.index }) { i, e ->
            SongRow(e.title, e.artist, coverKey(e.mediaId), "", i == at, { PlayerConnection.skipTo(i) }, menu = { queueChoices(e, i) }) { hovered ->
                if (hovered) {
                    Act(Icons.Filled.KeyboardArrowUp, tr("上移", "Move up"), i > 0) { PlayerConnection.move(e.index, -1) }
                    Act(Icons.Filled.KeyboardArrowDown, tr("下移", "Move down"), i < queue.lastIndex) { PlayerConnection.move(e.index, 1) }
                    if (i != at) Act(Icons.Filled.Close, tr("移出队列", "Remove from queue")) { PlayerConnection.removeAt(e.index) }
                }
            }
        }
    }
}

@Composable
private fun LyricsPanel() {
    val app = App.instance
    val scope = rememberCoroutineScope()
    val s by PlayerConnection.state.collectAsState()
    val song = s.current ?: return Hint(tr("播放一首歌就会显示歌词", "Play a song to see its lyrics"))
    // The length helps to pick the right recording, so wait until it is known.
    val known = s.durationMs > 0
    var tick by remember(song.mediaId) { mutableStateOf(0) }
    val key = remember(song.mediaId, known) { Lyrics.key(song.title, song.artist, s.durationMs) }
    var result by remember(key) { mutableStateOf<LyricsResult?>(null) }
    var offset by remember(key) { mutableStateOf(Lyrics.offset(app, key)) }
    var choosing by remember { mutableStateOf(false) }
    LaunchedEffect(key, known, tick) { if (known) { result = null; result = Lyrics.load(app, song.title, song.artist, s.durationMs, retry = tick > 0) } }

    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ choosing = true }, enabled = known) { Text(tr("换歌词", "Change")) }
        val found = result as? LyricsResult.Found
        if (found != null && needsTranslation(found.lines) && AiEngine.configured(app)) {
            var busy by remember(key) { mutableStateOf(false) }
            TextButton({ busy = true; scope.launch { val t = Lyrics.translate(app, key); if (t != null) result = t else Notices.show(tr("翻译没有成功", "Translation failed")); busy = false } }, enabled = !busy) {
                Text(if (busy) tr("翻译中…", "Translating…") else tr("翻译", "Translate"))
            }
        }
        Spacer(Modifier.weight(1f))
        if (found?.lines?.any { it.timeMs >= 0 } == true) {
            Act(Icons.Filled.Remove, tr("歌词晚一点", "Lyrics later")) { offset = stepOffset(offset, -500); Lyrics.setOffset(app, key, offset) }
            Text("%+.1fs".format(offset / 1000f), style = MaterialTheme.typography.labelSmall, color = Muted)
            Act(Icons.Filled.Add, tr("歌词早一点", "Lyrics earlier")) { offset = stepOffset(offset, 500); Lyrics.setOffset(app, key, offset) }
        }
    }
    when (val r = result) {
        null -> Hint(tr("正在找歌词…", "Looking for lyrics…"))
        is LyricsResult.Found -> LyricLines(r, s.positionMs, offset)
        LyricsResult.NotFound, LyricsResult.Hidden -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Hint(tr("没有找到这首歌的歌词", "No lyrics found for this song"))
            OutlinedButton({ tick++ }) { Text(tr("再找一次", "Search again")) }
        }
        LyricsResult.NetworkError -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Hint(tr("连不上歌词服务", "Could not reach the lyrics service"))
            OutlinedButton({ tick++ }) { Text(tr("重试", "Retry")) }
        }
    }
    if (choosing) LyricChooser(key, song.title, song.artist, s.durationMs) { changed -> choosing = false; if (changed) tick++ }
}

@Composable
private fun LyricLines(found: LyricsResult.Found, positionMs: Long, offset: Long) {
    val timed = found.lines.any { it.timeMs >= 0 }
    val current = if (timed) activeLine(found.lines, positionMs + offset) else -1
    val list = rememberLazyListState()
    LaunchedEffect(current, found) { if (current >= 0) list.animateScrollToItem(current, -list.layoutInfo.viewportSize.height * 2 / 5) }
    ScrollList(Modifier.fillMaxSize(), list) {
        itemsIndexed(found.lines) { i, line ->
            val on = !timed || i == current
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(timed) { PlayerConnection.seekTo(seekTarget(line.timeMs, offset)) }
                .padding(horizontal = 12.dp, vertical = 8.dp).alpha(if (on) 1f else 0.45f)) {
                Text(line.text, fontSize = 17.sp, lineHeight = 25.sp, fontWeight = if (timed && on) FontWeight.Bold else FontWeight.Medium)
                line.translation?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Muted) }
            }
        }
        item { Text(tr("歌词来源：", "Lyrics from ") + Lyrics.sourceName(found.source), Modifier.padding(12.dp), style = MaterialTheme.typography.labelSmall, color = Muted) }
    }
}

@Composable
private fun LyricChooser(key: String, title: String, artist: String, durationMs: Long, onClose: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val guess = remember { lyricQuery(title, artist) }
    var song by remember { mutableStateOf(guess.first) }
    var singer by remember { mutableStateOf(guess.second) }
    var rows by remember { mutableStateOf<LyricSearch?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    fun search() { busy = true; scope.launch { rows = Lyrics.candidates(song, singer, durationMs); busy = false } }
    LaunchedEffect(Unit) { search() }
    AlertDialog({ onClose(false) }, title = { Text(tr("选择歌词", "Choose lyrics")) }, text = {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(song, { song = it }, Modifier.weight(1f), label = { Text(tr("歌名", "Song")) }, singleLine = true)
                OutlinedTextField(singer, { singer = it }, Modifier.weight(1f), label = { Text(tr("歌手", "Artist")) }, singleLine = true)
                Button(::search, enabled = !busy) { Text(tr("搜索", "Search")) }
            }
            ScrollList(Modifier.height(240.dp).fillMaxWidth()) {
                if (busy) item { Hint(tr("正在找…", "Searching…")) }
                else if (rows?.rows.isNullOrEmpty()) item { Hint(tr("没有结果", "No results")) }
                else itemsIndexed(rows!!.rows) { _, c ->
                    Column(Modifier.fillMaxWidth().clickable { scope.launch { Lyrics.choose(App.instance, key, c); onClose(true) } }.padding(10.dp)) {
                        Text("${c.name} · ${c.artist}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(listOf(Lyrics.sourceName(c.source), clock(c.durationMs), if (c.synced) tr("逐句", "synced") else tr("纯文本", "plain")).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                }
            }
            OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth().height(96.dp), label = { Text(tr("或者粘贴歌词（支持 LRC）", "Or paste lyrics (LRC works too)")) })
        }
    }, confirmButton = {
        TextButton({ scope.launch { if (Lyrics.paste(App.instance, key, pasted)) onClose(true) else Notices.show(tr("没有读到歌词", "No lyrics in that text")) } }, enabled = pasted.isNotBlank()) { Text(tr("使用粘贴的歌词", "Use pasted")) }
    }, dismissButton = { TextButton({ onClose(false) }) { Text(tr("关闭", "Close")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundPanel() {
    val app = App.instance
    val s by PlayerConnection.state.collectAsState()
    val gains by Equalizer.gains.collectAsState()
    val sleep by PlayerConnection.sleepAt.collectAsState()
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("均衡器", "Equalizer"), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Equalizer.Preset.entries.forEach { p -> FilterChip(gains == p.gains, { Equalizer.set(app, p.gains) }, { Text(p.label) }) }
        }
        gains.forEachIndexed { i, g ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val hz = EqualizerFilter.FREQUENCIES[i]
                Text(if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz", Modifier.width(56.dp), style = MaterialTheme.typography.labelSmall, color = Muted)
                Bar((g + 12) / 24, Modifier.weight(1f), true, { v -> Equalizer.set(app, gains.toMutableList().also { it[i] = Math.round((v * 24 - 12) * 2) / 2f }) }) {}
                Text("%+.1f".format(g), Modifier.width(44.dp), style = MaterialTheme.typography.labelSmall, color = Muted, textAlign = TextAlign.End)
            }
        }
        Text(tr("倍速", "Speed"), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { v -> FilterChip(s.speed == v, { PlayerConnection.setSpeed(v) }, { Text("$v×") }) }
        }
        Text(tr("睡眠定时", "Sleep timer") + when (val at = sleep) {
            null -> ""
            PlayerConnection.SLEEP_AFTER_TRACK -> tr(" · 播完这首停", " · after this song")
            else -> " · " + tr("${(at - System.currentTimeMillis()) / 60_000 + 1} 分钟后停", "${(at - System.currentTimeMillis()) / 60_000 + 1} min left")
        }, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(sleep == null, { PlayerConnection.sleepIn(0) }, { Text(tr("关闭", "Off")) })
            listOf(15, 30, 60, 90).forEach { m -> FilterChip(false, { PlayerConnection.sleepIn(m) }, { Text(tr("$m 分钟", "$m min")) }) }
            FilterChip(sleep == PlayerConnection.SLEEP_AFTER_TRACK, { PlayerConnection.sleepAfterTrack() }, { Text(tr("播完这首", "After this song")) })
        }
    }
}
