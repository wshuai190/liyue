package com.wshuai.liyue.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseTest {
    private fun track(title: String, artist: String = "", album: String? = null, folder: String? = null, ms: Long = 1_000, size: Long = 1) =
        BrowseTrack(title, artist, album, folder, ms, size)

    @Test fun recognisedSingerWinsOverTheTag() {
        val groups = browseGroups(listOf(track("周杰倫 - 晴天", "Some Uploader"), track("稻香", "周杰伦")), BrowseKind.ARTIST)
        assertEquals("周杰伦", groups.single().name)
        assertEquals(listOf(0, 1), groups.single().tracks)
    }

    @Test fun tagsDifferingInCaseAreOneArtist() {
        val groups = browseGroups(listOf(track("a", "daft punk"), track("b", "Daft Punk "), track("c", "Daft Punk - Topic")), BrowseKind.ARTIST)
        assertEquals("Daft Punk", groups.single().name)
        assertEquals(3, groups.single().tracks.size)
    }

    @Test fun blankAndUnknownArtistsShareOneGroup() {
        val groups = browseGroups(listOf(track("a"), track("b", " "), track("c", "<unknown>")), BrowseKind.ARTIST)
        assertEquals(UNKNOWN_ARTIST, groups.single().name)
        assertNull(artistNameOf("a", ""))
    }

    @Test fun sameAlbumNameByDifferentSingersStaysApart() {
        val groups = browseGroups(listOf(
            track("a", "Queen", "Greatest Hits"), track("b", "Abba", "Greatest Hits"), track("c", "Queen", "greatest hits"),
        ), BrowseKind.ALBUM)
        assertEquals(listOf("Queen" to listOf(0, 2), "Abba" to listOf(1)), groups.map { it.artist to it.tracks })
        assertEquals(2, groups.map { it.key }.toSet().size)
    }

    @Test fun tracksWithoutAnAlbumAreTogether() {
        val groups = browseGroups(listOf(track("a", "Queen"), track("b", "Abba", " ")), BrowseKind.ALBUM)
        assertEquals(UNKNOWN_ALBUM, groups.single().name)
        assertNull(groups.single().artist)
    }

    @Test fun foldersIncludeTheRoot() {
        val groups = browseGroups(listOf(track("a"), track("b", folder = "Rock"), track("c", folder = "Rock")), BrowseKind.FOLDER)
        assertEquals(listOf("Rock", ROOT_FOLDER), groups.map { it.name })
    }

    @Test fun coverIsTheLargestFileAndLengthsAddUp() {
        val group = browseGroups(listOf(track("a", ms = 1_000, size = 5), track("b", ms = 2_000, size = 9), track("c", ms = -1, size = 2)),
            BrowseKind.FOLDER).single()
        assertEquals(1, group.cover)
        assertEquals(3_000L, group.durationMs)
    }

    @Test fun mostTracksFirstThenByName() {
        val groups = browseGroups(listOf(track("a", folder = "B"), track("b", folder = "A"), track("c", folder = "C"), track("d", folder = "C")),
            BrowseKind.FOLDER)
        assertEquals(listOf("C", "A", "B"), groups.map { it.name })
        BrowseKind.entries.forEach { assertTrue(browseGroups(emptyList(), it).isEmpty()) }
    }
}
