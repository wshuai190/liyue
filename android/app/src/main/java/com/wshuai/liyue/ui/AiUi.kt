package com.wshuai.liyue.ui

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
import com.wshuai.liyue.player.LocalTrack
import kotlinx.coroutines.Dispatchers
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
        Text("AI 功能", style = MaterialTheme.typography.titleMedium)
        Text(if (configured) "Key 已加密保存在本机" else "未设置 Key，AI 功能关闭，其他功能照常使用",
            style = MaterialTheme.typography.bodyMedium)
        Text("使用 AI 功能时，只会把歌名或文件名、歌手或上传者名、你输入的句子或搜索词，以及要翻译的歌词发送给下面的服务。" +
            "音频文件不会发送。免费模型的服务方可能会保留这些文字。",
            color = Muted, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = key, onValueChange = { key = it; deleting = false; notice = "" }, singleLine = true, enabled = !busy,
            label = { Text(if (configured) "粘贴新 Key" else "粘贴 API Key") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        )
        OutlinedTextField(
            value = base, onValueChange = { base = it; notice = "" }, singleLine = true, enabled = !busy,
            label = { Text("服务地址（兼容 OpenAI 接口）") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        )
        OutlinedTextField(
            value = model, onValueChange = { model = it; notice = "" }, singleLine = true, enabled = !busy,
            label = { Text("模型") },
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
                        show("已保存", false)
                    } else show(error, true)
                    busy = false
                }
            }) { Text("保存") }
            TextButton(enabled = configured && !edited && !busy, onClick = {
                busy = true
                deleting = false
                show("正在测试…", false)
                scope.launch {
                    val (ok, text) = AiEngine.test()
                    show(text, !ok)
                    busy = false
                }
            }) { Text("测试连接") }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
        }
        if (configured) TextButton(enabled = !busy, onClick = {
            if (!deleting) { deleting = true; return@TextButton }
            busy = true
            scope.launch {
                val error = AiEngine.deleteKey(ctx)
                configured = AiEngine.configured(ctx)
                deleting = false
                show(error ?: "已删除 Key", error != null)
                busy = false
            }
        }) { Text(if (deleting) "确认删除 Key" else "删除本机 Key", color = Danger) }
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
                if (spec == null) message = "没能从这句话里得到筛选条件，换个说法，或直接用曲库搜索"
                else {
                    val found = withContext(Dispatchers.Default) {
                        applyFilter(spec, tracks.map { TrackInfo(it.title, it.artist, it.album, it.folder, it.durationMs) })
                            .map { tracks[it] }
                    }
                    matched = found
                    conditions = describe(spec)
                    message = if (found.isEmpty()) "曲库里没有符合条件的歌" else "找到 ${found.size} 首"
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
        title = { Text("一句话找歌") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!configured) Text("还没有设置 AI Key。在设置的「AI 功能」里粘贴 Key 后即可使用。")
                else {
                    OutlinedTextField(
                        value = sentence,
                        onValueChange = {
                            sentence = it.take(200)
                            matched = emptyList(); message = ""; conditions = ""
                        },
                        enabled = !busy, maxLines = 3,
                        placeholder = { Text("来点适合睡前的古风，不要翻唱") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { ask() }),
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    )
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 2.dp)
                    if (message.isNotEmpty()) Text(message)
                    if (conditions.isNotEmpty()) Text(conditions, color = Muted, style = MaterialTheme.typography.bodySmall)
                    Text("只发送这句话，曲库内容不会上传。", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (matched.isNotEmpty()) Button(onClick = { onPlay(matched); onDismiss() }) { Text("播放") }
            else if (configured) Button(enabled = !busy && sentence.isNotBlank(), onClick = { ask() }) { Text("找歌") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** The conditions in words, so an unexpected result can be understood. */
private fun describe(spec: LibraryFilterSpec): String = listOfNotNull(
    spec.categories.takeIf { it.isNotEmpty() }?.let { "类型：" + it.joinToString("、") },
    spec.singers.takeIf { it.isNotEmpty() }?.let { "歌手：" + it.joinToString("、") },
    spec.works.takeIf { it.isNotEmpty() }?.let { "作品：" + it.joinToString("、") },
    spec.includeWords.takeIf { it.isNotEmpty() }?.let { "包含：" + it.joinToString("、") },
    spec.excludeWords.takeIf { it.isNotEmpty() }?.let { "排除：" + it.joinToString("、") },
    spec.maxMinutes?.let { "最长 " + (if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()) + " 分钟" },
).joinToString(" · ")
