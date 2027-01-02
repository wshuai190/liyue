package com.wshuai.liyue

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal val INTERRUPTED_STATUS get() = tr("上次未完成", "Unfinished from last time")
private const val KEEP_FINISHED_MS = 24 * 3600_000L
private const val MAX_FINISHED = 200

/** The task list as JSON: what is needed to show each item and to start it again. */
internal fun encodeDownloads(items: List<DownloadItem>): String {
    var finished = 0
    val rows = JSONArray()
    for (d in items) {
        if (d.finished && !d.interrupted && ++finished > MAX_FINISHED) continue
        val t = d.track
        // Null values are simply left out by put().
        val track = JSONObject().put("title", t.title).put("artist", t.artist).put("source", t.source.name)
            .put("seconds", t.durationSec as Any?).put("url", t.url as Any?).put("thumbnail", t.thumbnail as Any?)
            .put("album", t.album as Any?).put("bytes", t.expectedBytes as Any?).put("license", t.license as Any?)
        val row = JSONObject().put("track", track).put("state", d.state.name).put("quality", d.quality)
            .put("folder", d.subfolder as Any?).put("batch", d.batch).put("attempts", d.attempts)
        if (d.finished) row.put("status", d.status).put("uri", d.uri as Any?).put("finishedAt", d.finishedAt).put("refused", d.refused)
        rows.put(row)
    }
    return JSONObject().put("version", 1).put("items", rows).toString()
}

/**
 * Reads [encodeDownloads] back after a restart. Whatever was waiting or running is interrupted now;
 * other items are dropped a day after they finished. Damaged entries are left out.
 * Job ids are only positions here. Throws [JSONException] when the text is not such a file.
 */
internal fun decodeDownloads(text: String, now: Long): List<DownloadItem> {
    val rows = JSONObject(text).getJSONArray("items")
    return (0 until rows.length()).mapNotNull { i ->
        val o = rows.optJSONObject(i) ?: return@mapNotNull null
        val t = o.optJSONObject("track") ?: return@mapNotNull null
        val title = t.text("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val source = Source.entries.firstOrNull { it.name == t.text("source") } ?: return@mapNotNull null
        val saved = DlState.entries.firstOrNull { it.name == o.text("state") } ?: return@mapNotNull null
        val open = saved == DlState.QUEUED || saved == DlState.RUNNING || saved == DlState.INTERRUPTED
        val finishedAt = o.number("finishedAt")?.toLong() ?: 0L
        if (!open && now - finishedAt > KEEP_FINISHED_MS) return@mapNotNull null
        val track = Track(
            title = title, artist = t.text("artist").orEmpty(), durationSec = t.number("seconds")?.toInt(),
            url = t.text("url"), thumbnail = t.text("thumbnail"), album = t.text("album"), source = source,
            expectedBytes = t.number("bytes")?.toLong(), license = t.text("license"),
        )
        DownloadItem(
            jobId = i.toLong(), track = track, subfolder = o.text("folder"),
            state = if (open) DlState.INTERRUPTED else saved,
            status = if (open) INTERRUPTED_STATUS else o.text("status").orEmpty(),
            uri = if (open) null else o.text("uri"),
            quality = o.text("quality").orEmpty(), batch = o.optBoolean("batch"),
            attempts = o.number("attempts")?.toInt() ?: 0,
            finishedAt = if (finishedAt > 0) finishedAt else now, refused = o.optBoolean("refused"),
        )
    }
}

private fun JSONObject.text(key: String) = opt(key) as? String
private fun JSONObject.number(key: String) = opt(key) as? Number

/** Whether both lists would be stored alike; progress and the status of a running item are not stored. */
internal fun sameOnDisk(a: List<DownloadItem>, b: List<DownloadItem>): Boolean =
    a.size == b.size && a.indices.all { a[it].jobId == b[it].jobId && a[it].state == b[it].state && a[it].attempts == b[it].attempts }

/** The task list in one small file. Blocking – call from a background thread. */
internal object DownloadStore {
    fun read(ctx: Context, now: Long): List<DownloadItem> {
        val file = file(ctx)
        return try {
            decodeDownloads(String(file.readFully(), Charsets.UTF_8), now)
        } catch (e: FileNotFoundException) {
            emptyList()
        } catch (e: JSONException) {
            Log.w("Downloads", "Task list is damaged, starting empty", e)
            file.baseFile.renameTo(File(ctx.filesDir, "downloads.damaged.json"))
            emptyList()
        } catch (e: IOException) {
            Log.w("Downloads", "Could not read the task list", e)
            emptyList()
        }
    }

    fun write(ctx: Context, items: List<DownloadItem>) {
        try {
            val bytes = encodeDownloads(items).toByteArray()
            val file = file(ctx)
            val out = file.startWrite()
            try {
                out.write(bytes)
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: Exception) {
            Log.w("Downloads", "Could not save the task list", e)
        }
    }

    private fun file(ctx: Context) = AtomicFile(File(ctx.applicationContext.filesDir, "downloads.json"))
}
