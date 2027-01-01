package com.wshuai.liyue

import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock

/** A question to yt-dlp that keeps what it learns about a site's player; without that, every run fetches and reads it again. */
internal fun engineRequest(target: String): YoutubeDLRequest =
    YoutubeDLRequest(target).addOption("--cache-dir", File(App.instance.cacheDir, "yt-dlp").path)

/** Held for reading while yt-dlp runs, so that its program is not exchanged under it. */
internal val engineInUse = ReentrantReadWriteLock()
