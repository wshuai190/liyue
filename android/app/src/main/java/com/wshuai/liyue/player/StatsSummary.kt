package com.wshuai.liyue.player

import com.wshuai.liyue.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Listening statistics worked out of the play history. Pure, so it can be unit-tested.

/** Whole calendar days: "7 days" is today and the six days before it. */
internal enum class StatsPeriod(private val zh: String, private val en: String) {
    WEEK("最近 7 天", "7 days"), MONTH("最近 30 天", "30 days"), YEAR("今年", "This year"), ALL("全部", "All");

    val label get() = tr(zh, en)

    /** Null when the period has no beginning. */
    fun firstDay(today: LocalDate): LocalDate? = when (this) {
        WEEK -> today.minusDays(6)
        MONTH -> today.minusDays(29)
        YEAR -> today.withDayOfYear(1)
        ALL -> null
    }
}

internal data class RankedSong(val track: TrackRef, val completed: Int, val plays: Int, val listenedMs: Long)
internal data class RankedName(val name: String, val plays: Int, val listenedMs: Long)
internal data class DayTotal(val day: LocalDate, val listenedMs: Long)

/**
 * [listenedMs], [byHour], [byWeekday] and [longestDay] count all listening; everything that counts
 * plays or ranks leaves out short skips, see [PlayEvent.heard].
 */
internal data class StatsSummary(
    val listenedMs: Long,
    val plays: Int,
    val songs: Int,
    val topSongs: List<RankedSong>,
    val topSingers: List<RankedName>,
    val topWorks: List<RankedName>,
    /** 24 values in ms. A listen belongs to the hour it began in. */
    val byHour: List<Long>,
    /** 7 values in ms, Monday first. */
    val byWeekday: List<Long>,
    /** The most recent one when several are equally long. */
    val longestDay: DayTotal?,
    /** Days in a row with a play, up to today, or up to yesterday while today has none. Ignores the period. */
    val streak: Int,
)

/**
 * Gives each event the current name of its song, so that listens from before a title was cleaned
 * up count for the same song. Events of songs no longer in [library] stay as they are.
 */
internal fun withCurrentNames(events: List<PlayEvent>, library: List<TrackRef>): List<PlayEvent> {
    val index = RefIndex(library)
    val current = HashMap<TrackRef, TrackRef>()
    return events.map { e -> e.copy(track = current.getOrPut(e.track) { index.find(e.track)?.let { library[it] } ?: e.track }) }
}

/** [albumOf] helps to recognise the show of a song whose title does not name it. */
internal fun summarize(
    events: List<PlayEvent>, period: StatsPeriod, now: Long, zone: ZoneId, top: Int = 10,
    albumOf: (TrackRef) -> String? = { null },
): StatsSummary {
    fun time(at: Long) = Instant.ofEpochMilli(at).atZone(zone)
    val today = time(now).toLocalDate()
    val from = period.firstDay(today)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
    val inPeriod = events.filter { it.at >= from }

    val byHour = LongArray(24)
    val byWeekday = LongArray(7)
    val byDay = HashMap<LocalDate, Long>()
    inPeriod.forEach { e ->
        val t = time(e.at)
        byHour[t.hour] += e.listenedMs
        byWeekday[t.dayOfWeek.value - 1] += e.listenedMs
        byDay.merge(t.toLocalDate(), e.listenedMs, Long::plus)
    }

    val heard = inPeriod.filter { it.heard }
    val songs = heard.groupBy { it.track.nameKey }.values.map { list ->
        RankedSong(list.maxBy { it.at }.track, list.count { it.completed }, list.size, list.sumOf { it.listenedMs })
    }.sortedWith(compareBy({ -it.completed }, { -it.listenedMs }, { it.track.nameKey }))

    fun rank(nameOf: (TrackRef) -> String?): List<RankedName> = songs
        .mapNotNull { song -> nameOf(song.track)?.let { it to song } }
        .groupBy({ localSearchKey(it.first).trim() }, { it })
        .values.map { list -> RankedName(list.first().first, list.sumOf { it.second.plays }, list.sumOf { it.second.listenedMs }) }
        .sortedWith(compareBy({ -it.plays }, { -it.listenedMs }, { it.name }))
        .take(top)

    return StatsSummary(
        listenedMs = inPeriod.sumOf { it.listenedMs },
        plays = heard.size,
        songs = songs.size,
        topSongs = songs.take(top),
        topSingers = rank { artistNameOf(it.title, it.artist) },
        topWorks = rank { workOf(it.title, albumOf(it)) },
        byHour = byHour.toList(),
        byWeekday = byWeekday.toList(),
        longestDay = byDay.entries.filter { it.value > 0 }
            .maxWithOrNull(compareBy({ it.value }, { it.key }))?.let { DayTotal(it.key, it.value) },
        streak = streakOf(events.filter { it.heard }.map { time(it.at).toLocalDate() }.toSet(), today),
    )
}

private fun streakOf(days: Set<LocalDate>, today: LocalDate): Int {
    var day = if (today in days) today else today.minusDays(1)
    var count = 0
    while (day in days) {
        count++
        day = day.minusDays(1)
    }
    return count
}
