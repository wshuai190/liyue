package com.wshuai.liyue

import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.wshuai.liyue.player.lyricQuery
import com.wshuai.liyue.player.singerOf
import com.wshuai.liyue.player.toSimplified
import com.wshuai.liyue.player.workOf
import com.mpatric.mp3agic.ID3v24Tag
import com.mpatric.mp3agic.Mp3File
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.text.Normalizer
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

data class SaveResult(val uri: Uri, val existed: Boolean)

/** Tags to write into a finished download. Null fields stay as yt-dlp wrote them. */
internal data class CleanTags(val title: String, val artist: String?, val album: String?, val comment: String?)

private val hanChar = Regex("\\p{IsHan}")
// Words that stand where a singer's name usually does: "【新歌】《…》".
private val notASinger = Regex("新歌|首发|首播|歌曲|音乐|频道|循环|热门|推荐|完整|动态|国风|古风|中字|字幕|超清|经典|神曲|上线|发布")
private val keptVariants = setOf("伴奏", "现场")

/**
 * Song, singer and show read from a video title, or null when the title does not clearly name a
 * song and its singer; then the tags are better left alone. A cover is left alone too, because
 * the name in its title is usually the original singer's.
 */
internal fun cleanTagsFor(title: String, artist: String): CleanTags? {
    val variant = versionHint(title)
    if (variant == "翻唱" || variant == "合集") return null
    val (song, singer) = lyricQuery(title, artist)
    // lyricQuery cuts at 60 characters: something that long is a sentence, not a name.
    if (song.length >= 60 || (song.length < 2 && !hanChar.containsMatchIn(song))) return null
    if (singer.isBlank() || singer == song) return null
    if (singerOf(title, artist) == null && notASinger.containsMatchIn(singer)) return null
    // A live or backing version keeps saying so; brackets are ignored when the song is looked up.
    val suffix = if (variant in keptVariants) "（$variant）" else ""
    return CleanTags(
        title = originalSpelling(song, title) + suffix,
        // Chinese names stay in their normalised form so that one singer is one group.
        artist = if (hanChar.containsMatchIn(singer)) singer else originalSpelling(singer, "$artist $title"),
        album = workOf(title),
        comment = title,
    )
}

/** [found] comes from a lower-cased, simplified copy of [source]; returns it as [source] spells it. */
private fun originalSpelling(found: String, source: String): String {
    val text = Normalizer.normalize(source, Normalizer.Form.NFKC)
    val at = toSimplified(text).indexOf(found, ignoreCase = true)
    return if (at < 0) found else text.substring(at, at + found.length)
}

/** The tags a track should get: Spotify's own data, else what its video title clearly says. */
internal fun tagsFor(track: Track): CleanTags? = when (track.source) {
    Source.SPOTIFY -> CleanTags(track.title, track.artist.takeIf { it.isNotBlank() }, track.album, null)
    Source.YOUTUBE -> cleanTagsFor(track.title, track.artist)
    Source.ARCHIVE -> null
}

/** Downloads one track with yt-dlp and converts it to MP3 with ffmpeg. */
object Downloader {
    // Work folders carry this process's start time, so that leftovers of a killed one are told apart.
    private val session = System.currentTimeMillis().toString(36)
    private const val SAME_LENGTH_SEC = 15

    fun processId(jobId: Long) = "job-$jobId"

    /** Ends the yt-dlp process of a job, if it is running. Blocking. */
    internal fun kill(jobId: Long) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId(jobId)) }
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
        val displayName = "$name.mp3"
        (Storage.find(ctx, displayName, subfolder) ?: findAnywhere(ctx, displayName, track.durationSec))
            ?.let { return SaveResult(it, true) }

        val tmp = File(ctx.cacheDir, "dl/$session-$jobId").apply { deleteRecursively(); mkdirs() }
        try {
            val source = track.url ?: "ytsearch1:${track.youtubeQuery}"
            val req = YoutubeDLRequest(source)
                // YouTube and Bilibili both serve sound on its own. Only if a page has no such
                // stream is a video fetched, and then a small one.
                .addOption("-f", "bestaudio/best[height<=480]/best")
                .addOption("-x")
                .addOption("--audio-format", "mp3")
                .addOption("--audio-quality", "${quality.ifBlank { DEFAULT_QUALITY }}K")
                .apply {
                    // Optional: bring every download to the same loudness while it is converted
                    // anyway (EBU R128 target -16 LUFS), so sources stop differing in volume.
                    if (ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("normalize", false))
                        addOption("--postprocessor-args", "ExtractAudio:-af loudnorm=I=-16:TP=-1.5:LRA=11")
                }
                .addOption("--embed-thumbnail")
                .addOption("--convert-thumbnails", "jpg")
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
            YoutubeDL.getInstance().execute(req, processId(jobId)) { progress, _, line ->
                when {
                    // Cancelled just before the process existed.
                    cancelled() -> kill(jobId)
                    line.contains("[ExtractAudio]") -> onProgress(-1f, tr("转成 MP3…", "Converting to MP3…"))
                    line.contains("[EmbedThumbnail]") -> onProgress(-1f, tr("写入封面…", "Adding cover…"))
                    line.contains("[Metadata]") -> onProgress(-1f, tr("写入标签…", "Writing tags…"))
                    line.startsWith("[download]") && progress > 0f ->
                        onProgress(progress.coerceAtMost(99f), tr("下载中 ${progress.toInt()}%", "Downloading ${progress.toInt()}%"))
                }
            }

            var mp3 = tmp.listFiles()?.firstOrNull { it.extension.equals("mp3", true) }
                ?: error(tr("没有生成 MP3 文件", "No MP3 file was produced"))
            tagsFor(track)?.let { mp3 = tag(mp3, it) }

            onProgress(-1f, tr("保存中…", "Saving…"))
            if (cancelled()) throw CancellationException()
            return SaveResult(Storage.save(ctx, mp3, displayName, subfolder), false)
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

    /** A copy of [file] with [tags]; [file] itself when that does not work out, cover included. */
    private fun tag(file: File, tags: CleanTags): File = try {
        val mp3 = Mp3File(file.path)
        val tag = if (mp3.hasId3v2Tag()) mp3.id3v2Tag else ID3v24Tag().also { mp3.id3v2Tag = it }
        val cover = tag.albumImage
        tag.title = tags.title
        tags.artist?.let { tag.artist = it }
        tags.album?.let { tag.album = it }
        tags.comment?.let { tag.comment = it }
        // ID3v1 cannot hold Chinese and would keep the old values.
        if (mp3.hasId3v1Tag()) mp3.removeId3v1Tag()
        val out = File(file.parentFile, "tagged.mp3")
        mp3.save(out.path)
        val saved = Mp3File(out.path)
        val whole = saved.frameCount == mp3.frameCount && (cover == null || cover.contentEquals(saved.id3v2Tag?.albumImage))
        if (whole) out else file
    } catch (e: Exception) {
        file
    }
}
