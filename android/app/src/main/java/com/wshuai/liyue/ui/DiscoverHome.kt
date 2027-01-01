package com.wshuai.liyue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.wshuai.liyue.ChartSong
import com.wshuai.liyue.Charts
import com.wshuai.liyue.I18n
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayStats
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.SmartKind
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.rankMix
import com.wshuai.liyue.player.singerOf
import com.wshuai.liyue.player.smartLists
import com.wshuai.liyue.player.toRef
import com.wshuai.liyue.tr
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CHART_TOP = 10

/**
 * What the discover page shows before anything is searched. Sections without data are left out.
 * [onFill] only fills the search box; [onSearch] fills it and searches.
 */
@Composable
internal fun DiscoverHome(
    library: List<LocalTrack>, suggestions: List<String>, note: String,
    onPlay: (List<LocalTrack>) -> Unit, onFill: (String) -> Unit, onSearch: (String) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    // The player's state also carries the position; only a new song or a pause matters here.
    val player = PlayerConnection.state.collectAsStateWithLifecycle()
    val playingId by remember { derivedStateOf { player.value.current?.mediaId } }
    val isPlaying by remember { derivedStateOf { player.value.isPlaying } }

    val prefs = remember { app.getSharedPreferences("local_music", 0) }
    val recentIds = remember(playingId, isPlaying, library) {
        prefs.getString("recent", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    }
    val stars = remember(library) { prefs.getStringSet("stars", null).orEmpty().toSet() }
    val recent = remember(library, recentIds) {
        val byId = library.associateBy { it.id }
        recentIds.mapNotNull { byId[it] }
    }
    // The same mix as the library tab's "为你播放" button.
    val mix by produceState(emptyList<LocalTrack>(), library, stars, recentIds) {
        value = if (library.size < 2 || recentIds.isEmpty() && stars.isEmpty()) emptyList()
        else withContext(Dispatchers.Default) {
            val byId = library.associateBy { it.id }
            val fav = library.filter { it.uri.toString() in stars }.map { it.id }.toSet()
            rankMix(byId.keys.toList(), library.associate { it.id to localSearchKey(it.artist) }, fav, recentIds)
                .take(30).mapNotNull { byId[it] }
        }
    }
    val most by produceState(emptyList<LocalTrack>(), library) {
        value = if (library.isEmpty()) emptyList() else withContext(Dispatchers.IO) {
            val events = runCatching { PlayStats.load(app) }.getOrDefault(emptyList())
            if (events.isEmpty()) emptyList()
            else smartLists(library.map { it.toRef() }, library.map { it.dateAdded }, events, System.currentTimeMillis())[SmartKind.MOST]
                .orEmpty().take(15).map { library[it] }
        }
    }
    val chart by produceState(Charts.latest) {
        value = Charts.cached(app)
        Charts.refresh(app)?.let { value = it }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Greeting()
        if (recent.isNotEmpty()) ContinueSection(recent, onPlay)
        if (mix.isNotEmpty()) MixCard(mix) { onPlay(mix) }
        if (most.isNotEmpty()) MostPlayedSection(most, onPlay)
        if (chart.isNotEmpty()) ChartSection(chart, onSearch)
        SuggestionSection(suggestions, note, onFill)
    }
}

@Composable
private fun Greeting() {
    val hour = LocalTime.now().hour
    val date = remember(I18n.english) {
        if (I18n.english) DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)
        else DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)
    }.format(LocalDate.now())
    Column {
        Text(when (hour) { in 5..11 -> tr("早上好", "Good morning"); in 12..17 -> tr("下午好", "Good afternoon"); else -> tr("晚上好", "Good evening") },
            style = MaterialTheme.typography.headlineMedium)
        Text(date, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun OneLine(text: String, muted: Boolean = false) = Text(
    text, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (muted) Muted else Color.Unspecified,
    style = if (muted) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
)

/** The song's name with its singer under it, when one is known. */
@Composable
private fun SongText(track: LocalTrack, modifier: Modifier = Modifier) {
    val singer = remember(track) { singerOf(track.title, track.artist) ?: track.artist }
    Column(modifier) {
        OneLine(track.title)
        if (singer.isNotBlank()) OneLine(singer, muted = true)
    }
}

@Composable
private fun ContinueSection(recent: List<LocalTrack>, onPlay: (List<LocalTrack>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(tr("继续播放", "Continue listening"))
        recent.take(4).chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { track ->
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Surface1)
                            .clickable { onPlay(listOf(track) + recent.filter { it.id != track.id }) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArt(track.uri, 40.dp, 10.dp)
                        SongText(track, Modifier.weight(1f).padding(start = 10.dp))
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MixCard(mix: List<LocalTrack>, onPlay: () -> Unit) {
    val tint = lerp(Surface2, Accent, 0.32f)
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(tint, Surface1)))
            .clickable(onClick = onPlay).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(tr("为你播放", "For you"), style = MaterialTheme.typography.titleLarge)
            Text(tr("按收藏和最近听的歌手排的 ${mix.size} 首", "${mix.size} songs from your favourites and recent artists"), color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(18.dp))
            // Part of the card, which is the button.
            Row(Modifier.clip(CircleShape).background(Color.White).padding(start = 10.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr("播放", "Play"), color = Color.Black, style = MaterialTheme.typography.labelLarge)
            }
        }
        val covers = mix.take(3)
        Box(Modifier.size(width = (76 + 26 * (covers.size - 1)).dp, height = 76.dp)) {
            // Last first, so the first song's cover ends up on top.
            covers.indices.reversed().forEach { i ->
                TrackArt(covers[i].uri, 76.dp, 14.dp,
                    modifier = Modifier.offset(x = (26 * i).dp).border(2.dp, Surface1, RoundedCornerShape(14.dp)))
            }
        }
    }
}

@Composable
private fun MostPlayedSection(most: List<LocalTrack>, onPlay: (List<LocalTrack>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(tr("最常听", "Most played"))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(most, key = { "home-most-${it.id}" }) { track ->
                Column(Modifier.width(116.dp).clip(RoundedCornerShape(16.dp))
                    .clickable { onPlay(most.dropWhile { it.id != track.id } + most.takeWhile { it.id != track.id }) }) {
                    TrackArt(track.uri, 116.dp, 16.dp, maxPx = 384)
                    SongText(track, Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun ChartSection(chart: List<ChartSong>, onSearch: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shown = if (open) chart else chart.take(CHART_TOP)
    val today = LocalDate.now()
    Column {
        SectionTitle(tr("榜单 · 热门歌曲", "Charts · Top songs"))
        Text(tr("Apple Music 台湾热门歌曲，点一首就去搜索", "Top songs on Apple Music Taiwan. Tap one to search for it"), color = Muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        shown.forEach { song ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onSearch(song.query) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${song.rank}", Modifier.width(30.dp), textAlign = TextAlign.Center,
                    color = if (song.rank <= 3) Accent else Muted, style = MaterialTheme.typography.titleSmall)
                Box(Modifier.padding(start = 6.dp).size(44.dp).clip(RoundedCornerShape(10.dp)).background(Surface3)) {
                    if (song.artwork.isNotEmpty()) AsyncImage(song.artwork, contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    OneLine(song.name)
                    OneLine(song.artist, muted = true)
                }
                if (song.isNew(today)) Text(tr("新歌", "New"), color = Accent, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(end = 8.dp))
            }
        }
        if (chart.size > CHART_TOP) TextButton(onClick = { open = !open }) {
            Text(if (open) tr("收起", "Show less") else tr("展开其余 ${chart.size - CHART_TOP} 首", "Show ${chart.size - CHART_TOP} more"))
        }
    }
}

@Composable
private fun SuggestionSection(suggestions: List<String>, note: String, onFill: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(tr("试试这些", "Try these"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.forEach { word ->
                Box(Modifier.height(36.dp).clip(CircleShape).background(Surface2).clickable { onFill(word) }
                    .padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Text(word, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text(note, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}
