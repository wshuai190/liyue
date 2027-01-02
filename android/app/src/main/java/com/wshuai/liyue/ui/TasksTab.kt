package com.wshuai.liyue.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.DlState
import com.wshuai.liyue.DownloadItem
import com.wshuai.liyue.DownloadQueue
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.SecondSource
import com.wshuai.liyue.Storage
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.tr
import com.wshuai.liyue.videoHeight
import kotlinx.coroutines.cancel

// --------------------------------------------------------------------------- Downloads
@Composable
internal fun TasksTab(vm: MainViewModel, onOpen: (String) -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val desk = LocalSongDesk.current
    val downloads by DownloadQueue.items.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val active = downloads.count { !it.finished }
    val done = downloads.count { it.succeeded }
    Column(Modifier.fillMaxSize()) {
        PageHeader(tr("任务", "Tasks"), listOfNotNull(
            if (active > 0) tr("$active 个进行中", "$active in progress") else null,
            if (done > 0) tr("$done 个已完成", "$done finished") else null,
            tr("存到 ${Storage.displayPath}", "Saved to ${Storage.displayPath}"),
        ).joinToString(" · "), onSettings)
        RefusedCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (downloads.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, bottom = LocalDockSpace.current),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Outlined.DownloadDone, null, tint = Muted, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text(tr("还没有任务", "No tasks yet"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(tr("下载的歌会显示在这里，能看进度，失败的能重试。", "Songs you download show up here, with their progress and a way to try again."),
                    color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { desk.show(Page.SEARCH) }) { Text(tr("去搜歌", "Find songs")) }
            }
            return@Column
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = LocalDockSpace.current + 12.dp)) {
            item(key = "all") {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (downloads.any { it.interrupted }) AssistChip(onClick = { DownloadQueue.resumeInterrupted(ctx) }, label = { Text(tr("继续未完成", "Resume"), color = Accent) })
                    if (active > 0) AssistChip(onClick = vm::cancelAll, label = { Text(tr("全部取消", "Cancel all"), color = Danger) })
                    if (active < downloads.size) AssistChip(onClick = vm::clearFinished, label = { Text(tr("清除已完成", "Clear done")) })
                }
            }
            items(downloads, key = { it.jobId }) { d ->
                DownloadRow(d, onCancel = { vm.cancel(d) }, onRetry = { vm.retry(d) }, onOpen = { d.uri?.let(onOpen) }) {
                    val id = d.uri?.takeIf { videoHeight(d.quality) == null }?.substringAfterLast('/')?.toLongOrNull()
                    desk.open(MenuSong(
                        d.track.title, d.track.artist, local = library?.firstOrNull { it.id == id }, online = d.track, task = d,
                        // Just saved, the library may not know it yet.
                        find = if (id == null) null else ({ LocalLibrary.find(ctx, id) }), onPlay = if (d.succeeded) ({ d.uri?.let(onOpen) }) else null,
                    ))
                }
            }
        }
    }
}

/** Shown while YouTube refuses the network in use: what that means, and the two things that help. */
@Composable
internal fun RefusedCard(modifier: Modifier = Modifier) {
    val blocked by SecondSource.blocked.collectAsStateWithLifecycle()
    val checking by SecondSource.checking.collectAsStateWithLifecycle()
    if (!blocked) return
    val ctx = LocalContext.current
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Surface1) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
            Text(tr("YouTube 暂时不放行当前网络", "YouTube refuses this network for now"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(tr("歌会先从别的平台放。换到手机流量或别的 Wi-Fi、开关一次飞行模式，或重启路由器后，里乐会自动再试，没下成的歌也会接着下。",
                "Songs come from the other sites meanwhile. Once you switch to mobile data or another Wi-Fi, turn airplane mode on and off, or restart the router, Liyue tries again by itself and goes on with the songs that failed."),
                color = Muted, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    // The system's own panel with the switches for Wi-Fi and mobile data, on top of the app.
                    val panel = if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
                    runCatching { ctx.startActivity(Intent(panel)) }.onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
                }) { Text(tr("换网络", "Change network"), color = Accent) }
                TextButton(enabled = !checking, onClick = {
                    SecondSource.check { still -> ContextCompat.getMainExecutor(ctx).execute {
                        Toast.makeText(ctx, if (still) tr("YouTube 还是不放行", "YouTube still refuses") else tr("YouTube 可以用了", "YouTube works again"), Toast.LENGTH_SHORT).show()
                    } }
                }) { Text(if (checking) tr("正在试…", "Trying…") else tr("现在重试", "Try now"), color = if (checking) Muted else Accent) }
            }
        }
    }
}

@Composable
private fun DownloadRow(d: DownloadItem, onCancel: () -> Unit, onRetry: () -> Unit, onOpen: () -> Unit, onMenu: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).songTap(onMenu, onClick = if (d.succeeded) onOpen else onMenu)
            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(d.track.thumbnail, d.track.source, 48.dp, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                d.track.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            if (d.state == DlState.RUNNING) {
                Spacer(Modifier.height(6.dp))
                val barMod = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                if (d.progress >= 0)
                    LinearProgressIndicator(progress = { d.progress / 100f }, modifier = barMod, color = Accent, trackColor = Surface3)
                else LinearProgressIndicator(barMod, color = Accent, trackColor = Surface3)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                d.status, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = when (d.state) {
                    DlState.DONE, DlState.EXISTED -> Accent
                    DlState.FAILED -> MaterialTheme.colorScheme.error
                    else -> Muted
                },
            )
        }
        Spacer(Modifier.width(4.dp))
        when {
            !d.finished -> IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, tr("取消", "Cancel"), tint = Muted) }
            d.succeeded -> IconButton(onClick = onOpen) { Icon(Icons.Filled.PlayArrow, tr("播放", "Play"), tint = Accent) }
            else -> IconButton(onClick = onRetry) {
                Icon(Icons.Filled.Refresh, tr("重试", "Retry"),
                    tint = if (d.state == DlState.FAILED) MaterialTheme.colorScheme.error else Muted)
            }
        }
    }
}

