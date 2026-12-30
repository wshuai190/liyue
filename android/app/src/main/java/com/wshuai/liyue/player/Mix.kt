package com.wshuai.liyue.player

internal fun rankMix(
    ids: List<Long>,
    artist: Map<Long, String>,
    favorites: Set<Long>,
    recent: List<Long>, // newest first
): List<Long> {
    fun key(id: Long) = artist[id]?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    // Artist affinity: favorites weigh 3 each; history decays with age.
    val affinity = HashMap<String, Double>()
    favorites.forEach { id -> key(id)?.let { affinity.merge(it, 3.0, Double::plus) } }
    recent.forEachIndexed { i, id -> key(id)?.let { affinity.merge(it, 2.0 / (1 + i), Double::plus) } }

    // First (newest) position of each track in history.
    val lastPlayed = HashMap<Long, Int>()
    recent.forEachIndexed { i, id -> lastPlayed.putIfAbsent(id, i) }

    fun score(id: Long): Double {
        val boost = key(id)?.let { affinity[it] } ?: 0.0   // unknown artist: neutral, never penalized
        val fav = if (id in favorites) 1.0 else 0.0
        val repeat = lastPlayed[id]?.let { 10.0 / (1 + it) } ?: 0.0 // newest repeat hurts most
        return boost + fav - repeat
    }

    // distinct() keeps first occurrence; sortedByDescending is stable, so ties keep input order.
    return ids.distinct().map { it to score(it) }.sortedByDescending { it.second }.map { it.first }
}
