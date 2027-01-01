package com.wshuai.liyue.ui

import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.isStreamId
import com.wshuai.liyue.player.streamPage
import com.wshuai.liyue.player.streamThumbnail
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface as SkiaSurface

/** Short messages at the bottom of the window. */
object Notices {
    val current = MutableStateFlow<Pair<Long, String>?>(null)
    fun show(text: String) { current.value = System.nanoTime() to text }
}

/** Cover pictures, from a web address or from inside a music file. */
internal object Covers {
    /** Pictures are kept in the two sizes they are drawn in, up to a fixed amount of memory. */
    private val memory = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        private var bytes = 0L
        override fun put(key: String, value: ImageBitmap): ImageBitmap? {
            bytes += size(value)
            val old = super.put(key, value)?.also { bytes -= size(it) }
            val eldest = entries.iterator()
            while (bytes > MAX_MEMORY && eldest.hasNext()) { val e = eldest.next(); if (e.key == key) break; bytes -= size(e.value); eldest.remove() }
            return old
        }
        private fun size(p: ImageBitmap) = p.width * p.height * 4L
    }
    private val missing = LruCache<String, Boolean>(2_000)
    private val slots = Semaphore(6)
    private val http = com.wshuai.liyue.Http.base.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private const val MAX_BYTES = 6_000_000L
    private const val MAX_MEMORY = 24_000_000L
    /** Side in pixels for a picture drawn [pixels] wide: list rows share one size, everything else the other. */
    private fun side(pixels: Int) = if (pixels <= 128) 128 else 320

    fun ready(key: String, pixels: Int): ImageBitmap? = synchronized(memory) { memory["${side(pixels)} $key"] }

    /** [key] is an https address or the media id of a song. */
    suspend fun load(key: String, pixels: Int): ImageBitmap? = ready(key, pixels) ?: if (missing.get(key) == true) null else withContext(Dispatchers.IO) {
        slots.withPermit {
            val picture = try {
                val bytes = if (key.startsWith("https://")) fetch(key)
                    else LocalLibrary.fileOf(key.toLongOrNull() ?: -1)?.let(LocalLibrary::cover)
                bytes?.let { shrink(it, side(pixels)) }
            } catch (e: IOException) {
                return@withContext null   // no connection: try again next time
            } catch (e: Exception) {
                null
            }
            if (picture == null) missing.put(key, true) else synchronized(memory) { memory["${side(pixels)} $key"] = picture }
            picture
        }
    }

    /** Blocking. */
    internal fun fetch(url: String): ByteArray? = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
        val source = r.body?.source()
        if (!r.isSuccessful || source == null || source.request(MAX_BYTES + 1)) null else source.readByteArray()
    }

    /** The middle square, no larger than it is drawn. */
    private fun shrink(bytes: ByteArray, most: Int): ImageBitmap {
        val image = SkiaImage.makeFromEncoded(bytes)
        val side = minOf(image.width, image.height).toFloat()
        val size = side.toInt().coerceIn(1, most)
        val x = (image.width - side) / 2
        val y = (image.height - side) / 2
        val surface = SkiaSurface.makeRasterN32Premul(size, size)
        surface.canvas.drawImageRect(image, Rect.makeXYWH(x, y, side, side), Rect.makeWH(size.toFloat(), size.toFloat()), SamplingMode.MITCHELL, Paint(), true)
        // The decoded original can be many times larger; it must not wait for the garbage collector.
        return surface.makeImageSnapshot().toComposeImageBitmap().also { surface.close(); image.close() }
    }
}

/** Pictures of pages whose address does not give them away, as the search found them. */
private val pagePictures = LruCache<String, String>(500)
internal fun rememberPicture(page: String, picture: String?) { picture?.let { pagePictures.put(page, secure(it)) } }
internal fun secure(address: String) = if (address.startsWith("http://")) "https://" + address.removePrefix("http://") else address

/** What [Cover] shows for a queue entry or a library song. */
internal fun coverKey(mediaId: String): String? =
    if (!isStreamId(mediaId)) mediaId else streamPage(mediaId).let { streamThumbnail(it) ?: pagePictures.get(it) }

@Composable
internal fun Cover(key: String?, size: Dp, modifier: Modifier = Modifier, corner: Dp = 8.dp) {
    val pixels = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val picture by produceState(key?.let { Covers.ready(it, pixels) }, key) { value = key?.let { Covers.load(it, pixels) } }
    Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(Color(0xFF282A33)), Alignment.Center) {
        val p = picture
        if (p != null) Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.MusicNote, null, Modifier.size(size * 0.42f), tint = Muted)
    }
}

/** One song in a list: click plays it, [actions] sit on the right, [menu] fills the right-click menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongRow(
    title: String, subtitle: String, cover: String?, length: String, playing: Boolean, onPlay: () -> Unit,
    selected: Boolean = false, leading: (@Composable () -> Unit)? = null, menu: List<Pair<String, () -> Unit>> = emptyList(),
    actions: @Composable RowScope.(hovered: Boolean) -> Unit = {},
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val row = @Composable {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else if (hovered) Raised else Color.Transparent)
                .hoverable(source).clickable(onClick = onPlay).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Box(contentAlignment = Alignment.Center) {
                Cover(cover, 42.dp)
                if (hovered || playing) Box(Modifier.size(42.dp).background(Color(0x99000000), RoundedCornerShape(8.dp)), Alignment.Center) {
                    Icon(if (playing && !hovered) Icons.Filled.GraphicEq else Icons.Filled.PlayArrow, null, tint = if (playing) MaterialTheme.colorScheme.primary else Color.White)
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
                    color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                if (subtitle.isNotBlank()) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            actions(hovered)
            Text(length, Modifier.padding(start = 8.dp).widthIn(min = 40.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
    if (menu.isEmpty()) row() else androidx.compose.foundation.ContextMenuArea({ menu.map { (text, act) -> androidx.compose.foundation.ContextMenuItem(text, act) } }) { row() }
}

/** A list with the scrollbar a mouse user expects. */
/**
 * A list with a scroll bar. What decides its rows has to be read before, not in [content]: a list that reads a state by
 * itself can miss a change that comes right after it has appeared, and then leaves rows out.
 */
@Composable
internal fun ScrollList(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, contentPadding = PaddingValues(bottom = 24.dp), content = content)
        VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            style = defaultScrollbarStyle().copy(unhoverColor = Color(0x33FFFFFF), hoverColor = Color(0x80FFFFFF)))
    }
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(start = 10.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
        trailing()
    }

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { Text(text, color = Muted, style = MaterialTheme.typography.bodyMedium) }

@Composable
internal fun Act(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, tint: Color = Muted, onClick: () -> Unit) {
    @OptIn(ExperimentalFoundationApi::class)
    androidx.compose.foundation.TooltipArea({
        Surface(color = Color(0xFF3A3C46), shape = RoundedCornerShape(6.dp)) { Text(label, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall) }
    }) {
        IconButton(onClick, Modifier.size(34.dp), enabled) { Icon(icon, label, Modifier.size(20.dp), tint = if (enabled) tint else tint.copy(alpha = 0.35f)) }
    }
}
