package com.wshuai.liyue

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException

/**
 * Saves a song from a Bilibili or SoundCloud page, or a video from Bilibili, without starting yt-dlp: that alone
 * takes seconds, and it only tries the first of the servers a page names, of which some refuse some countries.
 */
internal object DirectDownload {
    /**
     * The finished file in [dir], with the page's title, uploader and picture; null when this page needs
     * yt-dlp. Blocking. [ffmpeg] runs the system's FFmpeg and tells whether it succeeded.
     */
    fun song(
        page: String, quality: String, evenOut: Boolean, dir: File, cancelled: () -> Boolean,
        onProgress: (Float, String) -> Unit, ffmpeg: (List<String>) -> Boolean,
    ): File? {
        val info = SecondSource.details(page) ?: return null
        val height = videoHeight(quality)
        fun get(addresses: List<String>, name: String, from: Float, to: Float): File? {
            val file = File(dir, name)
            return file.takeIf {
                addresses.any { url ->
                    if (cancelled()) throw CancellationException()
                    try {
                        SecondSource.save(url, file, cancelled) { p -> (from + (to - from) * p / 100).let { onProgress(it, tr("下载中 ${it.toInt()}%", "Downloading ${it.toInt()}%")) } }
                        true
                    } catch (e: IOException) {
                        SecondSource.avoid(url)
                        false
                    }
                }
            }
        }
        val video = if (height == null) null else get(info.video(height), "direct.video", 0f, 85f) ?: return null
        val sound = get(info.sounds(if (quality == SMALL) SMALL_KBPS else null), "direct.sound", if (video != null) 85f else 0f, 99f) ?: return null
        val picture = info.picture?.let { url -> File(dir, "direct.picture").takeIf { runCatching { SecondSource.save(url, it, cancelled) {} }.isSuccess } }
        if (cancelled()) throw CancellationException()
        onProgress(-1f, when (fileKind(quality)) {
            "mp4" -> tr("合并画面和声音…", "Joining picture and sound…")
            "mp3" -> tr("转成 MP3…", "Converting to MP3…")
            else -> tr("整理音频…", "Packing the sound…")
        })
        // What a site only has as MP3 stays one: to make AAC of it would compress it a second time.
        val kind = if (fileKind(quality) == "m4a" && isMp3(sound)) "mp3" else fileKind(quality)
        val out = File(dir, "audio.$kind")
        fun make(cover: File?) = ffmpeg(
            if (video != null) videoArguments(video.path, sound.path, cover?.path, out.path, info.title, info.uploader, page)
            else songArguments(sound.path, cover?.path, out.path, quality, evenOut, info.title, info.uploader, page, keep = kind != fileKind(quality))
        )
        val done = make(picture) || picture != null && make(null)
        // What was only copied cannot have become smaller, and even a small MP3 is no tenth of it.
        val parts = sound.length() + (video?.length() ?: 0)
        val least = if (fileKind(quality) == "mp3" || video == null && evenOut) parts / 10 else parts * 9 / 10
        listOfNotNull(video, sound, picture).forEach { it.delete() }
        return out.takeIf { done && it.length() > least } ?: run { out.delete(); null }
    }
}

/** An MP3 begins with its tags or with the eleven set bits of a frame. */
internal fun isMp3(file: File): Boolean = file.inputStream().use { s ->
    val b = ByteArray(3)
    s.read(b) == 3 && (String(b, Charsets.ISO_8859_1) == "ID3" || b[0] == 0xFF.toByte() && b[1].toInt() and 0xE0 == 0xE0 && b[1].toInt() and 0x06 != 0)
}

/** What a cover needs: no more than 1000 pixels, as JPEG. [n] is the picture's place among the pictures of the file. */
private fun coverArguments(n: Int) = listOf("-c:v:$n", "mjpeg", "-filter:v:$n", "scale='min(1000,iw)':-2", "-pix_fmt:v:$n", "yuvj420p", "-disposition:v:$n", "attached_pic")
private fun textArguments(title: String, artist: String, comment: String) = listOf("-metadata", "title=$title", "-metadata", "artist=$artist", "-metadata", "comment=$comment")

/** FFmpeg's arguments to put a picture stream and a sound stream into one MP4 as they are. */
internal fun videoArguments(video: String, sound: String, cover: String?, out: String, title: String, artist: String, comment: String): List<String> =
    listOf("-v", "error", "-y", "-i", video, "-i", sound) + (if (cover != null) listOf("-i", cover) else emptyList()) +
        listOf("-map", "0:v:0", "-map", "1:a:0") + (if (cover != null) listOf("-map", "2:v:0") else emptyList()) + listOf("-c", "copy") +
        (if (cover != null) coverArguments(1) else emptyList()) + textArguments(title, artist, comment) + listOf("-movflags", "+faststart", out)

/** FFmpeg's arguments to make a song file of a sound stream and a cover. */
internal fun songArguments(
    sound: String, picture: String?, out: String, quality: String, evenOut: Boolean, title: String, artist: String, comment: String,
    keep: Boolean = false,   // the sound is an MP3 and stays as it is
): List<String> = buildList {
    addAll(listOf("-v", "error", "-y", "-i", sound))
    if (picture != null) addAll(listOf("-i", picture))
    addAll(listOf("-map", "0:a:0"))
    if (picture != null) { addAll(listOf("-map", "1:v:0")); addAll(coverArguments(0)) }
    val mp3 = keep || fileKind(quality) == "mp3"
    addAll(if (keep && !evenOut) listOf("-c:a", "copy") else if (mp3) listOf("-c:a", "libmp3lame", "-b:a", "${if (keep) "192" else quality}k") else if (evenOut) listOf("-c:a", "aac", "-b:a", "192k") else listOf("-c:a", "copy"))
    if (mp3) addAll(listOf("-id3v2_version", "3"))
    if (evenOut) addAll(listOf("-ar", "48000", "-af", LOUDNESS))
    addAll(textArguments(title, artist, comment))
    if (!mp3) addAll(listOf("-movflags", "+faststart"))
    add(out)
}
