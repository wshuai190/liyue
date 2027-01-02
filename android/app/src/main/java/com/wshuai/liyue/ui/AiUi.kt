package com.wshuai.liyue.ui

import android.app.Service
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.ai.AiEngine
import com.wshuai.liyue.ai.AiException
import com.wshuai.liyue.ai.LibraryFilterSpec
import com.wshuai.liyue.ai.TrackInfo
import com.wshuai.liyue.ai.applyFilter
import com.wshuai.liyue.ai.requestFilter
import com.wshuai.liyue.label
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Whether an AI key is saved. Reads one preference, so it is cheap enough for composition. */
fun aiConfigured(ctx: Context): Boolean = AiEngine.configured(ctx)

/** Key, service address and model for the optional AI features; meant to sit inside a settings sheet. */
@Composable
fun AiSettingsSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var configured by remember { mutableStateOf(AiEngine.configured(ctx)) }
    var savedBase by remember { mutableStateOf(AiEngine.baseUrl(ctx)) }
    var savedModel by remember { mutableStateOf(AiEngine.model(ctx)) }
    var key by remember { mutableStateOf("") }
    var base by remember { mutableStateOf(savedBase) }
    var model by remember { mutableStateOf(savedModel) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    val edited = key.isNotBlank() || base != savedBase || model != savedModel

    fun show(text: String, error: Boolean) { notice = text; failed = error }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("AI 功能", "AI features"), style = MaterialTheme.typography.titleMedium)
        Text(if (configured) tr("Key 已加密保存在本机", "Key is stored encrypted on this device") else tr("未设置 Key，AI 功能关闭，其他功能照常使用", "No key set. AI features are off; everything else works as usual."),
            style = MaterialTheme.typography.bodyMedium)
        Text(tr("使用 AI 功能时，只会把歌名或文件名、歌手或上传者名、你输入的句子或搜索词，以及要翻译的歌词发送给下面的服务。" +
            "音频文件不会发送。免费模型的服务方可能会保留这些文字。",
            "AI features send only song or file names, artist or uploader names, the sentences or searches you type, " +
            "and lyrics to translate to the service below. Audio files are never sent. Providers of free models may keep this text."),
            color = Muted, style = MaterialTheme.typography.bodySmall)
        InputField(
            value = key, onValueChange = { key = it; deleting = false; notice = "" }, singleLine = true, enabled = !busy,
            label = { Text(if (configured) tr("粘贴新 Key", "Paste new key") else tr("粘贴 API Key", "Paste API key")) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        )
        InputField(
            value = base, onValueChange = { base = it; notice = "" }, singleLine = true, enabled = !busy,
            label = { Text(tr("服务地址（兼容 OpenAI 接口）", "Service URL (OpenAI-compatible)")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        )
        InputField(
            value = model, onValueChange = { model = it; notice = "" }, singleLine = true, enabled = !busy,
            label = { Text(tr("模型", "Model")) },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = edited && !busy, onClick = {
                busy = true
                deleting = false
                scope.launch {
                    val error = AiEngine.save(ctx, key, base, model)
                    configured = AiEngine.configured(ctx)
                    if (error == null) {
                        key = ""
                        savedBase = AiEngine.baseUrl(ctx); base = savedBase
                        savedModel = AiEngine.model(ctx); model = savedModel
                        show(tr("已保存", "Saved"), false)
                    } else show(error, true)
                    busy = false
                }
            }) { Text(tr("保存", "Save")) }
            TextButton(enabled = configured && !edited && !busy, onClick = {
                busy = true
                deleting = false
                show(tr("正在测试…", "Testing…"), false)
                scope.launch {
                    val (ok, text) = AiEngine.test()
                    show(text, !ok)
                    busy = false
                }
            }) { Text(tr("测试连接", "Test connection")) }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
        }
        if (configured) TextButton(enabled = !busy, onClick = {
            if (!deleting) { deleting = true; return@TextButton }
            busy = true
            scope.launch {
                val error = AiEngine.deleteKey(ctx)
                configured = AiEngine.configured(ctx)
                deleting = false
                show(error ?: tr("已删除 Key", "Key deleted"), error != null)
                busy = false
            }
        }) { Text(if (deleting) tr("确认删除 Key", "Confirm key deletion") else tr("删除本机 Key", "Delete key from device"), color = Danger) }
        if (notice.isNotEmpty()) Text(notice, color = if (failed) Danger else Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Turns one sentence into a filter over [tracks] and offers to play what matches. */
@Composable
fun AskLibraryDialog(tracks: List<LocalTrack>, onPlay: (List<LocalTrack>) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    // Leaving the dialog cancels the scope, and with it a request still running.
    val scope = rememberCoroutineScope()
    val configured = remember { aiConfigured(ctx) }
    var sentence by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var matched by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    var message by remember { mutableStateOf("") }
    var conditions by remember { mutableStateOf("") }

    fun ask() {
        if (busy || sentence.isBlank()) return
        busy = true
        matched = emptyList()
        message = ""
        conditions = ""
        scope.launch {
            try {
                val spec = requestFilter(sentence)
                if (spec == null) message = tr("没能从这句话里得到筛选条件，换个说法，或直接用曲库搜索", "Could not turn that into a filter. Rephrase it, or use library search.")
                else {
                    val found = withContext(Dispatchers.Default) {
                        applyFilter(spec, tracks.map { TrackInfo(it.title, it.artist, it.album, it.folder, it.durationMs) })
                            .map { tracks[it] }
                    }
                    matched = found
                    conditions = describe(spec)
                    message = if (found.isEmpty()) tr("曲库里没有符合条件的歌", "No songs in your library match") else tr("找到 ${found.size} 首", "Found ${found.size} ${if (found.size == 1) "song" else "songs"}")
                }
            } catch (e: AiException) {
                message = e.message.orEmpty()
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(30.dp),
        containerColor = Surface1,
        title = { Text(tr("一句话找歌", "Describe what to play")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!configured) Text(tr("还没有设置 AI Key。在设置的「AI 功能」里粘贴 Key 后即可使用。", "No AI key yet. Paste one under “AI features” in settings to use this."))
                else {
                    OutlinedTextField(
                        value = sentence,
                        onValueChange = {
                            sentence = it.take(200)
                            matched = emptyList(); message = ""; conditions = ""
                        },
                        enabled = !busy, maxLines = 3,
                        placeholder = { Text(tr("来点适合睡前的古风，不要翻唱", "Calm traditional songs for bedtime, no covers")) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { ask() }),
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = fieldColors())
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 2.dp)
                    if (message.isNotEmpty()) Text(message)
                    if (conditions.isNotEmpty()) Text(conditions, color = Muted, style = MaterialTheme.typography.bodySmall)
                    Text(tr("只发送这句话，曲库内容不会上传。", "Only this sentence is sent. Your library is not uploaded."), color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (matched.isNotEmpty()) Button(onClick = { onPlay(matched); onDismiss() }) { Text(tr("播放", "Play")) }
            else if (configured) Button(enabled = !busy && sentence.isNotBlank(), onClick = { ask() }) { Text(tr("找歌", "Find songs")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("关闭", "Close")) } },
    )
}

private fun listed(words: List<String>): String = words.joinToString(tr("、", ", "))

/** The conditions in words, so an unexpected result can be understood. */
private fun describe(spec: LibraryFilterSpec): String = listOfNotNull(
    spec.categories.takeIf { it.isNotEmpty() }?.let { tr("类型：", "Type: ") + listed(it.map(::label)) },
    spec.singers.takeIf { it.isNotEmpty() }?.let { tr("歌手：", "Artist: ") + listed(it) },
    spec.works.takeIf { it.isNotEmpty() }?.let { tr("作品：", "From: ") + listed(it) },
    spec.includeWords.takeIf { it.isNotEmpty() }?.let { tr("包含：", "Includes: ") + listed(it) },
    // Category names can appear among the excluded words.
    spec.excludeWords.takeIf { it.isNotEmpty() }?.let { tr("排除：", "Excludes: ") + listed(it.map(::label)) },
    spec.maxMinutes?.let {
        val minutes = if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
        tr("最长 $minutes 分钟", "Up to $minutes min")
    },
).joinToString(" · ")
