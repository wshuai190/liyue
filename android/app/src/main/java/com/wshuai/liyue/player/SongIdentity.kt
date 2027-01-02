package com.wshuai.liyue.player

/**
 * What a recording is of: the song, who sings it and the show it belongs to, all normalised.
 * [full] is the whole title, used when nothing else tells two recordings apart.
 */
data class SongId(val song: String, val singer: String, val work: String?, val full: String = "", val variant: String? = null)

private val otherVersions = setOf("现场", "伴奏", "翻唱", "改编", "合集")
private fun squash(s: String) = localSearchKey(s).replace(SEPARATORS, "")

/** Identity of a track from its (often messy, video-style) title and artist tag. */
internal fun songIdOf(title: String, artist: String): SongId {
    val (song, singer) = lyricQuery(title, artist)
    // Lyric videos and MVs are the song itself; live, backing, cover and reworked cuts are not.
    val variant = com.wshuai.liyue.versionHint(title)?.takeIf { it in otherVersions }
    return SongId(squash(song), squash(singer), workOf(title), squash(title), variant)
}

private fun sameSinger(a: String, b: String) = a == b || (a.length >= 2 && a in b) || (b.length >= 2 && b in a)

/**
 * Whether a candidate is another copy of a song already known. Different uploads of one song
 * have different titles, so exact title comparison is not enough; but a shared song name alone
 * is not enough either, since different songs can share a name:
 * - same song name and the same singer, or the singer known on one side only;
 * - same song name with no singer known on either side only when the whole titles are equal or
 *   both belong to the same show;
 * - a known song's name inside the candidate's title together with its singer or its show.
 */
internal fun sameSong(title: String, artist: String, known: Collection<SongId>): Boolean = sameSong(songIdOf(title, artist), title, artist, known)

private fun sameSong(cand: SongId, title: String, artist: String, known: Collection<SongId>): Boolean {
    var text = squash("$title $artist")
    cand.work?.let { text = text.replace(squash(it), " ") }
    return known.any { k ->
        if (k.song.length < 2 || k.variant != cand.variant) return@any false
        val neither = k.singer.isEmpty() && cand.singer.isEmpty()
        val singersAgree = k.singer.isEmpty() || cand.singer.isEmpty() || sameSinger(k.singer, cand.singer)
        if (k.song == cand.song) {
            return@any if (neither) k.full == cand.full || (k.work != null && k.work == cand.work) else singersAgree
        }
        // The known song named inside a longer title, anchored by its singer or its show.
        k.song in text && ((k.singer.isNotEmpty() && k.singer in text && singersAgree) ||
            (k.work != null && k.work == cand.work && singersAgree))
    }
}

/**
 * Indexes of the extra copies in a library: for each song the largest file is kept and every
 * other copy is returned. [items] are (title, artist, size in bytes).
 */
internal fun duplicateIndexes(items: List<Triple<String, String, Long>>): Set<Int> {
    val kept = mutableListOf<SongId>()
    val extra = linkedSetOf<Int>()
    for (i in items.indices.sortedByDescending { items[it].third }) {
        val (title, artist, _) = items[i]
        val id = songIdOf(title, artist)
        if (sameSong(id, title, artist, kept)) extra += i else kept += id
    }
    return extra
}
