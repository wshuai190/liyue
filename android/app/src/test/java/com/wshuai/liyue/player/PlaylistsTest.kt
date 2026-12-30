package com.wshuai.liyue.player

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistsTest {
    private val a = TrackRef("晴天", "周杰伦", 269_000, 11)
    private val b = TrackRef("江南", "林俊杰", 267_000, 12)
    private val c = TrackRef("让酒", "刘宇宁", 200_000, 13)
    private val lists = listOf(Playlist("p", "古风", listOf(a, b, c)))

    @Test fun entrySurvivesNewIdsAndSmallLengthDifferences() {
        val index = RefIndex(listOf(b.copy(mediaId = 90), a.copy(mediaId = 91, durationMs = 270_500)))
        assertEquals(1, index.find(a))
        assertEquals(0, index.find(b))
        assertNull(index.find(c))
    }

    @Test fun reusedIdIsNotMistakenForTheSong() {
        assertNull(RefIndex(listOf(TrackRef("别的歌", "别人", 100_000, 11))).find(a))
    }

    @Test fun retaggedFileIsFoundByIdAndLength() {
        assertEquals(0, RefIndex(listOf(TrackRef("晴天 (Remastered)", "Jay", 269_000, 11))).find(a))
    }

    @Test fun sameFileThenClosestLengthWins() {
        val index = RefIndex(listOf(a.copy(durationMs = 275_000, mediaId = 1), a.copy(durationMs = 270_000, mediaId = 2)))
        assertEquals(1, index.find(a))
        assertEquals(0, index.find(a.copy(mediaId = 1)))
        assertNull(index.find(a.copy(durationMs = 400_000)))
    }

    @Test fun namesAreTrimmedAndUnique() {
        val two = createPlaylist(lists, "q", "  古风 ")
        assertEquals(listOf("古风", "古风 2"), two.map { it.name })
        assertEquals("新歌单", freeName(two, "  "))
        assertEquals("古风", renamePlaylist(two, "p", "古风").first().name)
        assertEquals(lists, renamePlaylist(lists, "p", " "))
        assertEquals(listOf("q"), deletePlaylist(two, "p").map { it.id })
    }

    @Test fun aSongIsAddedOnce() {
        assertEquals(lists, addToPlaylist(lists, "p", a.copy(mediaId = 99)))
        val d = TrackRef("新歌", "某人")
        assertEquals(listOf(a, b, c, d), addToPlaylist(lists, "p", d).single().entries)
    }

    @Test fun moveAndRemoveIgnoreStaleRows() {
        assertEquals(listOf(b, a, c), moveInPlaylist(lists, "p", 0, 1, a).single().entries)
        assertEquals(lists, moveInPlaylist(lists, "p", 0, -1, a))
        assertEquals(lists, moveInPlaylist(lists, "p", 0, 1, b))
        assertEquals(listOf(a, c), removeFromPlaylist(lists, "p", 1, b).single().entries)
        assertEquals(lists, removeFromPlaylist(lists, "p", 1, c))
        assertEquals(lists, removeFromPlaylist(lists, "p", 9, c))
    }

    @Test fun mergeJoinsByIdOrName() {
        val merged = mergePlaylists(listOf(Playlist("p", "古风", listOf(a))),
            listOf(Playlist("p", "改名", listOf(a, b)), Playlist("x", "古风", listOf(c)), Playlist("y", "新的", listOf(a))))
        assertEquals(listOf(Playlist("p", "古风", listOf(a, b, c)), Playlist("y", "新的", listOf(a))), merged)
    }

    @Test fun jsonRoundTripSkipsDamagedRows() {
        assertEquals(lists, playlistsFromJson(JSONArray(playlistsToJson(lists).toString())))
        val damaged = JSONArray("""[7,{"name":"no id"},{"id":"k","name":"n","tracks":[["晴天","周杰伦",269000,11],[],"x"]}]""")
        assertEquals(listOf(Playlist("k", "n", listOf(a))), playlistsFromJson(damaged))
    }
}
