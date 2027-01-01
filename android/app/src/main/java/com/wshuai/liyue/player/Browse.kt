package com.wshuai.liyue.player

import com.wshuai.liyue.tr
import java.text.Collator
import java.util.Locale

// The library arranged by singer, album or folder, for the browse page. Pure, so it can be unit-tested.

internal enum class BrowseKind(private val zh: String, private val en: String) {
    ARTIST("歌手", "Artists"), ALBUM("专辑", "Albums"), FOLDER("文件夹", "Folders");

    val label get() = tr(zh, en)
}

internal const val UNKNOWN_ARTIST = "未知歌手"
internal const val UNKNOWN_ALBUM = "未知专辑"
internal const val ROOT_FOLDER = "根目录"

/** The part of a library track that browsing needs. */
internal data class BrowseTrack(
    val title: String, val artist: String, val album: String?, val folder: String?, val durationMs: Long, val sizeBytes: Long,
)

/**
 * One singer, album or folder. [tracks] are positions in the list given to [browseGroups], in its order;
 * [cover] is the one with the largest file. [artist] is only set for albums. [key] is unique within a kind.
 */
internal data class BrowseGroup(
    val key: String, val name: String, val artist: String?, val tracks: List<Int>, val durationMs: Long, val cover: Int,
)

private val topicSuffix = Regex("(?i)\\s+-\\s+topic$")
private val uploaderWords = Regex(
    "频道|官方|唱片|字幕组|工作室|搬运|歌词|卫视|(音乐|娱乐|动漫)$|" +
        "\\b(official|channel|records|lyrics|entertainment|studios?)\\b|vevo$|\\b(music|tv)$")

/**
 * Who sings a track: a known singer, else the artist tag. When the tag reads like an uploader
 * ("XX官方频道") a singer named in the title is preferred. Null when nothing is known.
 */
internal fun artistNameOf(title: String, artist: String): String? {
    singerOf(title, artist)?.let { return it }
    val tag = artist.trim().replace(topicSuffix, "").trim()
    if (tag.isEmpty() || tag.equals("<unknown>", ignoreCase = true)) return null
    val key = localSearchKey(tag)
    if (!uploaderWords.containsMatchIn(key)) return tag
    return lyricQuery(title, artist).second.trim().takeIf { it.isNotEmpty() && it != key } ?: tag
}

private class Label(val key: String, val name: String, val artist: String? = null)

private fun nameKeyOf(name: String) = localSearchKey(name).trim()

private fun labelOf(track: BrowseTrack, kind: BrowseKind): Label = when (kind) {
    BrowseKind.ARTIST -> artistNameOf(track.title, track.artist)?.let { Label(nameKeyOf(it), it) } ?: Label("", UNKNOWN_ARTIST)
    BrowseKind.ALBUM -> {
        val album = track.album?.trim().orEmpty()
        if (album.isEmpty() || album.equals("<unknown>", ignoreCase = true)) Label("", UNKNOWN_ALBUM) else {
            // Two albums can share a name, so the singer is part of what makes an album.
            val artist = artistNameOf(track.title, track.artist) ?: UNKNOWN_ARTIST
            Label(nameKeyOf(album) + "\n" + nameKeyOf(artist), album, artist)
        }
    }
    BrowseKind.FOLDER -> track.folder?.takeIf { it.isNotBlank() }?.let { Label(it, it) } ?: Label("", ROOT_FOLDER)
}

/** Every track is in exactly one group. Groups with the most tracks come first, then by name. */
internal fun browseGroups(tracks: List<BrowseTrack>, kind: BrowseKind): List<BrowseGroup> {
    val labels = tracks.map { labelOf(it, kind) }
    val collator = Collator.getInstance(Locale.CHINA)
    return tracks.indices.groupBy { labels[it].key }.map { (key, positions) ->
        // Names read out of titles are lower case; a spelling with capitals comes from a tag.
        val label = positions.map { labels[it] }.let { all -> all.firstOrNull { l -> l.name.any(Char::isUpperCase) } ?: all.first() }
        BrowseGroup(key, label.name, label.artist, positions, positions.sumOf { tracks[it].durationMs.coerceAtLeast(0) },
            positions.maxBy { tracks[it].sizeBytes })
    }.sortedWith { a, b ->
        b.tracks.size.compareTo(a.tracks.size).takeIf { it != 0 }
            ?: collator.compare(a.name, b.name).takeIf { it != 0 }
            ?: a.key.compareTo(b.key)
    }
}
