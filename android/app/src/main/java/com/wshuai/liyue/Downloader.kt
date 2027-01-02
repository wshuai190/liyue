package com.wshuai.liyue

import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.mpatric.mp3agic.Mp3File
import kotlin.concurrent.read
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

data class SaveResult(val uri: Uri, val existed: Boolean)

/** Downloads one track with yt-dlp, as what its quality says: the original sound, an MP3 or an MP4 video. */
object Downloader {
    // Work folders carry this process's start time, so that leftovers of a killed one are told apart.
    private val session = System.currentTimeMillis().toString(36)
    private const val SAME_LENGTH_SEC = 15

    fun processId(jobId: Long) = "job-$jobId"

    /** Ends the yt-dlp process of a job, if it is running. Blocking. */
    internal fun kill(jobId: Long) {
        YtDlp.cancel(processId(jobId))
    }

    /** Removes work files of an earlier process that was killed. Blocking. */
    internal fun clearLeftovers(ctx: Context) {
        File(ctx.cacheDir, "dl").listFiles().orEmpty()
            .filterNot { it.name.startsWith("$session-") }.forEach { it.deleteRecursively() }
    }

    /**
     * Blocking – call from a background thread. [cancelled] is asked before the file is saved;
     * the caller has to [discard] the result if the job was cancelled after that.
     */
    fun download(
        ctx: Context,
        track: Track,
        quality: String,
        subfolder: String?,
        jobId: Long,
        cancelled: () -> Boolean = { false },
        onProgress: (Float, String) -> Unit,
    ): SaveResult {
        if (track.source == Source.ARCHIVE) return saveOpenFile(ctx, track, cancelled, onProgress)
        val name = safeFileName(track.fileName)
        val height = videoHeight(quality)
        val kind = fileKind(quality)
        val names = savedNames(name, quality)
        (names.firstNotNullOfOrNull { Storage.find(ctx, it, subfolder) }
            ?: if (height == null) names.firstNotNullOfOrNull { findAnywhere(ctx, it, track.durationSec) } else null)
            ?.let { return SaveResult(it, true) }

        val tmp = File(ctx.cacheDir, "dl/$session-$jobId").apply { deleteRecursively(); mkdirs() }
        try {
            val wanted = track.url ?: "ytsearch1:${track.youtubeQuery}"
            // Optional: bring every download to the same loudness, so sources stop differing in volume.
            val evenOut = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("normalize", false)
            var direct = false
            fun run(source: String, cover: Boolean) {
                val req = engineRequest(source)
                    .apply {
                        if (height != null) {
                            addOption("-f", videoFormat(height)).addOption("--merge-output-format", "mp4").addOption("--remux-video", "mp4")
                            return@apply
                        }
                        if (kind == "m4a") {
                            addOption("-f", soundFormat(quality)).addOption("-x").addOption("--audio-format", "m4a")
                            return@apply
                        }
                        // YouTube and Bilibili both serve sound on its own. Only if a page has no such
                        // stream is a video fetched, and then a small one.
                        addOption("-f", "bestaudio/best[height<=480]/best").addOption("-x").addOption("--audio-format", "mp3")
                            .addOption("--audio-quality", "${quality.ifBlank { DEFAULT_QUALITY }}K")
                        if (evenOut) addOption("--postprocessor-args", MP3_LOUDNESS)
                    }
                    .apply { if (cover) addOption("--embed-thumbnail").addOption("--convert-thumbnails", "jpg") }
                    .addOption("--add-metadata")
                    .addOption("--no-playlist")
                    .addOption("--no-mtime")
                    .addOption("--no-warnings")
                    // A stalled connection fails soon; the queue then waits and tries again.
                    .addOption("--socket-timeout", "20")
                    .addOption("--retries", "3")
                    .addOption("--concurrent-fragments", "4")
                    .addOption("-o", "${tmp.absolutePath}/audio.%(ext)s")

                if (cancelled()) throw CancellationException()
                onProgress(-1f, if (track.url == null) tr("正在找音源…", "Finding a source…") else tr("开始…", "Starting…"))
                engineInUse.read { YtDlp.run(req, processId(jobId)) { progress, line ->
                    when {
                        // Cancelled just before the process existed.
                        cancelled() -> kill(jobId)
                        line.contains("[ExtractAudio]") -> onProgress(-1f, if (kind == "mp3") tr("转成 MP3…", "Converting to MP3…") else tr("整理音频…", "Packing the sound…"))
                        line.contains("[Merger]") -> onProgress(-1f, tr("合并画面和声音…", "Joining picture and sound…"))
                        line.contains("[EmbedThumbnail]") -> onProgress(-1f, tr("写入封面…", "Adding cover…"))
                        line.contains("[Metadata]") -> onProgress(-1f, tr("写入标签…", "Writing tags…"))
                        line.startsWith("[download]") && progress > 0f ->
                            onProgress(progress.coerceAtMost(99f), tr("下载中 ${progress.toInt()}%", "Downloading ${progress.toInt()}%"))
                    }
                } }
            }
            fun fetch(source: String) {
                if (DirectDownload.song(source, quality, evenOut, tmp, cancelled, onProgress) { FfmpegTool.run(ctx, it) } != null) { direct = true; return }
                if (isNamed(source)) throw java.io.IOException(tr("没有可播放的音频", "No playable audio"))
                kotlinx.coroutines.runBlocking { App.instance.ready.await() }
                withCoverIfPossible(tmp) { run(source, it) }
            }
            try {
                fetch(SecondSource.first(wanted, track, film = height != null) ?: wanted.also(SecondSource::rest))
            } catch (e: YtDlp.Cancelled) {
                throw e
            } catch (e: Exception) {
                if (!SecondSource.refused(e) || cancelled()) throw e
                onProgress(-1f, tr("YouTube 不放行，换个来源…", "YouTube refused, trying another source…"))
                fetch(runCatching { SecondSource.after(wanted, track, film = height != null) }.getOrNull() ?: throw e)
            }

            // A song that its site only has as MP3 is not turned into something else.
            var file = (listOf(kind) + listOf("mp3").filter { direct && kind == "m4a" }).firstNotNullOfOrNull { k -> tmp.listFiles()?.firstOrNull { it.extension.equals(k, true) } }
                ?: error(tr("没有生成 ${kind.uppercase()} 文件", "No ${kind.uppercase()} file was produced"))
            if (kind == "m4a" && evenOut && !direct) {
                onProgress(-1f, tr("统一响度…", "Evening out the loudness…"))
                file = FfmpegTool.change(ctx, file, "even.m4a", ::loudnessArguments)
            }
            // A video keeps the page's title, which the gallery shows.
            if (height == null) tagsFor(track)?.let { file = if (file.extension == "m4a") FfmpegTool.tag(ctx, file, it) else writeTags(file, it) }

            onProgress(-1f, tr("保存中…", "Saving…"))
            if (cancelled()) throw CancellationException()
            return SaveResult(Storage.save(ctx, file, "$name.${file.extension.lowercase()}", subfolder), false)
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * The same file in any folder of the app's music directory. A different length means a
     * different recording that happens to have the same name.
     */
    private fun findAnywhere(ctx: Context, displayName: String, durationSec: Int?): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            val music = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val root = File(music, Storage.ROOT)
            val folders = listOf(root) + root.listFiles().orEmpty().filter { it.isDirectory }
            return folders.map { File(it, displayName) }.firstOrNull { it.isFile }?.let { Uri.fromFile(it) }
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        ctx.contentResolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DURATION),
            "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
            arrayOf(displayName, "${Environment.DIRECTORY_MUSIC}/${Storage.ROOT}/%"),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val seconds = (c.getLong(1) / 1000).toInt()
                if (durationSec == null || seconds <= 0 || abs(seconds - durationSec) <= SAME_LENGTH_SEC)
                    return ContentUris.withAppendedId(collection, c.getLong(0))
            }
        }
        return null
    }

    /** Deletes a file this app has just saved. Blocking. */
    internal fun discard(ctx: Context, uri: Uri) {
        runCatching {
            if (uri.scheme == "file") {
                val path = uri.path ?: return
                File(path).delete()
                MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)
            } else ctx.contentResolver.delete(uri, null, null)
        }
    }

    private fun saveOpenFile(
        ctx: Context, track: Track, cancelled: () -> Boolean, progress: (Float, String) -> Unit,
    ): SaveResult {
        val link = requireNotNull(track.url)
        val display = safeFileName(track.title, 48) + "-" + link.hashCode().toUInt().toString(16) + ".mp3"
        Storage.find(ctx, display, "Open")?.let { return SaveResult(it, true) }
        val tmp = File.createTempFile("open-", ".mp3", ctx.cacheDir)
        try {
            DiscoveryLinks.audio(link, false).use { r ->
                val input = requireNotNull(r.body).byteStream()
                tmp.outputStream().use { out ->
                    copyOpenAudio(input, out, track.expectedBytes, r.header("Content-Length")?.toLong(), cancelled, progress)
                }
            }
            check(Mp3File(tmp.path).frameCount > 0) { tr("音频格式无效", "Invalid audio format") }
            if (cancelled()) throw CancellationException()
            return SaveResult(Storage.save(ctx, tmp, display, "Open"), false)
        } finally {
            tmp.delete()
        }
    }
}
