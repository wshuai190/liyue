package com.wshuai.liyue.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayStatsTest {
    private val song = TrackRef("晴\n天", "周杰伦", 0, 11)
    private val saved = mutableListOf<PlayEvent>()
    private val tracker = PlayTracker { saved += it }

    @Test fun pausesAreNotCounted() {
        tracker.playing(song, 0, 5_000)
        tracker.duration(200_000)
        tracker.paused(10_000)
        tracker.playing(song, 60_000, 65_000)
        tracker.finish(80_000, ended = false)
        assertEquals(listOf(PlayEvent(song.copy(durationMs = 200_000), 5_000, 30_000, false)), saved)
    }

    @Test fun mostOfASongIsComplete() {
        tracker.playing(song, 0, 1)
        tracker.duration(100_000)
        tracker.finish(80_000, ended = false)
        assertTrue(saved.single().completed)
    }

    @Test fun momentarySkipsAndRepeatedFinishesSaveNothing() {
        tracker.playing(song, 0, 1)
        tracker.finish(500, ended = false)
        tracker.finish(9_000, ended = true)
        assertTrue(saved.isEmpty())
    }

    @Test fun eachRepeatIsItsOwnListen() {
        tracker.playing(song, 0, 1)
        tracker.finish(50_000, ended = true)
        tracker.playing(song, 50_000, 50_001)
        tracker.finish(52_000, ended = false)
        assertEquals(listOf(50_000L, 2_000L), saved.map { it.listenedMs })
        assertEquals(listOf(true, false), saved.map { it.heard })
    }

    @Test fun fileSurvivesAHalfWrittenLine() {
        val e = PlayEvent(song, 123, 40_000, true)
        val raw = encodeEvents(listOf(e)) + "\n[\"cut of" + encodeEvents(listOf(e.copy(at = 456, completed = false)))
        assertEquals(listOf(e, e.copy(at = 456, completed = false)), decodeEvents(raw))
        assertFalse(encodeEvents(listOf(e)).drop(1).contains('\n'))
    }

    @Test fun mergeDropsDuplicatesAndTheOldest() {
        fun at(t: Long) = PlayEvent(song, t, 40_000, true)
        assertEquals(listOf(1L, 2L, 3L), mergeEvents(listOf(at(1), at(3)), listOf(at(2), at(3))).map { it.at })
        assertEquals(listOf(2L, 3L), mergeEvents(listOf(at(1), at(3)), listOf(at(2)), max = 2).map { it.at })
    }
}
