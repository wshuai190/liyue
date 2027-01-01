package com.wshuai.liyue.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.ai.AiException
import com.wshuai.liyue.ai.CleanTitle
import com.wshuai.liyue.ai.MAX_CLEAN_TITLES
import com.wshuai.liyue.ai.TITLE_BATCH
import com.wshuai.liyue.ai.changedNames
import com.wshuai.liyue.ai.requestQueries
import com.wshuai.liyue.ai.requestTitles
import com.wshuai.liyue.ai.titleForAi
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Other ways to search for [query], asked for by a tap. Shows nothing without an AI key. */
@Composable
fun RewriteSuggestions(query: String, visible: Boolean, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    if (!visible || query.isBlank() || !aiConfigured(ctx)) return
    // A new query starts over and cancels a request still running for the old one.
    key(query) { RewriteRow(query, onPick) }
}

@Composable
private fun RewriteRow(query: String, onPick: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    // Null until an answer arrived; after that the same query is not sent again.
    var found by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf("") }
    val queries = found
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            queries == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    error = ""
                    scope.launch {
                        try { found = requestQueries(query) } catch (e: AiException) { error = e.message.orEmpty() }
                        busy = false
                    }
                }) { Text(tr("换个搜法", "Try other searches")) }
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
            }
            queries.isEmpty() -> Text(tr("AI 没有想到别的搜法", "AI found no other way to search"), color = Muted, style = MaterialTheme.typography.bodySmall)
            else -> Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                queries.forEach { q -> SuggestionChip(onClick = { onPick(q) }, label = { Text(q, maxLines = 1) }) }
            }
        }
        if (error.isNotEmpty()) Text(error, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Asks AI for the song, singer and show of [tracks] (the first [MAX_CLEAN_TITLES]), previews them
 * and hands the ticked ones to [onApply], which writes the tags and says whether that worked.
 * In the [CleanTitle] it receives, null means "leave this tag as it is".
 */
@Composable
fun CleanLibraryTitlesDialog(
    tracks: List<LocalTrack>, onApply: suspend (LocalTrack, CleanTitle) -> Boolean, onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val ready = remember { aiConfigured(ctx) }
    if (!ready || tracks.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    // Fixed at the start: applying changes the library, and with it the caller's list.
    val chosen = remember { tracks.distinctBy { it.id } }
    val batch = remember { chosen.take(MAX_CLEAN_TITLES) }
    // Leaving the dialog cancels the scope, and with it a request still running.
    val scope = rememberCoroutineScope()
    var asked by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<Pair<LocalTrack, CleanTitle>>>(emptyList()) }
    var ticked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var asking by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var stop by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var report by remember { mutableStateOf("") }

    fun ask() {
        if (asking || applying) return
        asking = true
        error = ""
        scope.launch {
            try {
                while (asked < batch.size) {
                    val part = batch.subList(asked, minOf(asked + TITLE_BATCH, batch.size))
                    val names = requestTitles(part.map { t ->
                        titleForAi(t.title, t.fileName) to t.artist.takeIf { it != "<unknown>" }.orEmpty()
                    })
                    val changed = part.zip(names).mapNotNull { (t, name) ->
                        name?.let { changedNames(it, t.title, t.artist, t.album) }?.let { t to it }
                    }
                    rows = rows + changed
                    // Without a song name the answer is the least certain, so that is left to the user.
                    ticked = ticked + changed.filter { it.second.song != null }.map { it.first.id }
                    asked += part.size
                }
            } catch (e: AiException) {
                error = e.message.orEmpty()
            }
            asking = false
        }
    }

    fun apply() {
        if (asking || applying) return
        val work = rows.filter { it.first.id in ticked }
        applying = true
        stop = false
        error = ""
        scope.launch {
            var saved = 0
            var failed = 0
            for ((n, row) in work.withIndex()) {
                if (stop) break
                report = tr("正在写入 ${n + 1} / ${work.size}", "Saving ${n + 1} / ${work.size}")
                val ok = try {
                    onApply(row.first, row.second)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (ok) {
                    saved++
                    rows = rows.filter { it.first.id != row.first.id }
                    ticked = ticked - row.first.id
                } else failed++
            }
            report = tr("已更新 $saved 首", "Updated $saved ${if (saved == 1) "song" else "songs"}") +
                if (failed > 0) tr("，$failed 首没有写入", ", $failed could not be saved") else ""
            applying = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!applying) onDismiss() },
        shape = RoundedCornerShape(30.dp),
        containerColor = Surface1,
        title = { Text(tr("AI 整理歌名", "Clean up titles with AI")) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (chosen.size > batch.size) tr("选了 ${chosen.size} 首，每次最多 $MAX_CLEAN_TITLES 首，这次只处理前 ${batch.size} 首。", "${chosen.size} songs selected. The limit is $MAX_CLEAN_TITLES at a time, so only the first ${batch.size} will be processed.")
                    else tr("这次处理 ${batch.size} 首（每次最多 $MAX_CLEAN_TITLES 首）。", "${batch.size} ${if (batch.size == 1) "song" else "songs"} to process (up to $MAX_CLEAN_TITLES at a time)."))
                Text(tr("会把这些歌的歌名或文件名、歌手名发送给 AI 服务。按下「应用」之前，不会改动任何文件。", "Song or file names and artist names are sent to the AI service. No file is changed until you tap “Apply”."),
                    color = Muted, style = MaterialTheme.typography.bodySmall)
                if (asking || (asked in 1 until batch.size)) {
                    Text(tr("已处理 $asked / ${batch.size}", "Processed $asked / ${batch.size}"), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { asked.toFloat() / batch.size }, modifier = Modifier.fillMaxWidth())
                }
                if (error.isNotEmpty()) Text(error, color = Danger, style = MaterialTheme.typography.bodySmall)
                if (asked in 1 until batch.size && !asking) TextButton(enabled = !applying, onClick = { ask() }) { Text(tr("继续处理剩下的", "Process the rest")) }
                if (report.isNotEmpty()) Text(report, style = MaterialTheme.typography.bodySmall)
                if (rows.isNotEmpty()) {
                    Text(tr("已勾选 ${ticked.size} / ${rows.size}", "${ticked.size} / ${rows.size} selected"), color = Muted, style = MaterialTheme.typography.labelMedium)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp)) {
                        items(rows, key = { it.first.id }) { (track, name) ->
                            CleanRow(track, name, track.id in ticked, !applying) {
                                ticked = if (track.id in ticked) ticked - track.id else ticked + track.id
                            }
                        }
                    }
                } else if (asked == batch.size && report.isEmpty()) Text(tr("没有需要改的歌名", "No titles need changing"))
            }
        },
        confirmButton = {
            if (asked == 0) Button(enabled = !asking, onClick = { ask() }) { Text(if (asking) tr("整理中…", "Working…") else tr("开始整理", "Start")) }
            else if (rows.isNotEmpty()) Button(enabled = !asking && !applying && ticked.isNotEmpty(), onClick = { apply() }) {
                Text(tr("应用 ${ticked.size} 首", "Apply to ${ticked.size}"))
            }
        },
        dismissButton = {
            if (applying) TextButton(enabled = !stop, onClick = { stop = true }) { Text(tr("停止", "Stop")) }
            else TextButton(onClick = onDismiss) { Text(tr("关闭", "Close")) }
        },
    )
}

@Composable
private fun CleanRow(track: LocalTrack, name: CleanTitle, ticked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, onClick = onToggle).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = ticked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            name.song?.let { Text(tr("歌名 → $it", "Song → $it"), style = MaterialTheme.typography.bodyMedium) }
            name.singer?.let { Text(tr("歌手 → $it", "Artist → $it"), style = MaterialTheme.typography.bodyMedium) }
            name.work?.let { Text(tr("作品 → $it", "From → $it"), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
