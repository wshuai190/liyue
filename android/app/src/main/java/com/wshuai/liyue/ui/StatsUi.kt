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
import com.wshuai.liyue.I18n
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
import com.wshuai.liyue.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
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
private fun hourName(hour: Int) = tr("$hour 点", "$hour:00")
private fun weekdayNames() =
    if (I18n.english) listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    else listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** English only. */
private fun timesText(n: Int) = if (n == 1) "once" else "$n times"

private fun lengthOf(ms: Long) = workLength(ms).ifEmpty { tr("0 分钟", "0 min") }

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
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("关闭", "Close")) }
                    Text(tr("听歌回顾", "Listening stats"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
                }
                val h = history
                val shown = page
                when {
                    h != null && h.empty -> Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("还没有足够的数据", "Not enough data yet"), style = MaterialTheme.typography.titleMedium)
                        Text(tr("播放记录从安装这个版本后才开始累计。听满 30 秒或听完一首歌，就会记到这里。", "Plays are counted from when this version was installed. A song counts once you hear 30 seconds of it or finish it."), color = Muted)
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
                    NumberCard(tr("听歌时长", "Listening time"), lengthOf(s.listenedMs), Modifier.weight(1f))
                    NumberCard(tr("播放次数", "Plays"), tr("${s.plays} 次", "${s.plays}"), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberCard(tr("听过的歌", "Songs played"), tr("${s.songs} 首", "${s.songs}"), Modifier.weight(1f))
                    NumberCard(tr("当前连续听歌", "Current streak"), tr("${s.streak} 天", pluralText(s.streak, "day")), Modifier.weight(1f))
                }
                s.longestDay?.let { NumberCard(tr("听得最久的一天", "Longest day"), "${dateText(it.day)} · ${lengthOf(it.listenedMs)}", Modifier.fillMaxWidth()) }
            }
        }
        if (s.listenedMs > 0) {
            item(key = "hours") {
                BarCard(tr("一天里什么时候听", "By time of day"), s.byHour, (0..23).map(::hourName), listOf(0, 6, 12, 18).map(::hourName), TextAlign.Start)
            }
            item(key = "weekdays") { BarCard(tr("一周里哪天听", "By day of the week"), s.byWeekday, weekdayNames(), weekdayNames(), TextAlign.Center) }
        }
        if (s.plays == 0) item(key = "none") {
            Text(tr("${page.period.label}还没有完整的播放记录。", "No full plays in this period yet."), color = Muted, modifier = Modifier.padding(start = 4.dp, top = 20.dp))
        }
        topSongs(s.topSongs, page.files, onPlay)
        topNames("singer", tr("常听的歌手", "Top artists"), s.topSingers)
        topNames("work", tr("常听的作品", "Top works"), s.topWorks)
        item(key = "note") {
            Text(tr("听满 30 秒或听完才算一次播放。播放记录从安装这个版本后才开始累计，" +
                since?.let { "现存最早的一条是 ${it.year}年${dateText(it)}，" }.orEmpty() + "最多保留最近约 $MAX_EVENTS 次。",
                "A play counts after 30 seconds or when the song ends. Plays are counted from when this version was installed. " +
                    since?.let { "The oldest one kept is from ${dateText(it)}, ${it.year}. " }.orEmpty() +
                    "About $MAX_EVENTS of the latest plays are kept."),
                color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp, top = 24.dp))
        }
    }
}

private fun dateText(day: LocalDate) =
    tr("${day.monthValue}月${day.dayOfMonth}日", "${day.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${day.dayOfMonth}")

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
    val spoken = title + tr("：", ": ") + values.indices.filter { values[it] > 0 }.joinToString(tr("，", ", ")) { "${names[it]} ${lengthOf(values[it])}" }
    Surface(Modifier.fillMaxWidth().padding(top = 10.dp), shape = CardShape20, color = Surface1) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text((if (tapped < 0) tr("最多：", "Most: ") else "") + "${names[marked]} · ${lengthOf(values[marked])}",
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
    item(key = "songs") { StatsHeading(tr("最常听的歌", "Top songs")) }
    itemsIndexed(songs, key = { _, song -> "song:${song.track.nameKey}" }) { i, song ->
        val file = files.getOrNull(i)
        val counted = if (song.completed > 0) tr("听完 ${song.completed} 次", "finished ${timesText(song.completed)}") else tr("播放 ${song.plays} 次", pluralText(song.plays, "play"))
        RankRow(
            i + 1, file?.title ?: song.track.title,
            listOf(file?.artist ?: song.track.artist, counted, lengthOf(song.listenedMs), if (file == null) tr("不在曲库里", "not in library") else "")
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
        RankRow(i + 1, n.name, tr("播放 ${n.plays} 次 · ${lengthOf(n.listenedMs)}", "${pluralText(n.plays, "play")} · ${lengthOf(n.listenedMs)}"))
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
