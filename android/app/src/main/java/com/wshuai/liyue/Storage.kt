package com.wshuai.liyue

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Saves finished songs into the phone's public Music/MusicDownloader folder, and videos into Movies/MusicDownloader. */
object Storage {
    const val ROOT = "MusicDownloader"
    val displayPath: String get() = "Music/$ROOT"

    val videoPath: String get() = "Movies/$ROOT"

    fun isVideo(name: String) = name.endsWith(".mp4", ignoreCase = true)
    // Android only lets videos into its video folders, and music into its music folders.
    private fun top(name: String) = if (isVideo(name)) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
    private fun mime(name: String) = if (isVideo(name)) "video/mp4" else if (name.endsWith(".m4a", ignoreCase = true)) "audio/mp4" else "audio/mpeg"
    private fun collection(name: String): Uri = if (isVideo(name)) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    private fun relativePath(name: String, sub: String?) =
        top(name) + "/" + ROOT + (sub?.let { "/$it" } ?: "") + "/"

    @Suppress("DEPRECATION")
    private fun legacyDir(name: String, sub: String?): File {
        var dir = File(Environment.getExternalStoragePublicDirectory(top(name)), ROOT)
        if (sub != null) dir = File(dir, sub)
        return dir
    }

    fun find(ctx: Context, displayName: String, sub: String?): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val f = File(legacyDir(displayName, sub), displayName)
            return if (f.exists()) Uri.fromFile(f) else null
        }
        val collection = collection(displayName)
        ctx.contentResolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.RELATIVE_PATH}=?",
            arrayOf(displayName, relativePath(displayName, sub)),
            null,
        )?.use { c ->
            if (c.moveToFirst()) return ContentUris.withAppendedId(collection, c.getLong(0))
        }
        return null
    }

    fun save(ctx: Context, src: File, displayName: String, sub: String?): Uri {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = legacyDir(displayName, sub).apply { mkdirs() }
            val dest = File(dir, displayName)
            src.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mime(displayName)), null)
            return Uri.fromFile(dest)
        }
        val resolver = ctx.contentResolver
        val collection = collection(displayName)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.MIME_TYPE, mime(displayName))
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath(displayName, sub))
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("Could not create file in ${top(displayName)} folder")
        try {
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
                ?: error("Could not write file")
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** Returns a content:// Uri that other apps (music players) can open. */
    fun playableUri(ctx: Context, uri: Uri, onReady: (Uri?) -> Unit) {
        if (uri.scheme != "file") {
            onReady(uri); return
        }
        MediaScannerConnection.scanFile(ctx, arrayOf(uri.path), arrayOf(mime(uri.path.orEmpty()))) { _, u -> onReady(u) }
    }
}
