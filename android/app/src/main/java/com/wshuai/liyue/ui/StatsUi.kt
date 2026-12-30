package com.wshuai.liyue.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.MAX_EVENTS
import com.wshuai.liyue.player.PlayEvent
import com.wshuai.liyue.player.PlayStats
import com.wshuai.liyue.player.RankedName
import com.wshuai.liyue.player.RankedSong
import com.wshuai.liyue.player.RefIndex
import com.wshuai.liyue.player.StatsPeriod
import com.wshuai.liyue.player.StatsSummary
import com.wshuai.liyue.player.summarize
import com.wshuai.liyue.player.toRef
import com.wshuai.liyue.player.withCurrentNames
import com.wshuai.liyue.player.workLength
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The history with everything needed to look its songs up in the library. */
private class StatsHistory(val events: List<PlayEvent>, val library: List<LocalTrack>, val index: RefIndex) {
    val since: LocalDate? = events.minOfOrNull { it.at }?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
    val empty: Boolean = events.none { it.heard }
    fun find(song: RankedSong): LocalTrack? = index.find(song.track)?.let { library[it] }
}

/** A summary with the library file of each top song, or null where it is gone. */
private class StatsPage(val period: StatsPeriod, val summary: StatsSummary, val files: List<LocalTrack?>)

private val CardShape20 = RoundedCornerShape(20.dp)
private val hourNames = (0..23).map { "$it 点" }
private val weekdayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun lengthOf(ms: Long) = workLength(ms).ifEmpty { "0 分钟" }

/** What was listened to, when, and how much. Everything comes from the history on this phone. */
@Composable
fun StatsScreen(library: List<LocalTrack>, onPlay: (List<LocalTrack>, Int) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var period by rememberSaveable { mutableStateOf(StatsPeriod.WEEK) }
    val history by produceState<StatsHistory?>(null, library) {
        value = withContext(Dispatchers.IO) {
            val refs = library.map { it.toRef() }
            StatsHistory(withCurrentNames(PlayStats.load(ctx), refs), library, RefIndex(refs))
        }
    }
    // The former page stays until the next one is ready, so changing the period does not flicker.
    val page by produceState<StatsPage?>(null, history, period) {
        val h = history ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val summary = summarize(h.events, period, System.currentTimeMillis(), ZoneId.systemDefault(),
                albumOf = { ref -> h.index.find(ref)?.let { h.library[it].album } })
            StatsPage(period, summary, summary.topSongs.map(h::find))
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "关闭") }
                    Text("听歌回顾", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
                }
                val h = history
                val shown = page
                when {
                    h != null && h.empty -> Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("还没有足够的数据", style = MaterialTheme.typography.titleMedium)
                        Text("播放记录从安装这个版本后才开始累计。听满 30 秒或听完一首歌，就会记到这里。", color = Muted)
                    }
                    h == null || shown == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                    else -> {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatsPeriod.entries.forEach { p ->
                                FilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.label) })
                            }
                        }
                        StatsBody(shown, h.since, onPlay)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsBody(page: StatsPage, since: LocalDate?, onPlay: (List<LocalTrack>, Int) -> Unit) {
    val s = page.summary
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        item(key = "numbers") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberCard("听歌时长", lengthOf(s.listenedMs), Modifier.weight(1f))
                    NumberCard("播放次数", "${s.plays} 次", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberCard("听过的歌", "${s.songs} 首", Modifier.weight(1f))
                    NumberCard("当前连续听歌", "${s.streak} 天", Modifier.weight(1f))
                }
                s.longestDay?.let { NumberCard("听得最久的一天", "${dateText(it.day)} · ${lengthOf(it.listenedMs)}", Modifier.fillMaxWidth()) }
            }
        }
        if (s.listenedMs > 0) {
            item(key = "hours") {
                BarCard("一天里什么时候听", s.byHour, hourNames, listOf("0 点", "6 点", "12 点", "18 点"), TextAlign.Start)
            }
            item(key = "weekdays") { BarCard("一周里哪天听", s.byWeekday, weekdayNames, weekdayNames, TextAlign.Center) }
        }
        if (s.plays == 0) item(key = "none") {
            Text("${page.period.label}还没有完整的播放记录。", color = Muted, modifier = Modifier.padding(start = 4.dp, top = 20.dp))
        }
        topSongs(s.topSongs, page.files, onPlay)
        topNames("singer", "常听的歌手", s.topSingers)
        topNames("work", "常听的作品", s.topWorks)
        item(key = "note") {
            Text("听满 30 秒或听完才算一次播放。播放记录从安装这个版本后才开始累计，" +
                since?.let { "现存最早的一条是 ${it.year}年${dateText(it)}，" }.orEmpty() + "最多保留最近约 $MAX_EVENTS 次。",
                color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp, top = 24.dp))
        }
    }
}

private fun dateText(day: LocalDate) = "${day.monthValue}月${day.dayOfMonth}日"

@Composable
private fun NumberCard(label: String, value: String, modifier: Modifier) {
    Surface(modifier, shape = CardShape20, color = Surface1) {
        Column(Modifier.padding(16.dp)) {
            Text(label, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** Bars of listening time. The line above names the longest bar, or the one that was tapped. */
@Composable
private fun BarCard(title: String, values: List<Long>, names: List<String>, axis: List<String>, align: TextAlign) {
    var tapped by remember(values) { mutableIntStateOf(-1) }
    val peak = values.indices.maxByOrNull { values[it] } ?: return
    val marked = if (tapped >= 0) tapped else peak
    val bar = Accent
    val line = MaterialTheme.colorScheme.outlineVariant
    val spoken = title + "：" + values.indices.filter { values[it] > 0 }.joinToString("，") { "${names[it]} ${lengthOf(values[it])}" }
    Surface(Modifier.fillMaxWidth().padding(top = 10.dp), shape = CardShape20, color = Surface1) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text((if (tapped < 0) "最多：" else "") + "${names[marked]} · ${lengthOf(values[marked])}",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            Canvas(
                Modifier.fillMaxWidth().padding(top = 12.dp).height(110.dp)
                    .semantics { contentDescription = spoken }
                    .pointerInput(values) {
                        detectTapGestures { at ->
                            tapped = (at.x / (size.width.toFloat() / values.size)).toInt().coerceIn(0, values.size - 1)
                        }
                    },
            ) {
                val slot = size.width / values.size
                val wide = (slot - 2.dp.toPx()).coerceIn(1f, 24.dp.toPx())
                val most = values[peak].coerceAtLeast(1)
                values.forEachIndexed { i, ms ->
                    if (ms <= 0) return@forEachIndexed
                    val tall = (size.height * (ms.toFloat() / most)).coerceAtLeast(2.dp.toPx())
                    val round = CornerRadius(minOf(4.dp.toPx(), wide / 2, tall))
                    val box = Rect(Offset(slot * i + (slot - wide) / 2, size.height - tall), Size(wide, tall))
                    val shape = Path().apply { addRoundRect(RoundRect(box, topLeft = round, topRight = round)) }
                    drawPath(shape, bar, alpha = if (i == marked) 1f else 0.5f)
                }
                drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                axis.forEach {
                    Text(it, color = Muted, maxLines = 1, textAlign = align, style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StatsHeading(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))

/** Tapping a song plays the list from there, without the songs that are no longer on the phone. */
private fun LazyListScope.topSongs(songs: List<RankedSong>, files: List<LocalTrack?>, onPlay: (List<LocalTrack>, Int) -> Unit) {
    if (songs.isEmpty()) return
    item(key = "songs") { StatsHeading("最常听的歌") }
    itemsIndexed(songs, key = { _, song -> "song:${song.track.nameKey}" }) { i, song ->
        val file = files.getOrNull(i)
        val counted = if (song.completed > 0) "听完 ${song.completed} 次" else "播放 ${song.plays} 次"
        RankRow(
            i + 1, file?.title ?: song.track.title,
            listOf(file?.artist ?: song.track.artist, counted, lengthOf(song.listenedMs), if (file == null) "不在曲库里" else "")
                .filter { it.isNotBlank() }.joinToString(" · "),
            art = { TrackArt(file?.uri, 48.dp, 14.dp, maxPx = 144) },
            onClick = file?.let { { onPlay(files.filterNotNull(), files.take(i).count { f -> f != null }) } },
        )
    }
}

private fun LazyListScope.topNames(kind: String, title: String, names: List<RankedName>) {
    if (names.isEmpty()) return
    item(key = "$kind-heading") { StatsHeading(title) }
    itemsIndexed(names, key = { _, n -> "$kind:${n.name}" }) { i, n ->
        RankRow(i + 1, n.name, "播放 ${n.plays} 次 · ${lengthOf(n.listenedMs)}")
    }
}

@Composable
private fun RankRow(rank: Int, title: String, detail: String, art: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$rank", color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(32.dp))
        if (art != null) {
            art()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(detail, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}
