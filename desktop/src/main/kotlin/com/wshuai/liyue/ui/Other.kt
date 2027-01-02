package com.wshuai.liyue.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.*
import com.wshuai.liyue.ai.AiEngine
import com.wshuai.liyue.player.*
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------- downloads

/** Shown while YouTube refuses the network in use. */
@Composable
private fun RefusedCard() {
    val blocked by SecondSource.blocked.collectAsState()
    val checking by SecondSource.checking.collectAsState()
    if (blocked) Surface(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 10.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("YouTube 暂时不放行当前网络", "YouTube refuses this network for now"), style = MaterialTheme.typography.titleSmall)
                Text(tr("歌会先从别的平台放。换个网络后会自动再试，没下成的歌也会接着下；重启过路由器就点「现在重试」。",
                    "Songs come from the other sites meanwhile. On another network it is tried again by itself, also for the songs that failed; after restarting the router, press “Try now”."), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            TextButton({ SecondSource.check { still -> Notices.show(if (still) tr("YouTube 还是不放行", "YouTube still refuses") else tr("YouTube 可以用了", "YouTube works again")) } }, enabled = !checking) {
                Text(if (checking) tr("正在试…", "Trying…") else tr("现在重试", "Try now"))
            }
        }
    }
}

@Composable
internal fun TasksScreen(main: MainViewModel) {
    val items = DownloadQueue.items.collectAsState().value
    val open = items.count { !it.finished }
    val left = items.count { it.interrupted }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 8.dp)) {
        Heading(tr("下载任务", "Downloads")) {
            if (left > 0) Button({ DownloadQueue.resumeInterrupted(App.instance) }) { Text(tr("继续 $left 个未完成", "Resume $left")) }
            if (open > 0) TextButton({ main.cancelAll() }) { Text(tr("全部取消", "Cancel all")) }
            if (items.any { it.finished }) TextButton({ main.clearFinished() }) { Text(tr("清除已结束", "Clear finished")) }
        }
        RefusedCard()
        if (items.isEmpty()) Hint(tr("没有下载任务", "No downloads"))
        val library = main.library.collectAsState().value.orEmpty()
        val files = remember(library) { library.associateBy { it.uri.toString() } }
        var deleting by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
        TrashDialog(main, deleting) { deleting = emptyList() }
        ScrollList(Modifier.fillMaxSize()) {
            items(items, key = { it.jobId }) { d ->
                val play = { d.uri?.let { u -> main.playDownloaded(Uri.parse(u)) { Notices.show(tr("文件不见了", "The file is gone")) } }; Unit }
                MenuArea({ taskChoices(main, d, d.uri?.let(files::get)) { deleting = listOf(it) } }) { open ->
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).combinedClickable(onLongClick = open) { if (d.succeeded) play() }
                        .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(d.track.thumbnail?.let(::secure) ?: d.track.url?.let(::streamThumbnail), 42.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(d.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(if (d.state == DlState.EXISTED) tr("曲库里已经有了 ✓", "Already in your library ✓") else d.status, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = if (d.state == DlState.FAILED) Danger else Muted)
                            if (d.state == DlState.RUNNING) {
                                if (d.progress >= 0) LinearProgressIndicator({ d.progress / 100 }, Modifier.fillMaxWidth().padding(top = 4.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                            }
                        }
                        when {
                            d.succeeded -> Act(Icons.Filled.PlayArrow, tr("播放", "Play"), onClick = play)
                            d.finished -> Act(Icons.Filled.Refresh, tr("重试", "Retry")) { main.retry(d) }
                            else -> Act(Icons.Filled.Close, tr("取消", "Cancel")) { main.cancel(d) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- statistics

@Composable
internal fun StatsScreen(main: MainViewModel) {
    val app = App.instance
    val library = main.library.collectAsState().value.orEmpty()
    val index = remember(library) { RefIndex(library.map { it.toRef() }) }
    val currentId by PlayerConnection.currentId.collectAsState()
    var deleting by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    TrashDialog(main, deleting) { deleting = emptyList() }
    var period by remember { mutableStateOf(StatsPeriod.MONTH) }
    val stats by produceState<StatsSummary?>(null, period, library) {
        value = withContext(Dispatchers.IO) { summarize(withCurrentNames(PlayStats.load(app), library.map { it.toRef() }), period, System.currentTimeMillis(), ZoneId.systemDefault()) }
    }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 8.dp)) {
        Heading(tr("听歌统计", "Statistics")) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { StatsPeriod.entries.forEach { p -> FilterChip(period == p, { period = p }, { Text(p.label) }) } } }
        val s = stats ?: return
        if (s.plays == 0) return Hint(tr("这段时间还没有听歌记录", "Nothing played in this period yet"))
        ScrollList(Modifier.fillMaxSize()) {
            item {
                Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                    val minutes = s.listenedMs / 60_000
                    listOf(tr("收听时长", "Listened") to (if (minutes >= 60) tr("${minutes / 60} 小时 ${minutes % 60} 分", "${minutes / 60} h ${minutes % 60} min") else tr("$minutes 分钟", "$minutes min")),
                        tr("播放次数", "Plays") to "${s.plays}", tr("不同的歌", "Songs") to "${s.songs}", tr("连续天数", "Day streak") to "${s.streak}").forEach { (k, v) ->
                        Column { Text(v, style = MaterialTheme.typography.headlineSmall); Text(k, color = Muted, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            item { Heading(tr("最常听的歌", "Top songs")) }
            itemsIndexed(s.topSongs) { i, r ->
                val t = index.find(r.track)?.let(library::getOrNull)
                SongRow(r.track.title, r.track.artist, t?.id?.toString(), playsText(r.plays), t != null && currentId == t.id.toString(),
                    { if (t != null) main.play(listOf(t)) else Notices.show(tr("这首歌已经不在曲库里", "This song is not in the library any more")) },
                    leading = { Text("${i + 1}", Modifier.width(30.dp), color = Muted, style = MaterialTheme.typography.titleSmall) },
                    menu = t?.let { { songChoices(it, main::lookFor) { doomed -> deleting = listOf(doomed) } } })
            }
            if (s.topSingers.isNotEmpty()) { item { Heading(tr("最常听的歌手", "Top artists")) }; items(s.topSingers) { r -> RankLine(r.name, r.plays) } }
            if (s.topWorks.isNotEmpty()) { item { Heading(tr("最常听的作品", "Top shows")) }; items(s.topWorks) { r -> RankLine(r.name, r.plays) } }
        }
    }
}

@Composable
private fun RankLine(name: String, plays: Int) = Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
    Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
    Text(playsText(plays), color = Muted, style = MaterialTheme.typography.bodySmall)
}
private fun playsText(plays: Int) = tr("$plays 次", if (plays == 1) "1 play" else "$plays plays")

// ---------------------------------------------------------------------- settings

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(bottom = 14.dp).background(Bar, MaterialTheme.shapes.large).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
) { Text(title, style = MaterialTheme.typography.titleMedium); content() }

@Composable
private fun Note(text: String) = Text(text, color = Muted, style = MaterialTheme.typography.bodySmall)

internal fun pickFile(title: String, save: String? = null): File? {
    val d = FileDialog(null as Frame?, title, if (save != null) FileDialog.SAVE else FileDialog.LOAD)
    save?.let { d.file = it }
    d.isVisible = true
    return d.file?.let { File(d.directory, it) }
}

private fun pickFolder(start: File): File? {
    if (Engine.os == Engine.Os.MAC) {
        System.setProperty("apple.awt.fileDialogForDirectories", "true")
        try { return pickFile(tr("选择音乐文件夹", "Choose the music folder")) } finally { System.setProperty("apple.awt.fileDialogForDirectories", "false") }
    }
    val c = javax.swing.JFileChooser(start).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY }
    return if (c.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) c.selectedFile else null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(main: MainViewModel, web: DiscoveryVM, onLanguage: () -> Unit) {
    val app = App.instance
    val scope = rememberCoroutineScope()
    val prefs = remember { app.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val quality by main.quality.collectAsState()
    val engine by app.engineVersion.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Heading(tr("设置", "Settings"))
        Section(tr("语言", "Language")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(I18n.SYSTEM to tr("跟随系统", "System"), I18n.CHINESE to "中文", I18n.ENGLISH to "English").forEach { (mode, name) ->
                    FilterChip(I18n.mode(app) == mode, { I18n.setMode(app, mode); onLanguage() }, { Text(name) })
                }
            }
        }
        Section(tr("下载", "Downloads")) {
            var folder by remember { mutableStateOf(Storage.root(app)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(tr("音乐文件夹", "Music folder")); Note(folder.path) }
                OutlinedButton({ pickFolder(folder)?.let { Storage.setRoot(app, it); folder = it; main.refreshLibrary() } }) { Text(tr("更改", "Change")) }
            }
            Text(tr("音频格式", "Audio format"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(quality == ORIGINAL, { main.setQuality(ORIGINAL) }, { Text(tr("原始音质 M4A", "Original sound, M4A")) })
                FilterChip(quality == SMALL, { main.setQuality(SMALL) }, { Text(tr("省空间 M4A", "Space saver, M4A")) })
                listOf("128", "192", "256", "320").forEach { q -> FilterChip(quality == q, { main.setQuality(q) }, { Text("MP3 $q") }) }
            }
            Note(tr("原始音质不转码，音质最好、文件也小。MP3 会再压缩一次，只适合不支持 M4A 的老设备。", "Original sound is not converted: best quality and small files. An MP3 is compressed a second time; only for old devices that cannot play M4A."))
            var video by remember { mutableStateOf(videoQuality(app)) }
            Text(tr("MP4 视频最高清晰度", "Largest MP4 video"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { VIDEO_HEIGHTS.forEach { h ->
                FilterChip(videoHeight(video) == h, { setVideoQuality(app, h); video = videoQuality(app) }, { Text(heightName(h)) })
            } }
            var normal by remember { mutableStateOf(prefs.getBoolean("normalize", false)) }
            Toggle(tr("统一响度", "Even out loudness"), tr("下载时把每首歌调到差不多的音量", "Bring every download to a similar volume"), normal) { normal = it; prefs.edit().putBoolean("normalize", it).apply() }
            var save by remember { mutableStateOf(ListenRadio.savesPicks(app)) }
            Toggle(tr("随便听听时自动保存", "Save radio songs"), tr("电台放的歌同时下载到曲库", "Also download what the radio plays"), save) { save = it; ListenRadio.setSavesPicks(app, it) }
        }
        Section(tr("播放缓存", "Playback cache")) {
            var used by remember { mutableStateOf(0L) }
            LaunchedEffect(Unit) { used = withContext(Dispatchers.IO) { StreamCache.used(app) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Note(tr("在线听过的歌会留在这里，再听不用联网。已用 ", "Songs you streamed stay here so they play again offline. Using ") + formatBytes(used) + " / 512 MB")
                Spacer(Modifier.weight(1f))
                OutlinedButton({ scope.launch { withContext(Dispatchers.IO) { StreamCache.clear(app) }; used = 0 } }) { Text(tr("清空", "Clear")) }
            }
        }
        Section(tr("网页搜索 · Keenable", "Web search · Keenable")) {
            val configured by web.configured.collectAsState()
            val notice by web.notice.collectAsState()
            var key by remember { mutableStateOf("") }
            Note(if (configured) tr("正在使用你的个人 Key。", "Using your personal key.") else tr("默认用免费的公开搜索，不需要 Key。", "Uses the free public search; no key needed."))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(key, { key = it }, Modifier.weight(1f), singleLine = true, label = { Text(tr("个人 Key（可选）", "Personal key (optional)")) }, visualTransformation = PasswordVisualTransformation())
                Button({ web.save(key); key = "" }, enabled = key.isNotBlank()) { Text(tr("保存", "Save")) }
                if (configured) TextButton({ web.save("") }) { Text(tr("删除", "Delete")) }
            }
            if (notice.isNotBlank()) Note(notice)
        }
        Section(tr("AI 功能", "AI features")) {
            var key by remember { mutableStateOf("") }
            var url by remember { mutableStateOf(AiEngine.baseUrl(app)) }
            var model by remember { mutableStateOf(AiEngine.model(app)) }
            var on by remember { mutableStateOf(AiEngine.configured(app)) }
            var note by remember { mutableStateOf("") }
            Note(tr("填入任一 OpenAI 兼容服务后，可以用一句话在曲库里挑歌、翻译歌词。", "With any OpenAI-compatible service you can pick songs from your library in plain words and translate lyrics."))
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("服务地址", "Service URL")) })
            OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("模型", "Model")) })
            OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(if (on) tr("Key（已保存，留空不变）", "Key (saved; leave empty to keep)") else "Key") }, visualTransformation = PasswordVisualTransformation())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({ scope.launch { note = AiEngine.save(app, key, url, model) ?: tr("已保存", "Saved"); key = ""; on = AiEngine.configured(app) } }) { Text(tr("保存", "Save")) }
                OutlinedButton({ scope.launch { note = tr("正在测试…", "Testing…"); note = AiEngine.test().second } }, enabled = on) { Text(tr("测试连接", "Test")) }
                if (on) TextButton({ scope.launch { note = AiEngine.deleteKey(app) ?: tr("已删除", "Deleted"); on = AiEngine.configured(app) } }) { Text(tr("删除 Key", "Delete key")) }
                Note(note)
            }
        }
        Section(tr("备份", "Backup")) {
            Note(tr("包括收藏、歌单、播放记录和搜索历史，不含 Key 和音乐文件。和安卓版的备份文件通用。", "Favourites, playlists, play history and searches; no keys or music files. Works with the Android app's backups too."))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    pickFile(tr("保存备份", "Save backup"), "liyue-backup-${LocalDate.now()}.json")?.let { f -> scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { f.writeText(encodeBackup(collectBackup(app, main.library.value.orEmpty()), System.currentTimeMillis())) }.isSuccess }
                        Notices.show(if (ok) tr("备份已保存", "Backup saved") else tr("保存失败", "Could not save"))
                    } }
                }) { Text(tr("导出", "Export")) }
                OutlinedButton({
                    pickFile(tr("选择备份文件", "Choose a backup"))?.let { f -> scope.launch {
                        val ok = withContext(Dispatchers.IO) { runCatching { restoreBackup(app, decodeBackup(f.readText()), main.library.value.orEmpty(), replace = false) }.isSuccess }
                        main.reloadAfterRestore()
                        Notices.show(if (ok) tr("已合并到这台电脑", "Merged into this computer") else tr("这不是里乐的备份文件", "This is not a Liyue backup"))
                    } }
                }) { Text(tr("导入", "Import")) }
            }
        }
        Section(tr("关于", "About")) {
            Note("Liyue ${App.version} · yt-dlp ${engine ?: "…"} · FFmpeg 8.1.4 (LGPL) · QuickJS")
            Note("https://github.com/wshuai190/liyue")
        }
    }
}

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title); Note(detail) }
    Switch(on, onChange)
}
