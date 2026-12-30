package com.wshuai.liyue.player

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsSummaryTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    // A Wednesday.
    private val now = at("2026-07-15T20:00")

    private fun at(local: String) = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()
    private fun play(title: String, local: String, ms: Long = 60_000, done: Boolean = true, artist: String = "Queen") =
        PlayEvent(TrackRef(title, artist), at(local), ms, done)
    private fun sum(events: List<PlayEvent>, period: StatsPeriod = StatsPeriod.ALL) = summarize(events, period, now, zone)

    @Test fun nothingPlayedYet() {
        val s = sum(emptyList())
        assertEquals(0L, s.listenedMs)
        assertEquals(0, s.streak)
        assertNull(s.longestDay)
        assertTrue(s.topSongs.isEmpty())
        assertEquals(24, s.byHour.size)
        assertEquals(7, s.byWeekday.size)
    }

    @Test fun periodsStartAtLocalMidnight() {
        val events = listOf(play("a", "2025-12-31T23:59"), play("b", "2026-01-01T00:00"), play("c", "2026-06-15T23:59"),
            play("d", "2026-06-16T00:00"), play("e", "2026-07-08T23:59"), play("f", "2026-07-09T00:00"))
        assertEquals(listOf(1, 3, 5, 6), StatsPeriod.entries.map { sum(events, it).plays })
    }

    @Test fun shortSkipsAddTimeButAreNotPlays() {
        val s = sum(listOf(play("a", "2026-07-15T10:00"), play("b", "2026-07-15T10:05", ms = 5_000, done = false)))
        assertEquals(65_000L, s.listenedMs)
        assertEquals(1, s.plays)
        assertEquals(1, s.songs)
    }

    @Test fun songsRankByCompletedPlaysThenTime() {
        val s = sum(listOf(
            play("long", "2026-07-15T08:00", ms = 900_000, done = false),
            play("twice", "2026-07-15T09:00"), play("Twice", "2026-07-15T09:10"),
            play("once", "2026-07-15T10:00", ms = 70_000), play("once short", "2026-07-15T11:00", ms = 60_000),
        ))
        assertEquals(listOf("Twice", "once", "once short", "long"), s.topSongs.map { it.track.title })
        assertEquals(RankedSong(TrackRef("Twice", "Queen"), 2, 2, 120_000), s.topSongs.first())
    }

    @Test fun singersAndWorks() {
        val s = summarize(listOf(
            play("周杰倫 晴天", "2026-07-15T08:00", artist = "uploader"), play("稻香", "2026-07-15T09:00", artist = "周杰伦"),
            play("不凡", "2026-07-15T10:00", artist = "Someone"), play("x", "2026-07-15T11:00", artist = ""),
        ), StatsPeriod.ALL, now, zone, albumOf = { if (it.title == "不凡") "凡人修仙传" else null })
        assertEquals(listOf("周杰伦" to 2, "Someone" to 1), s.topSingers.map { it.name to it.plays })
        assertEquals(listOf(RankedName("凡人修仙传", 1, 60_000)), s.topWorks)
    }

    @Test fun hoursWeekdaysAndLongestDayUseTheZone() {
        val s = sum(listOf(play("a", "2026-07-13T00:30"), play("b", "2026-07-15T23:10"), play("c", "2026-07-15T23:20")))
        assertEquals(60_000L, s.byHour[0])
        assertEquals(120_000L, s.byHour[23])
        assertEquals(listOf(60_000L, 0L, 120_000L, 0L, 0L, 0L, 0L), s.byWeekday)
        assertEquals(DayTotal(LocalDate.of(2026, 7, 15), 120_000), s.longestDay)
    }

    @Test fun streakSurvivesUntilTheEndOfToday() {
        val before = listOf(play("a", "2026-07-11T10:00"), play("a", "2026-07-13T10:00"), play("a", "2026-07-14T10:00"))
        assertEquals(2, sum(before).streak)
        assertEquals(3, sum(before + play("a", "2026-07-15T10:00")).streak)
        assertEquals(0, sum(before.take(2)).streak)
    }

    @Test fun listensFromBeforeARenameCountForTheSameSong() {
        val old = PlayEvent(TrackRef("晴天 官方MV", "uploader", 200_000, 7), at("2026-07-14T10:00"), 200_000, true)
        val new = PlayEvent(TrackRef("晴天", "周杰伦", 200_000, 7), at("2026-07-15T10:00"), 200_000, true)
        val gone = play("gone", "2026-07-15T11:00")
        val events = withCurrentNames(listOf(old, new, gone), listOf(TrackRef("晴天", "周杰伦", 200_000, 7)))
        assertEquals(listOf("晴天", "晴天", "gone"), events.map { it.track.title })
        assertEquals(2, sum(events).topSongs.first().completed)
    }
}
