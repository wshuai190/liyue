package com.wshuai.liyue.player

import android.content.Context
import com.wshuai.liyue.App
import com.wshuai.liyue.Engine
import com.wshuai.liyue.SecondSource
import com.wshuai.liyue.tr
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.LineUnavailableException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow

internal const val SAMPLE_RATE = 44_100
private const val FRAME = 4   // 16-bit stereo

// ---------------------------------------------------------------------- equalizer

/** Ten peaking filters in a row, for interleaved 16-bit stereo. Gains may change while it runs. */
internal class EqualizerFilter(private val rate: Int = SAMPLE_RATE) {
    private class Band(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        // Two samples of history for each channel.
        val s1 = DoubleArray(2)
        val s2 = DoubleArray(2)
    }

    private var gains: List<Float> = emptyList()
    private var bands: List<Band> = emptyList()
    private var preamp = 1.0

    private fun tune(next: List<Float>) {
        gains = next
        bands = next.zip(FREQUENCIES).filter { abs(it.first) > 0.05f }.map { (db, hz) ->
            val a = 10.0.pow(db / 40.0)
            val w = 2 * PI * hz / rate
            val alpha = sin(w) / (2 * 1.1)
            val a0 = 1 + alpha / a
            Band((1 + alpha * a) / a0, -2 * cos(w) / a0, (1 - alpha * a) / a0, -2 * cos(w) / a0, (1 - alpha / a) / a0)
        }
        // Room for the largest boost, so that loud music does not clip.
        preamp = 10.0.pow(-(next.maxOrNull() ?: 0f).coerceAtLeast(0f) / 20.0)
    }

    /** Applies [wanted] gains (dB) and [volume] to [length] bytes of [pcm] in place. */
    fun process(pcm: ByteArray, length: Int, wanted: List<Float>, volume: Float) {
        if (wanted != gains) tune(wanted)
        if (bands.isEmpty() && volume >= 1f) return
        val scale = preamp * volume
        for (i in 0 until length - 1 step 2) {
            val channel = (i shr 1) and 1
            var x = ((pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)).toDouble()
            for (b in bands) {
                val y = b.b0 * x + b.s1[channel]
                b.s1[channel] = b.b1 * x - b.a1 * y + b.s2[channel]
                b.s2[channel] = b.b2 * x - b.a2 * y
                x = y
            }
            val out = (x * scale).toInt().coerceIn(-32768, 32767)
            pcm[i] = out.toByte()
            pcm[i + 1] = (out shr 8).toByte()
        }
    }

    companion object { val FREQUENCIES = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000) }
}

/** The equalizer's settings, kept between runs. */
internal object Equalizer {
    enum class Preset(private val zh: String, private val en: String, val gains: List<Float>) {
        FLAT("关闭", "Off", List(10) { 0f }),
        BASS("重低音", "Bass boost", listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)),
        VOCAL("人声", "Vocal", listOf(-2f, -2f, -1f, 1f, 3f, 4f, 3f, 2f, 0f, -1f)),
        POP("流行", "Pop", listOf(-1f, 1f, 3f, 3f, 1f, -1f, -1f, 0f, 1f, 2f)),
        ROCK("摇滚", "Rock", listOf(5f, 4f, 2f, 0f, -1f, -1f, 1f, 3f, 4f, 4f)),
        CLASSICAL("古典", "Classical", listOf(3f, 2f, 1f, 0f, 0f, 0f, -1f, -1f, 2f, 3f)),
        TREBLE("高音", "Treble boost", listOf(0f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 6f));
        val label get() = tr(zh, en)
    }

    val gains = MutableStateFlow(Preset.FLAT.gains)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("audio_effects", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val saved = prefs(ctx).getString("gains", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }
        if (saved?.size == EqualizerFilter.FREQUENCIES.size) gains.value = saved
    }

    fun set(ctx: Context, next: List<Float>) {
        gains.value = next.map { it.coerceIn(-12f, 12f) }
        prefs(ctx).edit().putString("gains", gains.value.joinToString(",")).apply()
    }
}

// ---------------------------------------------------------------------- output

/** Where decoded sound goes. */
internal interface Output {
    fun write(pcm: ByteArray, length: Int)
    /** Frames really heard so far. */
    val played: Long
    fun pause()
    fun resume()
    fun drain()
    fun close()
}

private class Speakers : Output {
    private val line = AudioFormat(SAMPLE_RATE.toFloat(), 16, 2, true, false).let { f ->
        AudioSystem.getSourceDataLine(f).apply { open(f, SAMPLE_RATE * FRAME / 4); start() }
    }
    override fun write(pcm: ByteArray, length: Int) { line.write(pcm, 0, length) }
    override val played get() = line.longFramePosition
    override fun pause() = line.stop()
    override fun resume() = line.start()
    override fun drain() = line.drain()
    override fun close() { line.stop(); line.flush(); line.close() }
}

/** Takes as long as real playback without a sound device; for automated tests (`-Dliyue.silent=true`). */
private class Silence : Output {
    private val frames = AtomicLong()
    private var due = 0L
    override fun write(pcm: ByteArray, length: Int) {
        // Against a clock: single sleeps run late, and the delays would add up.
        due = maxOf(due, System.nanoTime() - 100_000_000) + length * 1_000_000_000L / (SAMPLE_RATE * FRAME)
        Thread.sleep(((due - System.nanoTime()) / 1_000_000).coerceAtLeast(0))
        frames.addAndGet((length / FRAME).toLong())
    }
    override val played get() = frames.get()
    override fun pause() = Unit
    override fun resume() = Unit
    override fun drain() = Unit
    override fun close() = Unit
}

// ---------------------------------------------------------------------- one playing song

/**
 * Plays one song from [startMs]: finds its address, lets FFmpeg decode it and sends the sound to
 * the speakers, all on its own thread. Use it once; seeking and changing the speed start a new one.
 */
internal class Sound(
    private val mediaId: String, private val title: String, private val artist: String, private val startMs: Long, private val speed: Float,
    @Volatile var volume: Float, @Volatile private var paused: Boolean, private val events: Events,
) {
    /** Called on the playing thread. */
    interface Events {
        fun started(sound: Sound)
        fun ended(sound: Sound)
        fun failed(sound: Sound, error: Exception)
    }

    @Volatile private var closed = false
    @Volatile private var decoder: Process? = null
    @Volatile private var output: Output? = null
    /** Length of the song as FFmpeg reports it; 0 until known. */
    @Volatile var durationMs = 0L
        private set
    /** Where in the song the current decoder began. */
    @Volatile private var base = startMs
    @Volatile private var baseFrames = 0L
    private val seconds get() = pageSeconds.get(streamPage(mediaId))
    private val gate = Object()

    val positionMs: Long get() {
        val frames = (output?.played ?: 0L) - baseFrames
        return base + (frames.coerceAtLeast(0) * 1000 * speed / SAMPLE_RATE).toLong()
    }

    private val thread = Thread({ run() }, "sound").apply { isDaemon = true }
    fun start() = thread.start()

    fun hold(on: Boolean) {
        synchronized(gate) { paused = on; gate.notifyAll() }
        output?.let { if (on) it.pause() else it.resume() }
    }

    fun close() {
        synchronized(gate) { closed = true; gate.notifyAll() }
        decoder?.destroyForcibly()
        // Ends a write that is waiting for a paused line.
        output?.close()
        thread.interrupt()
    }

    private fun run() {
        try {
            val out = if (System.getProperty("liyue.silent") == "true") Silence() else try {
                Speakers()
            } catch (e: Exception) {
                if (e is LineUnavailableException || e is IllegalArgumentException) throw NoSpeakers()
                throw e
            }
            output = out
            try {
                if (paused) out.pause()
                var attempt = 0
                while (!closed) {
                    val from = if (attempt == 0) startMs else positionMs
                    try {
                        play(out, from)
                        break
                    } catch (e: IOException) {
                        // Stream addresses are refused now and then; a fresh one usually works.
                        if (closed || !isStreamId(mediaId) || SecondSource.refused(e) || ++attempt >= 3) throw e
                        android.util.Log.w("Sound", "Attempt $attempt failed: ${e.message?.replace(Regex("https?://\\S+"), "…")}")
                        streamPage(mediaId).let { StreamResolver.invalidate(SecondSource.known(it) ?: it) }
                    }
                }
                if (!closed) { out.drain(); events.ended(this) }
            } finally {
                out.close()
            }
        } catch (e: Exception) {
            if (!closed) events.failed(this, e)
        } finally {
            decoder?.destroyForcibly()
        }
    }

    /** The address of a page, or of the same song elsewhere when YouTube turns this network away. */
    private fun resolve(page: String): StreamAddress {
        SecondSource.known(page)?.let { return StreamResolver.resolve(it) }
        return try {
            StreamResolver.resolve(page)
        } catch (e: IOException) {
            if (!SecondSource.refused(e)) throw e
            val other = runCatching { SecondSource.find(page, title, artist, seconds) }.getOrNull() ?: throw e
            android.util.Log.i("Sound", "YouTube refused; playing $other instead")
            com.wshuai.liyue.ui.Notices.show(tr("YouTube 暂时不放行，已改放哔哩哔哩的同一首", "YouTube refused; playing the same song from Bilibili"))
            StreamResolver.resolve(other)
        }
    }

    private fun play(out: Output, from: Long) {
        val eq = EqualizerFilter()
        val page = if (isStreamId(mediaId)) streamPage(mediaId) else null
        val cached = page?.let { StreamCache.get(App.instance, it) }
        var part: File? = null
        val arguments = mutableListOf("-v", "info", "-nostats")
        if (page != null && cached == null) {
            val address = resolve(page)
            if (closed) return
            arguments += listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5", "-rw_timeout", "20000000")
            address.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { arguments += listOf("-user_agent", it.value) }
            val rest = address.headers.filterKeys { !it.equals("User-Agent", true) && !it.equals("Accept-Encoding", true) }
            if (rest.isNotEmpty()) arguments += listOf("-headers", rest.entries.joinToString("") { "${it.key}: ${it.value}\r\n" })
            if (from > 0) arguments += listOf("-ss", "%.3f".format(java.util.Locale.ROOT, from / 1000.0))
            arguments += listOf("-i", address.url)
            // Only a run from the beginning passes the whole song, so only that one can be kept.
            if (from == 0L) part = StreamCache.part(App.instance, page)
        } else {
            val file = cached ?: LocalLibrary.fileOf(mediaId.toLongOrNull() ?: -1)
                ?: LocalLibrary.scan(App.instance).let { LocalLibrary.fileOf(mediaId.toLongOrNull() ?: -1) }
            if (file == null || !file.isFile) throw java.io.FileNotFoundException(mediaId)
            if (from > 0) arguments += listOf("-ss", "%.3f".format(java.util.Locale.ROOT, from / 1000.0))
            arguments += listOf("-i", file.path)
        }
        arguments += listOf("-map", "0:a:0")
        if (speed != 1f) arguments += listOf("-af", "atempo=$speed")
        arguments += listOf("-f", "s16le", "-ac", "2", "-ar", "$SAMPLE_RATE", "pipe:1")
        part?.let { arguments += listOf("-map", "0:a:0", "-c:a", "copy", "-f", "matroska", "-y", it.path) }

        val p = Engine.ffmpeg(arguments).start()
        decoder = p
        try {
            if (closed) return
            val log = StringBuilder()
            val reader = Thread {
                runCatching {
                    p.errorStream.bufferedReader().forEachLine { line ->
                        if (durationMs == 0L) parseDuration(line)?.let { durationMs = it }
                        synchronized(log) { if (log.length < 8_000) log.appendLine(line) }
                    }
                }
            }.apply { isDaemon = true; start() }
            val buffer = ByteArray(SAMPLE_RATE * FRAME / 20 / FRAME * FRAME)
            var written = 0L
            base = from
            baseFrames = out.played
            p.inputStream.use { input ->
                while (true) {
                    synchronized(gate) { while (paused && !closed) gate.wait() }
                    if (closed) return
                    val n = input.readNBytes(buffer, 0, buffer.size) / FRAME * FRAME
                    if (n == 0) break
                    // The ear hears loudness in steps, not straight lines: a square feels even.
                    eq.process(buffer, n, Equalizer.gains.value, volume * volume)
                    out.write(buffer, n)
                    if (written == 0L && !closed) events.started(this)
                    written += n
                }
            }
            val code = p.waitFor()
            reader.join(1_000)
            if (closed) return
            val end = from + (written / FRAME * 1000 * speed / SAMPLE_RATE).toLong()
            val short = page != null && durationMs > 0 && end < durationMs - 10_000
            if (code != 0 || written == 0L && from < durationMs - 1_000 || short)
                throw IOException(synchronized(log) { log.toString() }.trim().lines().takeLast(3).joinToString(" ").ifEmpty { "ffmpeg $code" })
            part?.let { StreamCache.keep(App.instance, page!!, it) }
        } finally {
            p.destroyForcibly()
            part?.delete()
        }
    }

    companion object {
        private val length = Regex("""Duration: (\d+):(\d\d):(\d\d)\.(\d\d)""")
        internal fun parseDuration(line: String): Long? = length.find(line)?.destructured?.let { (h, m, s, c) ->
            ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + c.toLong() * 10
        }
    }
}

/** Lengths of pages as the search gave them. */
internal val pageSeconds = android.util.LruCache<String, Int>(1_000)

internal class NoSpeakers : Exception()

// ---------------------------------------------------------------------- played streams

/** Songs streamed to their end, so that hearing them again needs no network. The least recently played go first. */
internal object StreamCache {
    const val MAX_BYTES = 512L * 1024 * 1024
    private fun dir(ctx: Context) = File(ctx.cacheDir, "stream-audio").apply { mkdirs() }
    private fun name(page: String) = java.security.MessageDigest.getInstance("SHA-256").digest(page.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    fun get(ctx: Context, page: String): File? =
        File(dir(ctx), name(page) + ".mka").takeIf { it.isFile }?.also { it.setLastModified(System.currentTimeMillis()) }

    fun part(ctx: Context, page: String) = File(dir(ctx), name(page) + "-" + System.nanoTime() + ".part")

    @Synchronized
    fun keep(ctx: Context, page: String, part: File) {
        part.renameTo(File(dir(ctx), name(page) + ".mka"))
        var total = 0L
        files(ctx).sortedByDescending { it.lastModified() }.forEach { total += it.length(); if (total > MAX_BYTES) it.delete() }
    }

    private fun files(ctx: Context) = dir(ctx).listFiles().orEmpty().filter { it.extension == "mka" }
    fun used(ctx: Context): Long = files(ctx).sumOf { it.length() }
    fun clear(ctx: Context) = files(ctx).forEach { it.delete() }
    /** Half-written files of a run that was killed. */
    fun clearParts(ctx: Context) = dir(ctx).listFiles().orEmpty().filter { it.extension == "part" }.forEach { it.delete() }
}
