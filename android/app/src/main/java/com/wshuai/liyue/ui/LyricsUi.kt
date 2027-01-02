package com.wshuai.liyue.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.Source
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.player.LyricCandidate
import com.wshuai.liyue.player.LyricLine
import com.wshuai.liyue.player.LyricSearch
import com.wshuai.liyue.player.Lyrics
import com.wshuai.liyue.player.LyricsResult
import com.wshuai.liyue.player.MAX_GUESS_MS
import com.wshuai.liyue.player.OFFSET_STEP_MS
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlayerState
import com.wshuai.liyue.player.activeLine
import com.wshuai.liyue.player.estimatePosition
import com.wshuai.liyue.player.lyricQuery
import com.wshuai.liyue.player.needsTranslation
import com.wshuai.liyue.player.offsetLabel
import com.wshuai.liyue.player.seekTarget
import com.wshuai.liyue.player.steadyLine
import com.wshuai.liyue.player.stepOffset
import com.wshuai.liyue.player.untilNextLine
import com.wshuai.liyue.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The song a dialog was opened for; playback may move on while it is open. */
private data class LyricsTarget(val key: String, val title: String, val artist: String, val durationMs: Long)

private enum class LyricsDialog { SEARCH, PASTE }

/** Lyrics of the current song with their tools, or why there are none. */
@Composable
internal fun LyricsContent(s: PlayerState) {
    val cur = s.current ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The length is part of the key and is known only a moment after a song starts.
    val target = remember(cur.mediaId, cur.title, cur.artist, s.durationMs / 10_000, s.durationMs > 0) {
        if (s.durationMs <= 0) null
        else LyricsTarget(Lyrics.key(cur.title, cur.artist, s.durationMs), cur.title, cur.artist, s.durationMs)
    }
    val key = target?.key
    val currentKey by rememberUpdatedState(key)
    var attempt by remember(key) { mutableIntStateOf(0) }
    var result by remember(key) { mutableStateOf<LyricsResult?>(null) }
    var offset by remember(key) { mutableLongStateOf(if (key == null) 0L else Lyrics.offset(ctx, key)) }
    var translating by remember(key) { mutableStateOf(false) }
    var notice by remember(key) { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<Pair<LyricsDialog, LyricsTarget>?>(null) }

    LaunchedEffect(key, attempt) {
        if (target == null) return@LaunchedEffect
        result = null
        result = Lyrics.load(ctx, target.title, target.artist, target.durationMs, retry = attempt > 0)
    }
    /** Shows what is stored now, unless another song started meanwhile. */
    fun stored(changed: LyricsTarget) {
        if (changed.key != currentKey) return
        offset = Lyrics.offset(ctx, changed.key)
        notice = null
        attempt++
    }
    fun openDialog(which: LyricsDialog) { target?.let { dialog = which to it } }
    fun setHidden(hidden: Boolean) {
        val t = target ?: return
        scope.launch { Lyrics.setHidden(ctx, t.key, hidden); stored(t) }
    }

    when (val r = result) {
        null -> CircularProgressIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.onSurface, strokeWidth = 2.dp)
        LyricsResult.NotFound -> NoLyrics(tr("没有找到歌词", "No lyrics found"), tr("重试", "Retry"), { attempt++ }, ::openDialog)
        LyricsResult.NetworkError -> NoLyrics(tr("网络不通，稍后重试", "No connection, try again later"), tr("重试", "Retry"), { attempt++ }, ::openDialog)
        LyricsResult.Hidden -> NoLyrics(tr("这首歌已设为不显示歌词", "Lyrics are hidden for this song"), tr("显示歌词", "Show lyrics"), { setHidden(false) }, null)
        is LyricsResult.Found -> Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f)) { LyricsList(s, r.lines, offset) }
            notice?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
            val canTranslate = remember(r) { needsTranslation(r.lines) && aiConfigured(ctx) }
            LyricsTools(
                synced = r.lines.first().timeMs >= 0, offset = offset, source = r.source,
                onOffset = { offset = it; key?.let { k -> Lyrics.setOffset(ctx, k, it) } },
                translating = translating,
                onTranslate = if (!canTranslate || key == null) null else ({
                    translating = true
                    notice = null
                    scope.launch {
                        val done = Lyrics.translate(ctx, key)
                        // Remembered state belongs to the song it was created for, so a late answer changes nothing visible.
                        translating = false
                        if (key == currentKey) { if (done != null) result = done else notice = tr("翻译失败，请稍后再试", "Translation failed, try again later") }
                    }
                }),
                onOpen = ::openDialog, onHide = { setHidden(true) },
            )
        }
    }

    dialog?.let { (which, t) ->
        when (which) {
            LyricsDialog.SEARCH -> SearchLyricsDialog(t, onDismiss = { dialog = null }) { pick ->
                dialog = null
                scope.launch { Lyrics.choose(ctx, t.key, pick); stored(t) }
            }
            LyricsDialog.PASTE -> PasteLyricsDialog(t, onDismiss = { dialog = null }) { text ->
                Lyrics.paste(ctx, t.key, text).also { ok -> if (ok) { dialog = null; stored(t) } }
            }
        }
    }
}

/** [onOpen] is null where choosing other lyrics makes no sense. */
@Composable
private fun NoLyrics(message: String, action: String, onAction: () -> Unit, onOpen: ((LyricsDialog) -> Unit)?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        TextButton(onClick = onAction) { Text(action) }
        if (onOpen != null) Row {
            TextButton(onClick = { onOpen(LyricsDialog.SEARCH) }) { Text(tr("换一份歌词", "Find other lyrics"), maxLines = 1) }
            TextButton(onClick = { onOpen(LyricsDialog.PASTE) }) { Text(tr("粘贴歌词", "Paste lyrics"), maxLines = 1) }
        }
    }
}

/** The lines; the current one stays a third from the top until the listener scrolls away. */
@Composable
private fun LyricsList(s: PlayerState, lines: List<LyricLine>, offset: Long) {
    val synced = lines.first().timeMs >= 0
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var active by remember { mutableIntStateOf(activeLine(lines, s.positionMs + offset)) }
    var following by remember { mutableStateOf(true) }
    var away by remember { mutableStateOf(false) }

    // Positions arrive twice a second. In between, wait exactly until the next line is due.
    LaunchedEffect(lines, offset, s.positionMs, s.isPlaying, s.durationMs) {
        val since = SystemClock.elapsedRealtime()
        while (true) {
            val passed = SystemClock.elapsedRealtime() - since
            val now = estimatePosition(s.positionMs, passed, s.isPlaying, s.durationMs) + offset
            active = steadyLine(lines, now, active)
            if (!s.isPlaying || passed > MAX_GUESS_MS) break
            delay((untilNextLine(lines, now) ?: break).coerceIn(16L, 1_000L))
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        val third = with(LocalDensity.current) { (height / 3).roundToPx() }
        suspend fun toCurrent(animate: Boolean) {
            val at = active.coerceIn(0, lines.lastIndex)
            if (animate) list.animateScrollToItem(at, -third) else list.scrollToItem(at, -third)
        }
        var placed by remember { mutableStateOf(false) }
        if (synced) {
            LaunchedEffect(active, following, third) {
                if (!following) return@LaunchedEffect
                val animate = placed
                placed = true
                toCurrent(animate)
            }
            LaunchedEffect(list) {
                // Only the listener's finger produces drag interactions, not automatic scrolling.
                list.interactionSource.interactions.collectLatest { event ->
                    when (event) {
                        is DragInteraction.Start -> { following = false; away = false }
                        is DragInteraction.Stop, is DragInteraction.Cancel -> {
                            snapshotFlow { list.isScrollInProgress }.first { !it }
                            delay(3_000)
                            if (!following) {
                                val at = active.coerceAtLeast(0)
                                if (list.layoutInfo.visibleItemsInfo.any { it.index == at }) following = true else away = true
                            }
                        }
                    }
                }
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(), state = list,
            // Room below the end lets the last lines reach the same height as the others.
            contentPadding = PaddingValues(top = 24.dp, bottom = if (synced) height * 0.6f else 24.dp),
        ) {
            itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                val on = i == active
                val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (on || active < 0) 1f else 0.42f)
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = synced) {
                            PlayerConnection.seekTo(seekTarget(line.timeMs, offset))
                            following = true
                            away = false
                        }
                        .padding(vertical = 9.dp, horizontal = 4.dp),
                ) {
                    Text(line.text, color = color,
                        style = if (on) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge)
                    line.translation?.let {
                        Text(it, color = color.copy(alpha = color.alpha * 0.7f), style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        if (away) TextButton(
            onClick = {
                away = false
                following = true
                scope.launch { toCurrent(true) }
            },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                .clip(RoundedCornerShape(50)).background(Surface3),
        ) { Text(tr("回到当前句", "Back to current line"), maxLines = 1) }
    }
}

/** One row that never wraps: timing and translation on the left (scrolls when narrow), the menu on the right. */
@Composable
private fun LyricsTools(
    synced: Boolean, offset: Long, source: String, onOffset: (Long) -> Unit,
    translating: Boolean, onTranslate: (() -> Unit)?,
    onOpen: (LyricsDialog) -> Unit, onHide: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (synced) {
                Tool(tr("-0.5 秒", "-0.5 s")) { onOffset(stepOffset(offset, -OFFSET_STEP_MS)) }
                Tool(tr("+0.5 秒", "+0.5 s")) { onOffset(stepOffset(offset, OFFSET_STEP_MS)) }
                if (offset != 0L) {
                    Text(offsetLabel(offset), color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    Tool(tr("复位", "Reset")) { onOffset(0L) }
                }
            }
            if (onTranslate != null) Tool(if (translating) tr("翻译中…", "Translating…") else tr("翻译", "Translate"), enabled = !translating, onClick = onTranslate)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("歌词选项", "Lyrics options")) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(tr("换一份歌词", "Find other lyrics")) }, onClick = { menu = false; onOpen(LyricsDialog.SEARCH) })
                DropdownMenuItem(text = { Text(tr("粘贴歌词", "Paste lyrics")) }, onClick = { menu = false; onOpen(LyricsDialog.PASTE) })
                DropdownMenuItem(text = { Text(tr("这首不显示歌词", "Hide lyrics for this song")) }, onClick = { menu = false; onHide() })
                DropdownMenuItem(text = { Text(tr("来源：${Lyrics.sourceName(source)}", "Source: ${Lyrics.sourceName(source)}"), color = Muted) }, enabled = false, onClick = {})
            }
        }
    }
}

@Composable
private fun Tool(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, maxLines = 1, softWrap = false)
    }

@Composable
private fun SearchLyricsDialog(target: LyricsTarget, onDismiss: () -> Unit, onPick: (LyricCandidate) -> Unit) {
    val guess = remember(target) { lyricQuery(target.title, target.artist) }
    var song by remember(target) { mutableStateOf(guess.first.ifEmpty { target.title }) }
    var singer by remember(target) { mutableStateOf(guess.second) }
    var busy by remember(target) { mutableStateOf(false) }
    var found by remember(target) { mutableStateOf<LyricSearch?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss, shape = RoundedCornerShape(30.dp), title = { Text(tr("换一份歌词", "Find other lyrics")) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InputField(song, { song = it }, singleLine = true, label = { Text(tr("歌名", "Song")) },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                InputField(singer, { singer = it }, singleLine = true, label = { Text(tr("歌手", "Artist")) },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                found?.takeIf { !busy }?.let { r ->
                    val note = when {
                        r.rows.isEmpty() && r.failed -> tr("网络不通，稍后重试", "No connection, try again later")
                        r.rows.isEmpty() -> tr("没有找到歌词，换个写法试试", "No lyrics found, try another spelling")
                        r.failed -> tr("有一个来源没有连上，结果可能不全", "One source could not be reached, results may be incomplete")
                        else -> null
                    }
                    note?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                        itemsIndexed(r.rows, key = { i, _ -> i }) { _, row -> CandidateRow(row) { onPick(row) } }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && song.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    found = Lyrics.candidates(song, singer, target.durationMs)
                    busy = false
                }
            }) { Text(tr("搜索", "Search")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

@Composable
private fun CandidateRow(c: LyricCandidate, onClick: () -> Unit) {
    // The only translations the sources have are Chinese, so the English interface does not mention them.
    val detail = listOf(
        c.artist, formatDuration((c.durationMs / 1000).toInt()), if (c.synced) tr("逐句同步", "Synced") else tr("无时间轴", "Not synced"),
        if (c.translated != null) tr("有翻译", "") else "", Lyrics.sourceName(c.source),
    ).filter { it.isNotBlank() }.joinToString(" · ")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp)) {
        Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        Text(detail, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}

/** [onSave] returns false when the text holds no lyrics. */
@Composable
private fun PasteLyricsDialog(target: LyricsTarget, onDismiss: () -> Unit, onSave: suspend (String) -> Boolean) {
    var text by remember(target) { mutableStateOf("") }
    var error by remember(target) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss, shape = RoundedCornerShape(30.dp), title = { Text(tr("粘贴歌词", "Paste lyrics")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(target.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(text, { text = it; error = false }, minLines = 6, maxLines = 10, isError = error,
                    placeholder = { Text(tr("普通文字或带时间的 LRC 歌词", "Plain text or timed LRC lyrics")) },
                    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors())
                if (error) Text(tr("没有识别到歌词内容", "No lyrics recognised in this text"), color = Danger, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { scope.launch { error = !onSave(text) } }) { Text(tr("保存", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}
