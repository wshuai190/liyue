package com.wshuai.liyue.player

import android.content.Context
import android.content.replaceFile
import android.net.Uri
import com.mpatric.mp3agic.Mp3File
import com.wshuai.liyue.Engine
import com.wshuai.liyue.Storage
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One local music file, playable without network. */
data class LocalTrack(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val folder: String?,      // first folder below the music folder, null = the music folder itself
    val dateAdded: Long,      // seconds
    val sizeBytes: Long,
    /** File name without extension. Downloads keep the video title here even after tags are cleaned. */
    val fileName: String = "",
) {
    val file: File get() = File(requireNotNull(uri.path))
    val isVideo: Boolean get() = file.extension.lowercase() in VIDEO_TYPES
}

internal val VIDEO_TYPES = setOf("mp4", "m4v", "mkv", "webm")

/** The songs in the music folder. Tags are read once and remembered until a file changes. */
object LocalLibrary {
    private val extensions = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac") + VIDEO_TYPES

    private class Tags(val stamp: String, val title: String, val artist: String, val album: String, val ms: Long)
    private val known = ConcurrentHashMap<String, Tags>()
    private var loaded = false
    private val files = ConcurrentHashMap<Long, File>()

    /** Stays the same for as long as the file keeps its place. */
    fun idOf(file: File): Long {
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(file.absolutePath.toByteArray())
        return java.nio.ByteBuffer.wrap(hash).long and Long.MAX_VALUE
    }

    /** The file behind a track id, once the library has been read. */
    internal fun fileOf(id: Long): File? = files[id]

    suspend fun load(ctx: Context): List<LocalTrack> = withContext(Dispatchers.IO) { scan(ctx) }
    suspend fun find(ctx: Context, id: Long): LocalTrack? = load(ctx).firstOrNull { it.id == id }

    /** Newest first. Blocking. */
    @Synchronized
    internal fun scan(ctx: Context): List<LocalTrack> {
        val root = Storage.root(ctx)
        if (!loaded) readCache(ctx)
        var changed = false
        val seen = HashSet<String>()
        val out = root.walkTopDown().onEnter { !it.name.startsWith(".") }
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in extensions }
            .mapNotNull { f ->
                val info = runCatching { Files.readAttributes(f.toPath(), BasicFileAttributes::class.java) }.getOrNull() ?: return@mapNotNull null
                val stamp = "${info.size()}-${info.lastModifiedTime().toMillis()}"
                seen += f.path
                val tags = known[f.path]?.takeIf { it.stamp == stamp }
                    ?: (read(f, stamp) ?: Tags(stamp, "", "", "", 0)).also { known[f.path] = it; changed = true }
                val id = idOf(f)
                files[id] = f
                LocalTrack(
                    id = id, uri = Uri.fromFile(f), title = tags.title.ifBlank { f.nameWithoutExtension }, artist = cleanArtist(tags.artist),
                    album = tags.album.ifBlank { null }, durationMs = tags.ms,
                    folder = f.relativeTo(root).path.split(File.separatorChar).takeIf { it.size > 1 }?.first(),
                    dateAdded = info.creationTime().toMillis() / 1000, sizeBytes = info.size(), fileName = f.nameWithoutExtension,
                )
            }.toList().sortedByDescending { it.dateAdded }
        if (known.keys.retainAll { it in seen || !it.startsWith(root.path) }) changed = true
        if (changed) writeCache(ctx)
        return out
    }

    internal fun cleanArtist(raw: String?): String = raw?.takeIf { it.isNotBlank() && it != "<unknown>" }.orEmpty()

    private fun read(f: File, stamp: String): Tags? = (if (f.extension.equals("mp3", true)) mp3(f, stamp) else null) ?: probe(f, stamp)

    private val encoding = if (Locale.getDefault().country in setOf("TW", "HK", "MO")) "BIG5" else "GBK"
    private fun String?.fixed() = this?.let { TagText.repair(it, encoding) }?.trim().orEmpty()

    private fun mp3(f: File, stamp: String): Tags? = runCatching {
        val m = Mp3File(f.path)
        val t = m.id3v2Tag ?: m.id3v1Tag
        Tags(stamp, t?.title.fixed(), t?.artist.fixed(), t?.album.fixed(), m.lengthInMilliseconds)
    }.getOrNull()

    private fun probe(f: File, stamp: String): Tags? = runCatching {
        val p = Engine.ffprobe(listOf("-v", "error", "-show_entries", "format=duration:format_tags:stream_tags", "-of", "json", f.path))
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val o = JSONObject(p.inputStream.bufferedReader().readText())
        if (!p.waitFor(20, TimeUnit.SECONDS)) p.destroyForcibly()
        val format = o.getJSONObject("format")
        val tags = HashMap<String, String>()
        fun take(t: JSONObject?) { t?.keys()?.forEach { tags.putIfAbsent(it.lowercase(), t.optString(it)) } }
        take(format.optJSONObject("tags"))
        // Ogg files keep their tags with the stream.
        o.optJSONArray("streams")?.let { a -> (0 until a.length()).forEach { take(a.optJSONObject(it)?.optJSONObject("tags")) } }
        Tags(stamp, tags["title"].fixed(), tags["artist"].fixed(), tags["album"].fixed(), (format.optDouble("duration", 0.0) * 1000).toLong())
    }.getOrNull()

    private fun cacheFile(ctx: Context) = File(ctx.cacheDir, "tags.json")
    private fun readCache(ctx: Context) {
        loaded = true
        runCatching {
            val o = JSONObject(cacheFile(ctx).takeIf { it.exists() }?.readText() ?: return)
            for (path in o.keys()) o.getJSONArray(path).let { known[path] = Tags(it.getString(0), it.getString(1), it.getString(2), it.getString(3), it.getLong(4)) }
        }
    }
    private fun writeCache(ctx: Context) {
        runCatching {
            val o = JSONObject()
            known.forEach { (path, t) -> o.put(path, JSONArray().put(t.stamp).put(t.title).put(t.artist).put(t.album).put(t.ms)) }
            replaceFile(cacheFile(ctx), o.toString().toByteArray())
        }
    }

    /** The embedded cover of an MP3, or the one FFmpeg finds in other files. Blocking. */
    internal fun cover(f: File): ByteArray? = runCatching {
        if (f.extension.equals("mp3", true)) Mp3File(f.path).id3v2Tag?.albumImage
        else Engine.ffmpeg(picture(f)).redirectError(ProcessBuilder.Redirect.DISCARD).start().inputStream.readBytes().takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** The cover stored in a file; for a video without one, a frame from a little way in. */
    private fun picture(f: File): List<String> {
        val video = f.extension.lowercase() in VIDEO_TYPES
        return listOf("-v", "error") + (if (video) listOf("-ss", "5") else emptyList()) + listOf("-i", f.path, "-an", "-map", "0:v:0", "-frames:v", "1") +
            (if (video) listOf("-vf", "scale=480:-2", "-c:v", "mjpeg") else listOf("-c:v", "copy")) + listOf("-f", "image2pipe", "pipe:1")
    }

    /** Moves files to the system's trash and returns how many went. Nothing is ever deleted for good here. */
    internal fun trash(tracks: List<LocalTrack>): Int = tracks.count { t ->
        runCatching {
            if (Engine.os == Engine.Os.LINUX) ProcessBuilder("gio", "trash", t.file.path).start().waitFor() == 0
            else java.awt.Desktop.getDesktop().moveToTrash(t.file)
        }.getOrDefault(false)
    }
}
