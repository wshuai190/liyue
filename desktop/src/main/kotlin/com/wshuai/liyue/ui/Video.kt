package com.wshuai.liyue.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.Engine
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.VIDEO_TYPES
import com.wshuai.liyue.player.isStreamId
import com.wshuai.liyue.tr
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo

/** The saved video behind a queue entry, or null when it is only sound. */
internal fun videoOf(mediaId: String): File? =
    if (isStreamId(mediaId)) null else LocalLibrary.fileOf(mediaId.toLongOrNull() ?: -1)?.takeIf { it.extension.lowercase() in VIDEO_TYPES }

private const val WIDTH = 1280
private const val FPS = 30

private class Frame(val atMs: Long, val image: ImageBitmap)

/** The picture of the playing video. The sound sets the pace; the picture follows it. */
@Composable
internal fun VideoView(onClose: () -> Unit) {
    val s by PlayerConnection.state.collectAsState()
    val file = s.current?.let { videoOf(it.mediaId) }
    LaunchedEffect(file) { if (file == null) onClose() }
    var frame by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    // A jump in the song, or a picture that cannot keep up, starts the decoder anew.
    LaunchedEffect(file) {
        if (file == null) return@LaunchedEffect
        // Away from the UI thread, which only has to draw.
        withContext(Dispatchers.Default) {
            var empty = 0
            while (isActive) {
                val shown = show(file, PlayerConnection.positionMs()) { frame = it }
                if (shown == 0 && ++empty >= 3) { failed = true; break } else if (shown > 0) empty = 0
                delay(50)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { PlayerConnection.togglePlay() }, Alignment.Center) {
        frame?.let { Image(it, tr("画面", "Video"), Modifier.fillMaxSize()) }
        if (failed && frame == null) Hint(tr("这个视频的画面放不出来", "This video's picture cannot be shown"))
        Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) { Act(Icons.Filled.Close, tr("关闭画面", "Close video"), tint = Color.White, onClick = onClose) }
    }
}

/** Shows [file] from [fromMs] until it ends or the sound is somewhere else. Returns how many frames were shown. */
private suspend fun show(file: File, fromMs: Long, draw: (ImageBitmap) -> Unit): Int = coroutineScope {
    val size = probe(file) ?: return@coroutineScope 0
    val (width, height) = size
    val frames = Channel<Frame>(6)
    val p = Engine.ffmpeg(listOf("-v", "error", "-ss", "%.3f".format(java.util.Locale.ROOT, fromMs / 1000.0), "-i", file.path, "-map", "0:v:0", "-an", "-sn",
        "-vf", "fps=$FPS,scale=$width:$height", "-pix_fmt", "bgra", "-f", "rawvideo", "pipe:1")).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    val reader = launch(Dispatchers.IO) {
        try {
            val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            var n = 0L
            while (isActive) {
                val bytes = runInterruptible { p.inputStream.readNBytes(width * height * 4) }
                if (bytes.size < width * height * 4) break
                frames.send(Frame(fromMs + n++ * 1000 / FPS, SkiaImage.makeRaster(info, bytes, width * 4).toComposeImageBitmap()))
            }
        } catch (e: java.io.IOException) {
            // The process was ended below.
        } finally {
            frames.close()
        }
    }
    var shown = 0
    try {
        for (f in frames) {
            while (true) {
                val ahead = f.atMs - PlayerConnection.positionMs()
                if (abs(ahead) > 1_500) return@coroutineScope shown.coerceAtLeast(1)
                if (ahead <= 15 || shown == 0) break
                delay(ahead.coerceAtMost(40))
            }
            // Late frames are dropped, so that the picture catches up with the sound.
            if (f.atMs - PlayerConnection.positionMs() > -80 || shown % 8 == 0) draw(f.image)
            shown++
        }
        // After the last frame: wait for the song to be somewhere else instead of starting over and over.
        if (shown > 0) { val end = PlayerConnection.positionMs(); while (PlayerConnection.positionMs() >= end - 500) delay(200) }
        shown
    } finally {
        p.destroyForcibly()
        reader.cancel()
    }
}

/** Picture size to decode to: even numbers, no wider than the window usually is. */
private suspend fun probe(file: File): Pair<Int, Int>? = runInterruptible(Dispatchers.IO) {
    runCatching {
        val p = Engine.ffprobe(listOf("-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height:stream_side_data=rotation", "-of", "json", file.path))
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val stream = org.json.JSONObject(p.inputStream.bufferedReader().readText()).getJSONArray("streams").getJSONObject(0)
        var w = stream.getInt("width")
        var h = stream.getInt("height")
        // Phone videos are stored lying down with a note to turn them, which FFmpeg follows.
        val turn = stream.optJSONArray("side_data_list")?.optJSONObject(0)?.optInt("rotation") ?: 0
        if (abs(turn) % 180 == 90) { val t = w; w = h; h = t }
        fitVideo(w, h)
    }.getOrNull()
}

internal fun fitVideo(w: Int, h: Int): Pair<Int, Int> {
    val scale = minOf(1.0, WIDTH.toDouble() / w, 1080.0 / h)
    fun even(v: Double) = (v / 2).toInt().coerceAtLeast(1) * 2
    return even(w * scale) to even(h * scale)
}
