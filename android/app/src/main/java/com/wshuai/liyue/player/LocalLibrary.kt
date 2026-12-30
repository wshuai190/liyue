package com.wshuai.liyue.player

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.text.TextUtils
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import com.wshuai.liyue.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One local music file — playable without network. */
data class LocalTrack(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val folder: String?,      // playlist / album sub-folder, null = root
    val dateAdded: Long,
    val sizeBytes: Long,
    /** File name without extension. Downloads keep the video title here even after tags are cleaned. */
    val fileName: String = "",
)

/**
 * Finds MediaStore music and the app’s own downloads. Files are read in place — nothing is moved or copied.
 */
object LocalLibrary {

    /** Android 11 and later have a system recycle bin that keeps files for 30 days. */
    val canTrash: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /**
     * What a [trash] or [restore] call did. [done] changed at once. When [prompt] is set, the system
     * has to ask the user about [waiting]: launch it, and treat them as done only on RESULT_OK.
     */
    class Moved(val done: List<Uri>, val waiting: List<Uri> = emptyList(), val prompt: IntentSender? = null)

    /**
     * Moves music files to the system recycle bin. Before Android 11 there is none, so they are
     * deleted for good; there RESULT_OK only grants access, and [trash] must be called again for [Moved.waiting].
     */
    suspend fun trash(ctx: Context, uris: List<Uri>): Moved = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setTrashed(ctx, uris, true) else deleteForever(ctx, uris)
    }

    /** Takes files back out of the recycle bin. */
    suspend fun restore(ctx: Context, uris: List<Uri>): Moved = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setTrashed(ctx, uris, false) else Moved(emptyList())
    }

    /** Files the app saved itself move without a prompt; for the rest Android requires its own confirmation. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun setTrashed(ctx: Context, uris: List<Uri>, trashed: Boolean): Moved {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (trashed) 1 else 0) }
        val extras = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
        val done = mutableListOf<Uri>()
        val waiting = mutableListOf<Uri>()
        for (uri in uris) {
            try {
                if (resolver.update(uri, values, extras) > 0) done += uri
            } catch (e: SecurityException) {
                waiting += uri
            } catch (e: RuntimeException) {
                // For example a file that is already gone or cannot be renamed: skip it, move the others.
                Log.w("LocalLibrary", "Could not change the recycle bin state", e)
            }
        }
        val prompt = if (waiting.isEmpty()) null
            else MediaStore.createTrashRequest(resolver, waiting, trashed).intentSender
        return Moved(done, waiting, prompt)
    }

    private fun deleteForever(ctx: Context, uris: List<Uri>): Moved {
        val removed = mutableListOf<Uri>()
        for (uri in uris) {
            try {
                if (ctx.contentResolver.delete(uri, null, null) > 0) removed += uri
            } catch (e: SecurityException) {
                // Android 10 asks for one file at a time.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException)
                    return Moved(removed, uris - removed.toSet(), e.userAction.actionIntent.intentSender)
            }
        }
        return Moved(removed)
    }

    suspend fun load(ctx: Context): List<LocalTrack> = withContext(Dispatchers.IO) {
        try {
            query(ctx, rootSelection(), true)
        } catch (e: SecurityException) {
            emptyList() // storage permission not granted yet
        }
    }

    /** The track behind a MediaStore id, e.g. a download that the scan has not seen yet. */
    suspend fun find(ctx: Context, id: Long): LocalTrack? = withContext(Dispatchers.IO) {
        try {
            query(ctx, "${MediaStore.Audio.Media._ID} = ?" to arrayOf(id.toString())).firstOrNull()
        } catch (e: SecurityException) {
            null
        }
    }

    private fun rootSelection(): Pair<String, Array<String>> {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        @Suppress("DEPRECATION")
        val pathCol = if (modern) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA
        return if (modern) {
            "$pathCol LIKE ?" to arrayOf("${rootRelativePath()}%")
        } else {
            "$pathCol LIKE ?" to arrayOf("%/${rootRelativePath()}%")
        }
    }

    private fun query(ctx: Context, where: Pair<String, Array<String>>, allSongs: Boolean = false): List<LocalTrack> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val (selection, args) = where
        val order = "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        val cursor = if (allSongs) makeSongCursor(ctx, selection, args, order)
            else ctx.contentResolver.query(collection, projection(), selection, args, order)
        val out = mutableListOf<LocalTrack>()
        cursor?.use { c ->
            while (c.moveToNext()) out += c.toTrack(collection)
        }
        return out
    }

    // Adapted from MusicLake 6f679c6 data/SongLoader.kt (Apache-2.0).
    // Changed selection, projection and sort to preserve MediaStore content URIs.
    private fun makeSongCursor(context: Context, selection: String?, paramArrayOfString: Array<String>?, sortOrder: String?): Cursor? {
        // Include short OSTs and app downloads. Exclude recordings marked as such by MediaStore.
        val notRecording = if (Build.VERSION.SDK_INT >= 31) " AND is_recording=0" else ""
        var selectionStatement = "(is_music=1 AND is_ringtone=0 AND is_alarm=0 AND is_notification=0 AND is_podcast=0$notRecording)"
        if (!TextUtils.isEmpty(selection)) {
            selectionStatement = "($selectionStatement OR ($selection))"
        }
        return context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection(), selectionStatement, paramArrayOfString, sortOrder)
    }

    private fun projection(): Array<String> {
        @Suppress("DEPRECATION")
        val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Audio.Media.RELATIVE_PATH
        else MediaStore.Audio.Media.DATA
        return  arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            pathCol,
            MediaStore.Audio.Media.SIZE,
        )
    }

    private fun String.repaired() = TagText.repair(this,
        if (java.util.Locale.getDefault().country in setOf("TW","HK","MO")) "BIG5" else "GBK")

    private fun Cursor.toTrack(collection: Uri): LocalTrack {
        val id = getLong(0)
        val displayName = getString(6).orEmpty()
        return LocalTrack(
            id = id,
            uri = ContentUris.withAppendedId(collection, id),
            title = getString(1)?.repaired()?.takeIf { it.isNotBlank() } ?: displayName.substringBeforeLast('.'),
            artist = cleanArtist(getString(2)).repaired(),
            album = getString(3)?.repaired()?.takeIf { it.isNotBlank() },
            durationMs = getLong(4),
            folder = folderOf(getString(7).orEmpty()),
            dateAdded = getLong(5),
            sizeBytes = getLong(8).coerceAtLeast(0L),
            fileName = displayName.substringBeforeLast('.'),
        )
    }

    private fun rootRelativePath() = "Music/${Storage.ROOT}/"

    /** MediaStore reports "<unknown>" when a file has no artist tag. */
    internal fun cleanArtist(raw: String?): String =
        raw?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }.orEmpty()

    /**
     * Sub-folder name below Music/MusicDownloader, or null for the root.
     * Accepts a RELATIVE_PATH ("Music/MusicDownloader/Mix/") or a full DATA path
     * ("/storage/emulated/0/Music/MusicDownloader/Mix/song.mp3").
     */
    internal fun folderOf(path: String): String? {
        val marker = "Music/${Storage.ROOT}/"
        val i = path.indexOf(marker)
        if (i < 0) return null
        val rest = path.substring(i + marker.length)
        val slash = rest.indexOf('/')
        return if (slash <= 0) null else rest.substring(0, slash)
    }
}
