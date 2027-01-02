package com.wshuai.liyue

import com.mpatric.mp3agic.ID3v24Tag
import com.mpatric.mp3agic.Mp3File
import com.wshuai.liyue.player.lyricQuery
import com.wshuai.liyue.player.singerOf
import com.wshuai.liyue.player.toSimplified
import com.wshuai.liyue.player.workOf
import java.io.File
import java.text.Normalizer

// What a finished download is called. No Android classes here: the desktop app compiles this file too.

/** Tags to write into a finished download. Null fields stay as yt-dlp wrote them. */
internal data class CleanTags(val title: String, val artist: String?, val album: String?, val comment: String?)

private val hanChar = Regex("\\p{IsHan}")
// Words that stand where a singer's name usually does: "【新歌】《…》".
private val notASinger = Regex("新歌|首发|首播|歌曲|音乐|频道|循环|热门|推荐|完整|动态|国风|古风|中字|字幕|超清|经典|神曲|上线|发布")
private val keptVariants = setOf("伴奏", "现场")

/**
 * Song, singer and show read from a video title, or null when the title does not clearly name a
 * song and its singer; then the tags are better left alone. A cover is left alone too, because
 * the name in its title is usually the original singer's.
 */
internal fun cleanTagsFor(title: String, artist: String): CleanTags? {
    val variant = versionHint(title)
    if (variant == "翻唱" || variant == "合集") return null
    val (song, singer) = lyricQuery(title, artist)
    // lyricQuery cuts at 60 characters: something that long is a sentence, not a name.
    if (song.length >= 60 || (song.length < 2 && !hanChar.containsMatchIn(song))) return null
    if (singer.isBlank() || singer == song) return null
    if (singerOf(title, artist) == null && notASinger.containsMatchIn(singer)) return null
    // A live or backing version keeps saying so; brackets are ignored when the song is looked up.
    val suffix = if (variant in keptVariants) "（$variant）" else ""
    return CleanTags(
        title = originalSpelling(song, title) + suffix,
        // Chinese names stay in their normalised form so that one singer is one group.
        artist = if (hanChar.containsMatchIn(singer)) singer else originalSpelling(singer, "$artist $title"),
        album = workOf(title),
        comment = title,
    )
}

/** [found] comes from a lower-cased, simplified copy of [source]; returns it as [source] spells it. */
private fun originalSpelling(found: String, source: String): String {
    val text = Normalizer.normalize(source, Normalizer.Form.NFKC)
    val at = toSimplified(text).indexOf(found, ignoreCase = true)
    return if (at < 0) found else text.substring(at, at + found.length)
}

/** The tags a track should get: Spotify's own data, else what its video title clearly says. */
internal fun tagsFor(track: Track): CleanTags? = when (track.source) {
    Source.SPOTIFY, Source.NAMED -> CleanTags(track.title, track.artist.takeIf { it.isNotBlank() }, track.album, null)
    Source.YOUTUBE -> cleanTagsFor(track.title, track.artist)
    Source.ARCHIVE -> null
}

/** A copy of [file] with [tags]; [file] itself when that does not work out, cover included. */
internal fun writeTags(file: File, tags: CleanTags): File = try {
    val mp3 = Mp3File(file.path)
    val tag = if (mp3.hasId3v2Tag()) mp3.id3v2Tag else ID3v24Tag().also { mp3.id3v2Tag = it }
    val cover = tag.albumImage
    tag.title = tags.title
    tags.artist?.let { tag.artist = it }
    tags.album?.let { tag.album = it }
    tags.comment?.let { tag.comment = it }
    // ID3v1 cannot hold Chinese and would keep the old values.
    if (mp3.hasId3v1Tag()) mp3.removeId3v1Tag()
    val out = File(file.parentFile, "tagged.mp3")
    mp3.save(out.path)
    val saved = Mp3File(out.path)
    val whole = saved.frameCount == mp3.frameCount && (cover == null || cover.contentEquals(saved.id3v2Tag?.albumImage))
    if (whole) out else file
} catch (e: Exception) {
    file
}
