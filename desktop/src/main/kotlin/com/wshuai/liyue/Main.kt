package com.wshuai.liyue

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.wshuai.liyue.media.SystemControls
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlaylistStore
import com.wshuai.liyue.ui.*
import java.awt.Dimension
import java.io.RandomAccessFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class Page(private val zh: String, private val en: String, val icon: ImageVector) {
    HOME("发现", "Discover", Icons.Filled.Explore), LIBRARY("曲库", "Library", Icons.Filled.LibraryMusic),
    LISTS("歌单", "Playlists", Icons.AutoMirrored.Filled.QueueMusic), TASKS("下载", "Downloads", Icons.Filled.Download),
    STATS("统计", "Statistics", Icons.Filled.BarChart), SETTINGS("设置", "Settings", Icons.Filled.Settings);
    val label get() = tr(zh, en)
}

/** The models behind the window. They live as long as the app does. */
internal class Models {
    val main = MainViewModel(App.instance)
    val web = DiscoveryVM(App.instance)
}

@Composable
internal fun LiyueWindow(models: Models, start: Page = Page.HOME) {
    var page by remember { mutableStateOf(start) }
    var side by remember { mutableStateOf(Side.NONE) }
    var language by remember { mutableStateOf(0) }
    val notice by Notices.current.collectAsState()
    val tasks by DownloadQueue.items.collectAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    // A search begun on another page shows its results on the first one.
    val asked by models.main.shared.collectAsState()
    LaunchedEffect(asked) { if (asked > 0) page = Page.HOME }
    LaunchedEffect(focused, side) { PlayerConnection.calm = !focused && side != Side.LYRICS && side != Side.VIDEO }
    AppTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            key(language) {
                Column {
                    Row(Modifier.weight(1f)) {
                        Column(Modifier.width(190.dp).fillMaxHeight().background(Bar).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr("里乐", "Liyue"), Modifier.padding(start = 12.dp, top = 10.dp, bottom = 14.dp), style = MaterialTheme.typography.headlineSmall)
                            Page.entries.forEach { p ->
                                val on = p == page && side != Side.VIDEO
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                    .clickable { page = p; if (side == Side.VIDEO) side = Side.NONE }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(p.icon, null, Modifier.size(20.dp), tint = if (on) MaterialTheme.colorScheme.primary else Muted)
                                    Text(p.label, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleSmall)
                                    val open = tasks.count { !it.finished }
                                    if (p == Page.TASKS && open > 0) Text("$open", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (side == Side.VIDEO) VideoView { side = Side.NONE } else when (page) {
                                Page.HOME -> HomeScreen(models.main, models.web)
                                Page.LIBRARY -> LibraryScreen(models.main)
                                Page.LISTS -> PlaylistsScreen(models.main)
                                Page.TASKS -> TasksScreen(models.main)
                                Page.STATS -> StatsScreen(models.main)
                                Page.SETTINGS -> SettingsScreen(models.main, models.web) { language++ }
                            }
                            notice?.let { n ->
                                LaunchedEffect(n) { delay(3_500); Notices.current.compareAndSet(n, null) }
                                Surface(Modifier.align(Alignment.BottomCenter).padding(20.dp), color = Color(0xFF3A3C46), shape = RoundedCornerShape(10.dp)) { Text(n.second, Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
                            }
                        }
                        if (side != Side.NONE && side != Side.VIDEO) SidePanel(side) { side = Side.NONE }
                    }
                    PlayerBar(side) { side = it }
                }
            }
        }
    }
}

/** Playing and volume from the keyboard. Keys that a text field uses itself never get here. */
private fun shortcut(e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    val command = e.isCtrlPressed || e.isMetaPressed
    when {
        e.key == Key.Spacebar && !command -> PlayerConnection.togglePlay()
        command && e.key == Key.DirectionRight -> PlayerConnection.next()
        command && e.key == Key.DirectionLeft -> PlayerConnection.previous()
        command && e.key == Key.DirectionUp -> PlayerConnection.volumeStep(0.05f)
        command && e.key == Key.DirectionDown -> PlayerConnection.volumeStep(-0.05f)
        e.key == Key.DirectionRight && !command -> PlayerConnection.seekBy(10_000)
        e.key == Key.DirectionLeft && !command -> PlayerConnection.seekBy(-10_000)
        else -> return false
    }
    return true
}

/** Lets the build check a finished package: writes what the shipped programs answer to a file, then quits. */
private fun selfTest(report: java.io.File) {
    val text = try {
        val ffmpeg = Engine.ffmpeg(listOf("-v", "error", "-f", "s16le", "-ar", "44100", "-ac", "1", "-i", "pipe:0", "-f", "mp3", "pipe:1")).start().run {
            outputStream.use { it.write(ByteArray(88_200)) }
            inputStream.readBytes().size
        }
        val probe = Engine.ffprobe(listOf("-version")).start().inputStream.bufferedReader().readLine()
        check(ffmpeg > 1_000 && probe.startsWith("ffprobe"))
        // Needs parts of Java that a packaged app could be missing.
        val window = javax.swing.JFrame().apply { setSize(200, 100); addNotify() }
        SystemControls.open(window).run { show(com.wshuai.liyue.media.NowPlaying("Self test", "", false, 1_000, 0)); close() }
        "OK media controls · yt-dlp ${Engine.version()} · ffmpeg made $ffmpeg bytes of mp3 · $probe"
    } catch (e: Throwable) {
        "FAILED $e"
    }
    report.writeText(text + "\n")
}

fun main() {
    System.getenv("LIYUE_SELF_TEST")?.let { I18n.init(App.instance); selfTest(java.io.File(it)); kotlin.system.exitProcess(0) }
    System.setProperty("apple.awt.application.name", "Liyue")
    System.setProperty("apple.awt.application.appearance", "NSAppearanceNameDarkAqua")
    val app = App.instance
    // Two copies would overwrite each other's settings. The system drops the lock if the app crashes.
    val lock = RandomAccessFile(java.io.File(app.filesDir, "lock"), "rw").channel.tryLock()
    if (lock == null) {
        javax.swing.JOptionPane.showMessageDialog(null, tr("里乐已经打开了。", "Liyue is already running."))
        return
    }
    application {
        val models = remember { Models().also { PlaylistStore.load(app); PlayerConnection.restore(app) } }
        val state = rememberWindowState(width = 1180.dp, height = 780.dp, position = WindowPosition(Alignment.Center))
        // Only the title: the state itself changes four times a second while music plays.
        val playing by remember { PlayerConnection.state.map { s -> s.current?.title?.takeIf { s.isPlaying } }.distinctUntilChanged() }.collectAsState(null)
        Window(
            onCloseRequest = {
                SystemControls.close()
                PlayerConnection.shutdown()
                DownloadQueue.items.value.filterNot { it.finished }.forEach { Downloader.kill(it.jobId) }
                SharedPreferences.flush()
                exitApplication()
            },
            state = state, icon = painterResource("icon.png"), onKeyEvent = ::shortcut,
            title = playing ?: tr("里乐", "Liyue"),
        ) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(960, 600); SystemControls.start(window) }
            LiyueWindow(models)
        }
    }
    kotlin.system.exitProcess(0)
}
