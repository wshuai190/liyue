package com.wshuai.liyue.player

import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySortTest {
    private val rows = listOf(
        SortRow("《cherry》", "zed", durationMs = 100, sizeBytes = 30, dateAdded = 1),
        SortRow("apple", "", durationMs = 300, sizeBytes = 10, dateAdded = 3),
        SortRow("banana", "amy", durationMs = 200, sizeBytes = 20, dateAdded = 2),
        SortRow("apple", "amy", durationMs = 200, sizeBytes = 20, dateAdded = 4),
    )

    private fun order(sort: LibrarySort, plays: List<Int> = emptyList()) =
        sortedPositions(rows, sort, naturalOrder(), plays)

    @Test fun newestFirst() = assertEquals(listOf(3, 1, 2, 0), order(LibrarySort.ADDED))

    @Test fun titleIgnoresLeadingBrackets() = assertEquals(listOf(1, 3, 2, 0), order(LibrarySort.TITLE))

    @Test fun missingArtistComesLast() = assertEquals(listOf(3, 2, 0, 1), order(LibrarySort.ARTIST))

    @Test fun longestAndLargestFirstThenNewest() {
        assertEquals(listOf(1, 3, 2, 0), order(LibrarySort.DURATION))
        assertEquals(listOf(0, 3, 2, 1), order(LibrarySort.SIZE))
    }

    @Test fun mostPlayedFirstThenNewest() {
        assertEquals(listOf(2, 0, 3, 1), order(LibrarySort.PLAYS, listOf(2, 0, 5, 0)))
        assertEquals("no history yet", listOf(3, 1, 2, 0), order(LibrarySort.PLAYS))
    }

    @Test fun textComparatorIsUsed() = assertEquals(
        listOf(0, 2, 3, 1), sortedPositions(rows, LibrarySort.TITLE, reverseOrder()))

    @Test fun symbolOnlyNamesAndEmptyLibrary() {
        assertEquals(listOf(1, 0), sortedPositions(listOf(SortRow("b", ""), SortRow("!!", "")), LibrarySort.TITLE, naturalOrder()))
        assertEquals(emptyList<Int>(), sortedPositions(emptyList(), LibrarySort.TITLE, naturalOrder()))
    }

    @Test fun countsOnlyRealListens() {
        val library = listOf(TrackRef("a", "x", 200_000), TrackRef("b", "x", 200_000))
        fun play(title: String, ms: Long) = PlayEvent(TrackRef(title, "x", 201_000), 1_000, ms, false)
        assertEquals(listOf(2, 0), playCounts(library, listOf(play("a", 60_000), play("a", 60_000), play("b", 3_000), play("gone", 60_000))))
    }

    @Test fun unknownStoredNameFallsBack() {
        assertEquals(LibrarySort.SIZE, LibrarySort.of("SIZE"))
        assertEquals(LibrarySort.ADDED, LibrarySort.of("nope"))
        assertEquals(LibrarySort.ADDED, LibrarySort.of(null))
    }
}
