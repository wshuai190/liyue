package com.wshuai.liyue.player

import com.wshuai.liyue.tr

/** How the library list is ordered. The names are stored in the preferences, so keep them. */
internal enum class LibrarySort(private val zh: String, private val en: String) {
    ADDED("最近添加", "Recently added"), TITLE("歌名", "Title"), ARTIST("歌手", "Artist"),
    DURATION("时长", "Length"), SIZE("文件大小", "File size"), PLAYS("最常听", "Most played");

    val label get() = tr(zh, en)

    companion object {
        fun of(name: String?): LibrarySort = entries.firstOrNull { it.name == name } ?: ADDED
    }
}

/** The parts of a track that sorting looks at. */
internal data class SortRow(
    val title: String, val artist: String, val durationMs: Long = 0, val sizeBytes: Long = 0, val dateAdded: Long = 0,
)

internal fun LocalTrack.toSortRow() = SortRow(title, artist, durationMs, sizeBytes, dateAdded)

/** Video-style titles often start with 《, 【 or an emoji; those say nothing about the name. */
private fun sortText(s: String) = s.trimStart { !it.isLetterOrDigit() }.ifEmpty { s }

/**
 * [rows] in the wanted order, as positions in it. Newest, longest, largest and most played come
 * first; songs without an artist come last. Ties fall back to the newest. [text] compares names,
 * [plays] runs parallel to [rows] and is only needed for [LibrarySort.PLAYS].
 */
internal fun sortedPositions(
    rows: List<SortRow>, sort: LibrarySort, text: Comparator<String>, plays: List<Int> = emptyList(),
): List<Int> {
    val titles = rows.map { sortText(it.title) }
    val artists = rows.map { sortText(it.artist) }
    val newest = compareByDescending<Int> { rows[it].dateAdded }
    val byTitle = Comparator<Int> { a, b -> text.compare(titles[a], titles[b]) }
    val byArtist = Comparator<Int> { a, b -> text.compare(artists[a], artists[b]) }
    val order: Comparator<Int> = when (sort) {
        LibrarySort.ADDED -> newest
        LibrarySort.TITLE -> byTitle.then(byArtist).then(newest)
        LibrarySort.ARTIST -> compareBy<Int> { rows[it].artist.isBlank() }.then(byArtist).then(byTitle).then(newest)
        LibrarySort.DURATION -> compareByDescending<Int> { rows[it].durationMs }.then(newest)
        LibrarySort.SIZE -> compareByDescending<Int> { rows[it].sizeBytes }.then(newest)
        LibrarySort.PLAYS -> compareByDescending<Int> { plays.getOrElse(it) { 0 } }.then(newest)
    }
    return rows.indices.sortedWith(order)
}

/** How often each song of [library] was heard. Short skips do not count, see [PlayEvent.heard]. */
internal fun playCounts(library: List<TrackRef>, events: List<PlayEvent>): List<Int> {
    val index = RefIndex(library)
    val counts = IntArray(library.size)
    events.filter { it.heard }.groupingBy { it.track }.eachCount().forEach { (ref, n) ->
        index.matches(ref).forEach { counts[it] += n }
    }
    return counts.toList()
}
