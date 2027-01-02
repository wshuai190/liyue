package com.wshuai.liyue

import android.content.Context

// What a download is saved as is one text that the queue, its file on disk and retries carry along:
// ORIGINAL keeps the sound as the site has it, a number is an MP3 of that many kbps, and "mp4-" with
// the largest height wanted keeps the picture.

/**
 * The sound as it comes, put into an M4A file. Sites only have compressed sound (AAC or Opus), and
 * making an MP3 of it compresses it a second time: that loses quality, takes longer and gives larger files.
 */
internal const val ORIGINAL = "m4a"

/** The same, but of the sounds a site offers the best one up to [SMALL_KBPS]: about half the size, still not converted. */
internal const val SMALL = "m4a-small"
internal const val SMALL_KBPS = 135

/** AAC goes into the file untouched; only where a page has none is the sound encoded, once. */
internal const val ORIGINAL_FORMAT = "ba[ext=m4a]/ba[acodec^=mp4a]/ba/b[height<=480]/b"
internal fun soundFormat(quality: String) = (if (quality == SMALL) "ba[ext=m4a][abr<=$SMALL_KBPS]/ba[acodec^=mp4a][abr<=$SMALL_KBPS]/" else "") + ORIGINAL_FORMAT

internal fun fileKind(quality: String): String = when {
    videoHeight(quality) != null -> "mp4"
    quality.toIntOrNull() != null -> "mp3"
    else -> "m4a"
}
internal fun qualityName(quality: String): String = when (fileKind(quality)) {
    "mp4" -> "MP4 " + heightName(videoHeight(quality)!!)
    "mp3" -> "MP3 $quality kbps"
    else -> if (quality == SMALL) tr("省空间的原声（M4A）", "space-saving sound (M4A)") else tr("原始音质（M4A）", "original sound (M4A)")
}
internal fun savedText(quality: String): String = when (fileKind(quality)) {
    "mp4" -> tr("已保存为 MP4 视频 ✓", "Saved as MP4 video ✓")
    "mp3" -> tr("已保存为 MP3 ✓", "Saved as MP3 ✓")
    else -> if (quality == SMALL) tr("已保存，省空间 ✓", "Saved, space-saving ✓") else tr("已保存，原始音质 ✓", "Saved in original quality ✓")
}

/** Names under which a song may already be saved as sound, the wanted kind first. */
internal fun savedNames(name: String, quality: String): List<String> = when (val kind = fileKind(quality)) {
    "mp4" -> listOf("$name.mp4")
    else -> (listOf(kind) + listOf("m4a", "mp3")).distinct().map { "$name.$it" }
}

internal const val LOUDNESS = "loudnorm=I=-16:TP=-1.5:LRA=11"

/** yt-dlp's option that evens out the loudness while it converts to MP3 anyway (EBU R128, -16 LUFS). */
internal const val MP3_LOUDNESS = "ExtractAudio:-af $LOUDNESS"

/** The same for an M4A, which is encoded for this alone: only for those who switched it on. */
internal fun loudnessArguments(input: String, output: String): List<String> = listOf(
    "-v", "error", "-y", "-i", input, "-map", "0", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-af", LOUDNESS, "-movflags", "+faststart", output,
)

/** FFmpeg's arguments to write tags into an M4A or MP4 file without touching its sound, picture or cover. */
internal fun tagArguments(input: String, output: String, title: String?, artist: String?, album: String?, comment: String? = null): List<String> =
    listOf("-v", "error", "-y", "-i", input, "-map", "0", "-c", "copy", "-map_metadata", "0") +
        listOf("title" to title, "artist" to artist, "album" to album, "comment" to comment).filter { it.second != null }
            .flatMap { listOf("-metadata", "${it.first}=${it.second}") } + listOf("-movflags", "+faststart", output)

internal const val VIDEO = "mp4-"
internal val VIDEO_HEIGHTS = listOf(480, 720, 1080, 2160)

internal fun videoHeight(quality: String): Int? = quality.removePrefix(VIDEO).takeIf { quality.startsWith(VIDEO) }?.toIntOrNull()
internal fun heightName(height: Int) = if (height == 2160) "4K" else "${height}p"

/**
 * H.264 with AAC first, because every player and phone opens that; then any MP4; then whatever
 * there is, which is put into an MP4 file.
 */
internal fun videoFormat(height: Int) = ((
    // The kind every device opens ends at 1080p; whoever asks for more gets the newer kinds.
    if (height > 1080) listOf("bv*[vcodec~='^(hev|hvc)1'][height>1080][height<=$height]+ba[ext=m4a]", "bv*[height>1080][height<=$height]+ba[ext=m4a]") else emptyList()
) + listOf(
    "bv*[vcodec^=avc1][height<=$height]+ba[ext=m4a]", "b[ext=mp4][height<=$height]", "bv*[height<=$height]+ba", "b[height<=$height]", "b",
)).joinToString("/")

private fun settings(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
internal fun videoQuality(ctx: Context): String =
    settings(ctx).getString("video_quality", null)?.takeIf { videoHeight(it) in VIDEO_HEIGHTS } ?: "${VIDEO}1080"
internal fun setVideoQuality(ctx: Context, height: Int) = settings(ctx).edit().putString("video_quality", "$VIDEO$height").apply()
