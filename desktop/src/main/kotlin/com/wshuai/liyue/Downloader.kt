package com.wshuai.liyue

import android.content.Context
import android.net.Uri
import com.mpatric.mp3agic.Mp3File
import com.wshuai.liyue.player.LocalLibrary
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

data class SaveResult(val uri: Uri, val existed: Boolean)

/** Downloads one track with yt-dlp, as what its quality says: the original sound, an MP3 or an MP4 video. */
object Downloader {
    private val session = System.currentTimeMillis().toString(36)
    private const val SAME_LENGTH_SEC = 15
    private fun processId(jobId: Long) = "job-$jobId"

    /** Ends the yt-dlp process of a job, if it is running. */
    internal fun kill(jobId: Long) { YtDlp.cancel(processId(jobId)) }

    /** Removes work files of an earlier run that was killed. Blocking. */
    internal fun clearLeftovers(ctx: Context) {
        File(ctx.cacheDir, "dl").listFiles().orEmpty().filterNot { it.name.startsWith("$session-") }.forEach { it.deleteRecursively() }
    }

    fun download(
        ctx: Context, track: Track, quality: String, subfolder: String?, jobId: Long,
        cancelled: () -> Boolean = { false }, onProgress: (Float, String) -> Unit,
    ): SaveResult {
        val tmp = File(ctx.cacheDir, "dl/$session-$jobId").apply { deleteRecursively(); mkdirs() }
        try {
            if (track.source == Source.ARCHIVE) return saveOpenFile(ctx, track, tmp, cancelled, onProgress)
            val height = videoHeight(quality)
            val kind = fileKind(quality)
            val name = safeFileName(track.fileName)
            val names = savedNames(name, quality)
            (names.firstNotNullOfOrNull { Storage.find(ctx, it, subfolder) } ?: findAnywhere(ctx, names, track.durationSec))?.let { return SaveResult(it, true) }
            val source = track.url ?: "ytsearch1:${track.youtubeQuery}"
            val direct = try {
                fetch(ctx, SecondSource.first(source, track, film = height != null) ?: source.also(SecondSource::rest), height, quality, tmp, jobId, cancelled, onProgress)
            } catch (e: java.io.IOException) {
                if (!SecondSource.refused(e) || cancelled()) throw e
                onProgress(-1f, tr("YouTube 不放行，换个来源…", "YouTube refused, trying another source…"))
                val other = runCatching { SecondSource.after(source, track, film = height != null) }.getOrNull() ?: throw e
                fetch(ctx, other, height, quality, tmp, jobId, cancelled, onProgress)
            }
            // A song that its site only has as MP3 is not turned into something else.
            var file = (listOf(kind) + listOf("mp3").filter { direct && kind == "m4a" }).firstNotNullOfOrNull { k -> tmp.listFiles()?.firstOrNull { it.extension.equals(k, true) } }
                ?: error(tr("没有生成 ${kind.uppercase()} 文件", "No ${kind.uppercase()} file was produced"))
            if (kind == "m4a" && evenOut(ctx) && !direct) {
                onProgress(-1f, tr("统一响度…", "Evening out the loudness…"))
                file = change(file, "even.m4a", ::loudnessArguments)
            }
            tagsFor(track)?.let { t ->
                file = if (file.extension == "mp3") writeTags(file, t)
                else change(file, "tagged.${file.extension}") { from, to -> tagArguments(from, to, t.title, t.artist, t.album, t.comment) }
            }
            if (cancelled()) throw CancellationException()
            return SaveResult(Storage.save(ctx, file, "$name.${file.extension.lowercase()}", subfolder), false)
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** The finished file is in [tmp] afterwards. True when it came without yt-dlp, with its loudness already evened out. */
    private fun fetch(
        ctx: Context, source: String, height: Int?, quality: String, tmp: File, jobId: Long,
        cancelled: () -> Boolean, onProgress: (Float, String) -> Unit,
    ): Boolean {
        if (DirectDownload.song(source, quality, evenOut(ctx), tmp, cancelled, onProgress, ::runFfmpeg) != null) return true
        if (isNamed(source)) throw java.io.IOException(tr("没有可播放的音频", "No playable audio"))
        kotlinx.coroutines.runBlocking { App.instance.ready.await() }
        withCoverIfPossible(tmp) { run(ctx, source, height, quality, it, tmp, jobId, cancelled, onProgress) }
        return false
    }

    private fun run(
        ctx: Context, source: String, height: Int?, quality: String, cover: Boolean, tmp: File, jobId: Long,
        cancelled: () -> Boolean, onProgress: (Float, String) -> Unit,
    ) {
        val request = engineRequest(source).addOption("--add-metadata")
            .addOption("--no-playlist").addOption("--no-mtime").addOption("--no-warnings")
            .addOption("--socket-timeout", "20").addOption("--retries", "3").addOption("--concurrent-fragments", "4")
            .addOption("-o", "${tmp.absolutePath}/audio.%(ext)s")
        if (cover) request.addOption("--embed-thumbnail").addOption("--convert-thumbnails", "jpg")
        if (height != null) request.addOption("-f", videoFormat(height)).addOption("--merge-output-format", "mp4").addOption("--remux-video", "mp4")
        else if (fileKind(quality) == "m4a") request.addOption("-f", soundFormat(quality)).addOption("-x").addOption("--audio-format", "m4a")
        else {
            request.addOption("-f", "bestaudio/best[height<=480]/best").addOption("-x").addOption("--audio-format", "mp3").addOption("--audio-quality", "${quality}K")
            if (evenOut(ctx)) request.addOption("--postprocessor-args", MP3_LOUDNESS)
        }
        if (cancelled()) throw CancellationException()
        onProgress(-1f, if (source.startsWith("ytsearch")) tr("正在找音源…", "Finding a source…") else tr("开始…", "Starting…"))
        YtDlp.run(request, processId(jobId)) { progress, line ->
            when {
                cancelled() -> kill(jobId)
                "[ExtractAudio]" in line -> onProgress(-1f, if (fileKind(quality) == "mp3") tr("转成 MP3…", "Converting to MP3…") else tr("整理音频…", "Packing the sound…"))
                "[Merger]" in line -> onProgress(-1f, tr("合并画面和声音…", "Joining picture and sound…"))
                "[EmbedThumbnail]" in line -> onProgress(-1f, tr("写入封面…", "Adding cover…"))
                progress > 0f -> onProgress(progress.coerceAtMost(99f), tr("下载中 ${progress.toInt()}%", "Downloading ${progress.toInt()}%"))
            }
        }
    }

    private fun evenOut(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("normalize", false)

    /** What FFmpeg makes of [file], next to it; [file] itself when that does not work out. */
    private fun change(file: File, name: String, arguments: (String, String) -> List<String>): File {
        val out = File(file.parentFile, name)
        return if (runFfmpeg(arguments(file.path, out.path)) && out.length() > file.length() / 3) out else file
    }

    private fun runFfmpeg(arguments: List<String>): Boolean {
        val p = Engine.ffmpeg(arguments).redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        return (p.waitFor() == 0).also { if (!it) android.util.Log.w("Ffmpeg", said.takeLast(400)) }
    }

    /** The same file in any folder of the library; a different length means a different recording. */
    private fun findAnywhere(ctx: Context, names: List<String>, durationSec: Int?): Uri? =
        LocalLibrary.scan(ctx).firstOrNull {
            val seconds = (it.durationMs / 1000).toInt()
            it.file.name in names &&
                (durationSec == null || seconds <= 0 || abs(seconds - durationSec) <= SAME_LENGTH_SEC)
        }?.uri

    /** Deletes a file this app has just saved. Blocking. */
    @Suppress("UNUSED_PARAMETER")
    internal fun discard(ctx: Context, uri: Uri) { uri.path?.let { File(it).delete() } }

    private fun saveOpenFile(
        ctx: Context, track: Track, tmp: File, cancelled: () -> Boolean, progress: (Float, String) -> Unit,
    ): SaveResult {
        val link = requireNotNull(track.url)
        val display = safeFileName(track.title, 48) + "-" + link.hashCode().toUInt().toString(16) + ".mp3"
        Storage.find(ctx, display, "Open")?.let { return SaveResult(it, true) }
        val file = File(tmp, "open.mp3")
        DiscoveryLinks.audio(link, false).use { r ->
            file.outputStream().use { out ->
                copyOpenAudio(requireNotNull(r.body).byteStream(), out, track.expectedBytes, r.header("Content-Length")?.toLong(), cancelled, progress)
            }
        }
        check(Mp3File(file.path).frameCount > 0) { tr("音频格式无效", "Invalid audio format") }
        if (cancelled()) throw CancellationException()
        return SaveResult(Storage.save(ctx, file, display, "Open"), false)
    }
}
