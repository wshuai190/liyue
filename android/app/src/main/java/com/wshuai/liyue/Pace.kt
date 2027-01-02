package com.wshuai.liyue

/**
 * Spreads the questions of a long download over time. YouTube lets a visitor look at some three hundred videos an
 * hour and turns away networks that want more than that, so the more were asked for lately, the longer the pauses get.
 */
internal class Pace(private val clock: () -> Long = System::currentTimeMillis) {
    private val lately = ArrayDeque<Long>()
    private var next = 0L

    /** Takes the next turn and says in how many milliseconds it comes. */
    @Synchronized fun turn(): Long {
        val now = clock()
        while (lately.isNotEmpty() && lately.first() < now - HOUR) lately.removeFirst()
        val at = maxOf(now, next)
        next = at + pause(lately.size)
        lately += at
        return at - now
    }

    /** Counts a song the listener is waiting for; that one never waits. */
    @Synchronized fun count() { lately += clock() }

    companion object {
        private const val HOUR = 3_600_000L
        internal fun pause(lately: Int): Long = when {
            lately < 30 -> 3_000L
            lately < 100 -> 8_000L
            else -> 15_000L
        }
        val youTube = Pace()
    }
}
