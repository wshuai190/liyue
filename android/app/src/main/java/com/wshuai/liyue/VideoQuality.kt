package com.wshuai.liyue

import android.content.Context

// A download that keeps the picture is an ordinary one whose quality is "mp4-" and the largest height
// wanted, so the queue, its file on disk and retries treat both kinds alike.

internal const val VIDEO = "mp4-"
internal val VIDEO_HEIGHTS = listOf(480, 720, 1080, 2160)

internal fun videoHeight(quality: String): Int? = quality.removePrefix(VIDEO).takeIf { quality.startsWith(VIDEO) }?.toIntOrNull()
internal fun heightName(height: Int) = if (height == 2160) "4K" else "${height}p"

/**
 * H.264 with AAC first, because every player and phone opens that; then any MP4; then whatever
 * there is, which is put into an MP4 file.
 */
internal fun videoFormat(height: Int) = listOf(
    "bv*[vcodec^=avc1][height<=$height]+ba[ext=m4a]", "b[ext=mp4][height<=$height]", "bv*[height<=$height]+ba", "b[height<=$height]", "b",
).joinToString("/")

private fun settings(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
internal fun videoQuality(ctx: Context): String =
    settings(ctx).getString("video_quality", null)?.takeIf { videoHeight(it) in VIDEO_HEIGHTS } ?: "${VIDEO}1080"
internal fun setVideoQuality(ctx: Context, height: Int) = settings(ctx).edit().putString("video_quality", "$VIDEO$height").apply()
