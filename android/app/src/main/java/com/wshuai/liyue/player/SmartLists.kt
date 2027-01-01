package com.wshuai.liyue.player

import com.wshuai.liyue.tr

internal enum class SmartKind(private val zh: String, private val en: String) {
    ADDED("最近添加", "Recently added"), MOST("最常听", "Most played"), RECENT("最近播放", "Recently played"),
    FORGOTTEN("很久没听", "Not played lately"), NEVER("从没听过", "Never played");

    val label get() = tr(zh, en)
}

private const val SMART_LIMIT = 100
private const val FORGOTTEN_AFTER_MS = 30L * 24 * 60 * 60 * 1000

/**
 * Playlists that fill themselves. [dateAdded] runs parallel to [library]; the results are positions
 * in [library]. Short skips are ignored throughout, see [PlayEvent.heard].
 */
internal fun smartLists(
    library: List<TrackRef>, dateAdded: List<Long>, events: List<PlayEvent>, now: Long,
): Map<SmartKind, List<Int>> {
    val index = RefIndex(library)
    val plays = IntArray(library.size)
    val last = LongArray(library.size)
    events.filter { it.heard }.groupBy { it.track }.forEach { (ref, list) ->
        // A second copy of a song counts as heard too; it should not turn up under "never".
        index.matches(ref).forEach { i ->
            plays[i] += list.size
            last[i] = maxOf(last[i], list.maxOf { it.at })
        }
    }
    val all = library.indices.toList()
    val (heard, never) = all.partition { plays[it] > 0 }
    fun List<Int>.top() = distinctBy { library[it].key }.take(SMART_LIMIT)
    val newest = all.sortedByDescending { dateAdded.getOrElse(it) { 0L } }
    return mapOf(
        SmartKind.ADDED to newest.take(SMART_LIMIT),
        SmartKind.MOST to heard.sortedWith(compareBy({ -plays[it] }, { -last[it] })).top(),
        SmartKind.RECENT to heard.sortedByDescending { last[it] }.top(),
        SmartKind.FORGOTTEN to heard.filter { now - last[it] > FORGOTTEN_AFTER_MS }.sortedBy { last[it] },
        SmartKind.NEVER to never.toSet().let { set -> newest.filter { it in set } },
    )
}
