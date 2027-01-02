package com.wshuai.liyue

import java.util.concurrent.atomic.AtomicLong

/** NAMED: a song of NetEase or QQ Music, whose title and singers are right as they are. */
enum class Source { YOUTUBE, SPOTIFY, ARCHIVE, NAMED }

data class Track(
    val title: String,
    val artist: String = "",
    val durationSec: Int? = null,
    val url: String? = null,          // direct YouTube URL (if known)
    val thumbnail: String? = null,
    val album: String? = null,
    val source: Source = Source.YOUTUBE,
    val id: Long = nextId(),
    val expectedBytes: Long? = null,
    val license: String? = null,      // licence label of an open (archive) file
) {
    val fileName: String
        get() = if ((source == Source.SPOTIFY || source == Source.NAMED) && artist.isNotBlank()) "$artist - $title" else title

    /** What we search on YouTube when there is no direct URL (Spotify tracks). */
    val youtubeQuery: String
        get() = "$artist - $title audio".trim(' ', '-')

    /** The site this comes from, by the name people know it under. */
    val site: String
        get() {
            val host = url?.substringAfter("://", "")?.substringBefore('/')?.substringBefore(':')?.lowercase().orEmpty()
            fun on(domain: String) = host == domain || host.endsWith(".$domain")
            return when {
                source == Source.SPOTIFY -> "Spotify"
                source == Source.ARCHIVE -> "Internet Archive"
                host.isEmpty() || on("youtube.com") || on("youtu.be") -> "YouTube"
                on("bilibili.com") || on("b23.tv") -> tr("哔哩哔哩", "Bilibili")
                on("soundcloud.com") -> "SoundCloud"
                else -> serviceOf(host) ?: host.removePrefix("www.")
            }
        }

    companion object {
        private val counter = AtomicLong(1)
        fun nextId(): Long = counter.getAndIncrement()
    }
}

data class SearchResult(
    val title: String,
    val tracks: List<Track>,
    val collection: String? = null,   // playlist / album name
)

/** INTERRUPTED: the app or the system stopped it before it finished; it waits for the user to continue. */
enum class DlState { QUEUED, RUNNING, DONE, EXISTED, FAILED, CANCELLED, INTERRUPTED }

data class DownloadItem(
    val jobId: Long,
    val track: Track,
    val subfolder: String?,
    val state: DlState = DlState.QUEUED,
    val progress: Float = -1f,        // 0..100, or -1 = busy / unknown
    val status: String = tr("排队中…", "Waiting…"),
    val uri: String? = null,
    val quality: String = "",         // what it is saved as, see ORIGINAL
    val batch: Boolean = false,       // gives way to downloads the user is waiting for
    val attempts: Int = 0,
    val finishedAt: Long = 0,         // wall clock, 0 while unfinished
    val refused: Boolean = false,     // failed because YouTube refuses this network: another one may do
) {
    /** Nothing is happening to it any more (an interrupted one only moves when it is resumed). */
    val finished: Boolean
        get() = state != DlState.QUEUED && state != DlState.RUNNING
    val interrupted: Boolean
        get() = state == DlState.INTERRUPTED
    val succeeded: Boolean
        get() = state == DlState.DONE || state == DlState.EXISTED
}

private val notInFileNames = Regex("[<>:\"/\\\\|?*\\x00-\\x1f]")
fun safeFileName(name: String, maxLen: Int = 150): String {
    val cleaned = name
        .replace(notInFileNames, "")
        .replace(com.wshuai.liyue.player.SPACES, " ")
        .trim(' ', '.')
    return cleaned.take(maxLen).trimEnd(' ', '.').ifEmpty { "track" }
}

fun formatDuration(sec: Int?): String {
    if (sec == null || sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
