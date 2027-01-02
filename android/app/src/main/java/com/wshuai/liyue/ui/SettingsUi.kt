package com.wshuai.liyue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.I18n
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.Storage
import com.wshuai.liyue.VIDEO_HEIGHTS
import com.wshuai.liyue.heightName
import com.wshuai.liyue.player.Playlist
import com.wshuai.liyue.player.formatBytes
import com.wshuai.liyue.setVideoQuality
import com.wshuai.liyue.tr
import com.wshuai.liyue.videoHeight
import com.wshuai.liyue.videoQuality
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val QUALITIES get() = listOf(
    com.wshuai.liyue.ORIGINAL to tr("原始音质 M4A · 推荐，不转码，每首 4–6 MB", "Original sound, M4A · recommended, not converted, 4 to 6 MB per song"),
    com.wshuai.liyue.SMALL to tr("省空间 M4A · 同样不转码，音质略低，每首约 3 MB", "Space saver, M4A · not converted either, slightly lower quality, about 3 MB per song"),
    "320" to tr("MP3 320 kbps · 每首约 10 MB", "MP3 320 kbps · about 10 MB per song"),
    "192" to tr("MP3 192 kbps · 每首约 6 MB", "MP3 192 kbps · about 6 MB per song"),
    "128" to tr("MP3 128 kbps · 每首约 4 MB", "MP3 128 kbps · about 4 MB per song"),
)

// --------------------------------------------------------------------------- Settings
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSheet(vm: MainViewModel, keys:()->Unit, onDismiss: () -> Unit) {
    val quality by vm.quality.collectAsStateWithLifecycle()
    val subfolder by vm.subfolder.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Darker than the Surface1 sections, so the groups stand out.
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
        ) {
            Text(tr("设置", "Settings"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))

            SettingsSection("语言 / Language") {
                val ctx = LocalContext.current
                val current = remember { I18n.mode(ctx) }
                // The two languages are always named in their own language.
                val languages = listOf(I18n.SYSTEM to tr("跟随系统", "System"), I18n.CHINESE to "中文", I18n.ENGLISH to "English")
                languages.forEachIndexed { i, (mode, name) ->
                    if (i > 0) SettingsDivider()
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = current == mode, role = Role.RadioButton) {
                                if (current != mode) {
                                    I18n.setMode(ctx, mode)
                                    activityOf(ctx)?.recreate()
                                }
                            }
                            .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == mode, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(name)
                    }
                }
            }

            SettingsSection(tr("下载", "Downloads")) {
                Text(
                    tr("音频格式（转成 MP3 会再压缩一次，只适合不支持 M4A 的老设备）", "Audio format (an MP3 is compressed a second time; only for old devices that cannot play M4A)"), style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                )
                (QUALITIES + listOf("256", "96").filter { it == quality }.map { it to "MP3 $it kbps" }).forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = quality == value, role = Role.RadioButton) { vm.setQuality(value) }
                            .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = quality == value, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label)
                    }
                    SettingsDivider()
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    val settingsCtx = androidx.compose.ui.platform.LocalContext.current
                    var height by remember { mutableStateOf(videoHeight(videoQuality(settingsCtx))) }
                    Text(tr("MP4 视频最高清晰度", "Largest MP4 video"))
                    Text(tr("搜索结果上方打开「MP4 视频」后，下载会带画面，存到 ${Storage.videoPath}", "With “MP4 video” on above the search results, downloads keep the picture and go to ${Storage.videoPath}"),
                        style = MaterialTheme.typography.bodySmall, color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VIDEO_HEIGHTS.forEach { h -> FilterChip(height == h, { setVideoQuality(settingsCtx, h); height = h }, { Text(heightName(h)) }) }
                    }
                }
                SettingsDivider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("歌单文件夹", "Playlist folders"))
                        Text(
                            tr("按歌单和专辑分别存放", "Keep each playlist and album in its own folder"),
                            style = MaterialTheme.typography.bodySmall, color = Muted,
                        )
                    }
                    Switch(checked = subfolder, onCheckedChange = vm::setSubfolder)
                }
            }

            SettingsSection(tr("播放", "Playback")) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
                var skip by remember { mutableStateOf(prefs.getBoolean("skip_silence", false)) }
                var level by remember { mutableStateOf(prefs.getBoolean("normalize", false)) }
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("下载时统一音量", "Even out volume when downloading"))
                        Text(tr("新下载的歌响度拉到同一水平，不同来源不再忽大忽小", "Brings new downloads to the same loudness, whatever their source"), color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.material3.Switch(checked = level, onCheckedChange = {
                        level = it; prefs.edit().putBoolean("normalize", it).apply()
                    })
                }
                SettingsDivider()
                var showEq by remember { mutableStateOf(false) }
                EqualizerEntryRow { showEq = true }
                if (showEq) EqualizerSheet { showEq = false }
                SettingsDivider()
                var cacheBytes by remember { mutableStateOf(-1L) }
                LaunchedEffect(Unit) {
                    cacheBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.wshuai.liyue.player.StreamCache.used(ctx) }
                }
                val cacheScope = androidx.compose.runtime.rememberCoroutineScope()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("播放缓存", "Streaming cache"))
                        Text(
                            (if (cacheBytes < 0) tr("正在计算…", "Calculating…") else tr("已用 ${com.wshuai.liyue.player.formatBytes(cacheBytes)}", "${com.wshuai.liyue.player.formatBytes(cacheBytes)} used")) +
                                tr(" · 上限 512 MB。直接播放过的歌再听不用重新加载，满了自动清最久没听的", " · 512 MB limit. Streamed songs replay without loading again; the least recently played are removed when it is full"),
                            color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = cacheBytes > 0, onClick = {
                        cacheScope.launch {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.wshuai.liyue.player.StreamCache.clear(ctx) }
                            cacheBytes = 0
                        }
                    }) { Text(tr("清空", "Clear")) }
                }
                SettingsDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("跳过静音", "Skip silence"))
                        Text(tr("跳过歌曲里长时间的无声段落", "Skips long silent parts within songs"), color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.material3.Switch(checked = skip, onCheckedChange = {
                        skip = it; prefs.edit().putBoolean("skip_silence", it).apply()
                        com.wshuai.liyue.player.PlaybackService.live?.setSkipSilence(it)
                    })
                }
            }

            SettingsSection(tr("存储", "Storage")) {
                SettingsInfo(tr("存储位置", "Location"), Storage.displayPath)
                SettingsDivider()
                val lib = library
                SettingsInfo(
                    tr("本机歌曲", "Songs on this phone"),
                    if (lib == null) tr("正在扫描…", "Scanning…") else tr("${lib.size} 首 · ${formatBytes(lib.sumOf { it.sizeBytes })}", "${lib.size} song${if (lib.size == 1) "" else "s"} · ${formatBytes(lib.sumOf { it.sizeBytes })}"),
                )
                SettingsDivider()
                Text(
                    tr("这些歌曲会出现在任何音乐播放器中，无需联网即可播放。", "These songs show up in any music player and play offline."),
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            SettingsSection("Keenable") {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = keys)
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("Keenable 账号与用量", "Keenable account and usage"), Modifier.weight(1f))
                    Text("›", color = Muted, style = MaterialTheme.typography.titleLarge)
                }
            }

            Box(Modifier.padding(top = 20.dp)) { AiSettingsSection() }

            Box(Modifier.padding(top = 20.dp)) { BackupSection(onRestored = vm::reloadAfterRestore) }

            Text(
                tr("个人版 · 不自动更新", "Personal build · no automatic updates"), color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp),
            )
        }
    }
}

/** The activity behind [ctx], which may be wrapped by a theme or a dialog. */
private tailrec fun activityOf(ctx: android.content.Context): android.app.Activity? = when (ctx) {
    is android.app.Activity -> ctx
    is android.content.ContextWrapper -> activityOf(ctx.baseContext)
    else -> null
}

/** A titled, rounded group of settings rows. */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(
        title, style = MaterialTheme.typography.titleSmall, color = Accent,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1), content = content)
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SettingsInfo(label: String, value: String) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(label)
        Text(value, style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}
