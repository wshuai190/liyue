package com.wshuai.liyue.player

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.mpatric.mp3agic.ID3v2
import com.mpatric.mp3agic.ID3v24Tag
import com.mpatric.mp3agic.Mp3File
import com.wshuai.liyue.tr
import java.io.File
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The three tags the editor changes. Blank means the file has no such tag. */
data class SongTags(val title: String, val artist: String, val album: String)

sealed interface TagWriteResult {
    data object Saved : TagWriteResult
    /** Android wants the user to allow the change: launch [sender], then write again. */
    data class NeedsPermission(val sender: IntentSender) : TagWriteResult
    data class Failed(val message: String) : TagWriteResult
}

internal const val MAX_TAG_LENGTH = 200
internal val ONLY_MP3: String get() = tr("仅支持 MP3 和 M4A", "Only MP3 and M4A files are supported")

internal enum class TagField(private val zh: String, private val en: String) {
    TITLE("歌名", "Title"), ARTIST("歌手", "Artist"), ALBUM("专辑", "Album");

    val label: String get() = tr(zh, en)
}

internal data class TagSuggestion(val field: TagField, val value: String)

/** One line without control characters or doubled spaces. */
internal fun cleanTag(text: String): String =
    text.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim()

internal fun cleanTags(tags: SongTags) =
    SongTags(cleanTag(tags.title), cleanTag(tags.artist), cleanTag(tags.album))

/** What is wrong with [tags], or null when they can be saved. */
internal fun tagProblem(tags: SongTags): String? {
    val t = cleanTags(tags)
    if (t.title.isEmpty()) return tr("歌名不能为空", "The title can't be empty")
    val long = listOf(TagField.TITLE to t.title, TagField.ARTIST to t.artist, TagField.ALBUM to t.album)
        .firstOrNull { it.second.length > MAX_TAG_LENGTH } ?: return null
    return tr("${long.first.label}最多 $MAX_TAG_LENGTH 个字", "${long.first.label} can have at most $MAX_TAG_LENGTH characters")
}

internal fun isMp3(mime: String?, name: String?): Boolean =
    mime?.lowercase(Locale.ROOT) in setOf("audio/mpeg", "audio/mp3") ||
        name.orEmpty().endsWith(".mp3", ignoreCase = true)

internal fun isM4a(mime: String?, name: String?): Boolean =
    name.orEmpty().endsWith(".m4a", ignoreCase = true) || mime?.lowercase(Locale.ROOT) in setOf("audio/mp4", "audio/m4a", "audio/x-m4a")

/** [found] comes from a lower-cased, simplified search key; returns it as [source] spells it. */
private fun asWritten(found: String, source: String): String {
    val text = Normalizer.normalize(source, Normalizer.Form.NFKC)
    val at = toSimplified(text).indexOf(found, ignoreCase = true)
    return if (at < 0) found else text.substring(at, at + found.length)
}

/** Cleaner values guessed from a messy video title. Values the file already has are left out. */
internal fun tagSuggestions(tags: SongTags): List<TagSuggestion> {
    val (song, _) = lyricQuery(tags.title, tags.artist)
    val singer = singerOf(tags.title, tags.artist)
        ?.let { name -> if (name.all { it.code < 128 }) asWritten(name, "${tags.artist} ${tags.title}") else name }
    val work = workOf(tags.title, tags.album)
    return listOf(
        Triple(TagField.TITLE, asWritten(song, tags.title), tags.title),
        Triple(TagField.ARTIST, singer.orEmpty(), tags.artist),
        Triple(TagField.ALBUM, work.orEmpty(), tags.album),
    ).filter { (_, value, now) -> value.isNotBlank() && value != now.trim() }
        .map { (field, value, _) -> TagSuggestion(field, value) }
}

/** Reads and rewrites the tags of music files in MediaStore. */
object TagWriter {

    /** Tags as stored in the file; [fallback] fills in what cannot be read. */
    suspend fun read(ctx: Context, uri: Uri, fallback: SongTags): SongTags = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(ctx, uri)
            // UTF-16 text frames come back with their byte-order mark attached; it is not text.
            fun value(key: Int, other: String) = reader.extractMetadata(key)?.let(::repaired)?.let(::plain)
                ?.takeIf { it.isNotBlank() } ?: other
            SongTags(
                value(MediaMetadataRetriever.METADATA_KEY_TITLE, fallback.title),
                value(MediaMetadataRetriever.METADATA_KEY_ARTIST, fallback.artist),
                value(MediaMetadataRetriever.METADATA_KEY_ALBUM, fallback.album),
            )
        } catch (e: Exception) {
            fallback
        } finally {
            runCatching { reader.release() }
        }
    }

    /**
     * Writes [tags] into the MP3 or M4A at [uri]. The new file is built and checked in the cache first;
     * if copying it back fails, the original bytes are put back.
     */
    suspend fun write(ctx: Context, uri: Uri, tags: SongTags): TagWriteResult = withContext(Dispatchers.IO) {
        tagProblem(tags)?.let { return@withContext TagWriteResult.Failed(it) }
        val wanted = cleanTags(tags)
        var dir: File? = null
        try {
            val type = ctx.contentResolver.getType(uri)
            val name = column(ctx, uri, MediaStore.MediaColumns.DISPLAY_NAME)
            val kind = if (isMp3(type, name)) "mp3" else if (isM4a(type, name)) "m4a" else return@withContext TagWriteResult.Failed(ONLY_MP3)
            val work = File(ctx.cacheDir, "tags/${System.nanoTime()}").also { dir = it }
            check(work.mkdirs()) { tr("无法创建临时文件", "couldn't create a temporary file") }
            val original = File(work, "original.$kind")
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                original.outputStream().use { input.copyTo(it) }
            } ?: error(tr("无法读取文件", "couldn't read the file"))
            val tagged = if (kind == "mp3") retag(original, File(work, "tagged.mp3"), wanted) else retagM4a(ctx, original, File(work, "tagged.m4a"), wanted)
            // Closing the editor must not stop a write half way.
            withContext(NonCancellable) {
                writeBack(ctx, uri, tagged, original)
                refreshIndex(ctx, uri, wanted, type ?: "audio/mpeg")
            }
            TagWriteResult.Saved
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            permissionFor(ctx, uri, e)?.let { TagWriteResult.NeedsPermission(it) }
                ?: TagWriteResult.Failed(tr("没有修改这个文件的权限", "No permission to change this file"))
        } catch (e: Exception) {
            TagWriteResult.Failed(tr("保存失败：${e.message ?: e.javaClass.simpleName}", "Couldn't save: ${e.message ?: e.javaClass.simpleName}"))
        } finally {
            dir?.deleteRecursively()
        }
    }

    private fun permissionFor(ctx: Context, uri: Uri, e: SecurityException): IntentSender? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            runCatching { MediaStore.createWriteRequest(ctx.contentResolver, listOf(uri)).intentSender }.getOrNull()
        Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && e is RecoverableSecurityException ->
            e.userAction.actionIntent.intentSender
        else -> null
    }

    /** The sound is copied as it is; the new file is read once more before it replaces the old one. */
    private fun retagM4a(ctx: Context, source: File, target: File, tags: SongTags): File {
        check(com.wshuai.liyue.FfmpegTool.run(ctx, com.wshuai.liyue.tagArguments(source.path, target.path, tags.title, tags.artist, tags.album))) { tr("无法写入标签", "couldn't write the tags") }
        fun read(f: File, vararg keys: Int): List<String?> = MediaMetadataRetriever().let { r -> try { r.setDataSource(f.path); keys.map(r::extractMetadata) } finally { r.release() } }
        val length = MediaMetadataRetriever.METADATA_KEY_DURATION
        val (title, after) = read(target, MediaMetadataRetriever.METADATA_KEY_TITLE, length)
        val before = read(source, length).first()
        check(same(title, tags.title) && kotlin.math.abs((after?.toLongOrNull() ?: 0) - (before?.toLongOrNull() ?: 0)) < 1_000) { tr("新文件校验未通过", "the new file failed its check") }
        return target
    }

    private fun retag(source: File, target: File, raw: SongTags): File {
        val tags = SongTags(plain(raw.title), plain(raw.artist), plain(raw.album))
        val mp3 = Mp3File(source.path)
        val old = if (mp3.hasId3v2Tag()) mp3.id3v2Tag else null
        val cover = old?.albumImage
        val tag = if (old != null && !old.obseleteFormat) old else upgraded(mp3, old)
        tag.set("TIT2", tags.title) { title = it }
        tag.set("TPE1", tags.artist) { artist = it }
        tag.set("TALB", tags.album) { album = it }
        mp3.id3v2Tag = tag
        // ID3v1 cannot hold Chinese and would keep the old values.
        if (mp3.hasId3v1Tag()) mp3.removeId3v1Tag()
        mp3.save(target.path)

        val rewritten = Mp3File(target.path)
        val saved = rewritten.id3v2Tag
        check(rewritten.frameCount > 0 && rewritten.frameCount == mp3.frameCount) { tr("新文件校验未通过", "the new file failed its check") }
        check(saved != null && same(saved.title, tags.title) && same(saved.artist, tags.artist) &&
            same(saved.album, tags.album)) { tr("标签校验未通过", "the new tags failed their check") }
        check(cover == null || cover.contentEquals(saved.albumImage)) { tr("封面校验未通过", "the cover failed its check") }
        return target
    }

    /** mp3agic ignores empty values, so an emptied field has to be removed. */
    private fun ID3v2.set(frame: String, value: String, put: ID3v2.(String) -> Unit) {
        if (value.isEmpty()) clearFrameSet(frame) else put(value)
    }

    private fun same(saved: String?, wanted: String) = plain(saved.orEmpty()) == plain(wanted)

    /** A tag value without byte-order marks, NULs or surrounding spaces. */
    private fun plain(value: String) = value.replace("\uFEFF", "").trim('\u0000', ' ')

    /** A v2.4 tag for files with only ID3v1 or the old v2.2 tag, which mp3agic cannot write. */
    private fun upgraded(mp3: Mp3File, old: ID3v2?): ID3v2 {
        val new = ID3v24Tag()
        val from = old ?: (if (mp3.hasId3v1Tag()) mp3.id3v1Tag else null) ?: return new
        runCatching { from.year?.let { new.year = it } }
        runCatching { from.track?.let { new.track = it } }
        runCatching { from.comment?.let { new.comment = it } }
        runCatching { if (from.genre in 0..147) new.genre = from.genre }
        if (old != null) {
            runCatching { old.albumArtist?.let { new.albumArtist = it } }
            runCatching { old.composer?.let { new.composer = it } }
            old.albumImage?.let { new.setAlbumImage(it, old.albumImageMimeType ?: "image/jpeg") }
        }
        return new
    }

    private fun writeBack(ctx: Context, uri: Uri, tagged: File, original: File) {
        fun put(file: File) {
            val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: error(tr("无法写入文件", "couldn't write the file"))
            out.use { file.inputStream().use { input -> input.copyTo(it) } }
        }
        try {
            put(tagged)
        } catch (e: SecurityException) {
            throw e // refused before the file was opened, nothing changed
        } catch (e: Exception) {
            val restored = runCatching { put(original) }.isSuccess
            if (restored) throw IllegalStateException(tr("写入失败，已恢复原文件", "writing failed, and the original file was put back"), e)
            // The file on the phone may be damaged and this copy is the only good one: keep it.
            val rescue = java.io.File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "rescued-" + System.currentTimeMillis() + "." + original.extension)
            val kept = runCatching { original.copyTo(rescue, overwrite = true) }.isSuccess
            throw IllegalStateException(tr("写入失败，原文件可能已损坏", "writing failed, and the original file may be damaged") + if (kept) tr("。完好的副本已保存到 ${rescue.path}", ". An intact copy was saved to ${rescue.path}") else "", e)
        }
    }

    /** Newer Android versions ignore the direct update and take the values from a rescan instead. */
    private suspend fun refreshIndex(ctx: Context, uri: Uri, tags: SongTags, type: String) {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.TITLE, tags.title)
            if (tags.artist.isNotEmpty()) put(MediaStore.Audio.Media.ARTIST, tags.artist)
            if (tags.album.isNotEmpty()) put(MediaStore.Audio.Media.ALBUM, tags.album)
        }
        runCatching { ctx.contentResolver.update(uri, values, null, null) }
        @Suppress("DEPRECATION")
        val path = column(ctx, uri, MediaStore.MediaColumns.DATA) ?: return
        withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine<Unit> { done ->
                MediaScannerConnection.scanFile(ctx.applicationContext, arrayOf(path), arrayOf(type)) { _, _ ->
                    if (done.isActive) done.resume(Unit)
                }
            }
        }
    }

    private fun column(ctx: Context, uri: Uri, name: String): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(name), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun repaired(text: String) = TagText.repair(
        text, if (Locale.getDefault().country in setOf("TW", "HK", "MO")) "BIG5" else "GBK",
    )
}
