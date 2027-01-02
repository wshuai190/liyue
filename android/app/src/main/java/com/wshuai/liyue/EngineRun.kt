package com.wshuai.liyue

import java.io.File
import java.io.IOException
import java.util.concurrent.locks.ReentrantReadWriteLock

/** A question to yt-dlp that keeps what it learns about a site's player; without that, every run fetches and reads it again. */
internal fun engineRequest(target: String): EngineRequest =
    EngineRequest(target).addOption("--cache-dir", File(App.instance.cacheDir, "yt-dlp").path)

/** Held for reading while yt-dlp runs, so that its program is not exchanged under it. */
internal val engineInUse = ReentrantReadWriteLock()

/**
 * A song is worth having without its picture. When yt-dlp fails in what it does before or after the download, where it
 * makes the cover, [save] gets a second chance without one, in an empty [folder].
 */
internal fun withCoverIfPossible(folder: File, save: (cover: Boolean) -> Unit) {
    try {
        save(true)
    } catch (e: IOException) {
        if (listOf("Preprocessing:", "Postprocessing:").none { it in e.message.orEmpty() }) throw e
        android.util.Log.w("Download", "again without a cover: ${e.message.orEmpty().takeLast(300)}")
        folder.listFiles().orEmpty().forEach { it.deleteRecursively() }
        save(false)
    }
}
