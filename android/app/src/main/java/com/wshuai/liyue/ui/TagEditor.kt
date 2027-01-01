package com.wshuai.liyue.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.ai.AiException
import com.wshuai.liyue.ai.requestTitles
import com.wshuai.liyue.ai.titleForAi
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.SongTags
import com.wshuai.liyue.player.TagField
import com.wshuai.liyue.player.TagSuggestion
import com.wshuai.liyue.player.TagWriteResult
import com.wshuai.liyue.player.TagWriter
import com.wshuai.liyue.player.tagProblem
import com.wshuai.liyue.player.tagSuggestions
import com.wshuai.liyue.tr
import kotlinx.coroutines.launch

/** Edits the title, artist and album stored in a song. [onDone] runs after a successful save. */
@Composable
fun TagEditorDialog(track: LocalTrack, onDone: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val known = remember(track.uri) { SongTags(track.title, track.artist, track.album.orEmpty()) }
    var original by remember(track.uri) { mutableStateOf(known) }
    var tags by remember(track.uri) { mutableStateOf(known) }
    var loading by remember(track.uri) { mutableStateOf(true) }
    var saving by remember(track.uri) { mutableStateOf(false) }
    var error by remember(track.uri) { mutableStateOf<String?>(null) }
    // Each increase starts one save; the second one follows the system's permission dialog.
    var attempt by remember(track.uri) { mutableIntStateOf(0) }
    var granted by remember(track.uri) { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            granted = true
            attempt++
        } else {
            saving = false
            error = tr("没有获得修改权限，文件未改动", "Permission was not given. The file is unchanged")
        }
    }

    LaunchedEffect(track.uri) {
        original = TagWriter.read(ctx, track.uri, known)
        tags = original
        loading = false
    }
    LaunchedEffect(track.uri, attempt) {
        if (attempt == 0) return@LaunchedEffect
        when (val result = TagWriter.write(ctx, track.uri, tags)) {
            TagWriteResult.Saved -> {
                saving = false
                done()
            }
            is TagWriteResult.Failed -> {
                saving = false
                error = result.message
            }
            is TagWriteResult.NeedsPermission -> if (granted) {
                saving = false
                error = tr("系统仍不允许修改这个文件", "Android still doesn't allow changes to this file")
            } else {
                permission.launch(IntentSenderRequest.Builder(result.sender).build())
            }
        }
    }

    val busy = loading || saving
    fun changes(s: TagSuggestion) = s.value != when (s.field) {
        TagField.TITLE -> tags.title
        TagField.ARTIST -> tags.artist
        TagField.ALBUM -> tags.album
    }
    // The file name still holds the original video title after tags were cleaned, so it is the
    // better source: a title that was cleaned wrongly can be put right from it.
    val suggestions = remember(original, tags) {
        val fromFile = track.fileName.takeIf { it.isNotBlank() && it != original.title }
            ?.let { tagSuggestions(original.copy(title = it)) }.orEmpty()
        (fromFile + tagSuggestions(original)).distinctBy { it.field }.filter { changes(it) }
    }

    // Optional: only offered when an AI key is saved, and only fills a field when a chip is tapped.
    val aiReady = remember { aiConfigured(ctx) }
    // Leaving the dialog cancels the scope, and with it a request still running.
    val scope = rememberCoroutineScope()
    var asking by remember(track.uri) { mutableStateOf(false) }
    var aiFound by remember(track.uri) { mutableStateOf<List<TagSuggestion>>(emptyList()) }
    var aiNote by remember(track.uri) { mutableStateOf("") }
    fun askAi() {
        if (asking) return
        asking = true
        aiFound = emptyList()
        aiNote = ""
        scope.launch {
            try {
                val artist = original.artist.takeIf { it != "<unknown>" }.orEmpty()
                val names = requestTitles(listOf(titleForAi(original.title, track.fileName) to artist)).firstOrNull()
                aiFound = listOfNotNull(
                    names?.song?.let { TagSuggestion(TagField.TITLE, it) },
                    names?.singer?.let { TagSuggestion(TagField.ARTIST, it) },
                    names?.work?.let { TagSuggestion(TagField.ALBUM, it) },
                )
                if (aiFound.none { changes(it) }) aiNote = tr("AI 没有新的建议", "The AI has no new suggestions")
            } catch (e: AiException) {
                aiNote = e.message.orEmpty()
            }
            asking = false
        }
    }
    fun edit(field: TagField, value: String) {
        error = null
        tags = when (field) {
            TagField.TITLE -> tags.copy(title = value)
            TagField.ARTIST -> tags.copy(artist = value)
            TagField.ALBUM -> tags.copy(album = value)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        shape = RoundedCornerShape(30.dp),
        title = { Text(tr("编辑标签", "Edit tags")) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TagInput(TagField.TITLE, tags.title, !busy) { edit(TagField.TITLE, it) }
                TagInput(TagField.ARTIST, tags.artist, !busy) { edit(TagField.ARTIST, it) }
                TagInput(TagField.ALBUM, tags.album, !busy) { edit(TagField.ALBUM, it) }
                if (suggestions.isNotEmpty() || aiReady) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("建议", "Suggestions"), style = MaterialTheme.typography.labelMedium, color = Muted, modifier = Modifier.weight(1f))
                    if (asking) CircularProgressIndicator(Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
                    if (aiReady) TextButton(enabled = !busy && !asking, onClick = { askAi() }) { Text(tr("AI 建议", "Ask AI")) }
                }
                if (suggestions.isNotEmpty()) SuggestionRow(suggestions, !busy) { edit(it.field, it.value) }
                val fromAi = aiFound.filter { changes(it) && it !in suggestions }
                if (fromAi.isNotEmpty()) SuggestionRow(fromAi, !busy) { edit(it.field, it.value) }
                if (aiNote.isNotEmpty()) Text(aiNote, style = MaterialTheme.typography.bodySmall, color = Muted)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val problem = tagProblem(tags)
                error = problem
                if (problem == null) {
                    granted = false
                    saving = true
                    attempt++
                }
            }) { Text(if (saving) tr("保存中…", "Saving…") else tr("保存", "Save")) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(tr("取消", "Cancel")) } },
    )
}

@Composable
private fun SuggestionRow(suggestions: List<TagSuggestion>, enabled: Boolean, onPick: (TagSuggestion) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        suggestions.forEach { s ->
            SuggestionChip(
                onClick = { onPick(s) },
                enabled = enabled,
                label = { Text(tr("${s.field.label}：${s.value}", "${s.field.label}: ${s.value}"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun TagInput(field: TagField, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        label = { Text(field.label) },
        shape = RoundedCornerShape(16.dp),
    )
}
