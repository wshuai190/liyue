package com.wshuai.liyue

import com.wshuai.liyue.player.localSearchKey
import org.json.JSONArray

// Recent searches and offline suggestions for the search tab. Nothing here touches the network.

internal const val MAX_HISTORY = 30
internal const val MAX_SUGGESTIONS = 8

/** A name that can be suggested, with its search key computed once instead of on every keystroke. */
internal class SuggestName(val text: String) {
    val key = historyKey(text)
}

internal data class Suggestion(val text: String, val fromHistory: Boolean)

private fun historyKey(text: String) = localSearchKey(text).trim()

/** Links are not worth suggesting again, so only plain text is remembered. */
internal fun isHistoryQuery(query: String): Boolean {
    val q = query.trim()
    return q.isNotEmpty() && "://" !in q && !q.startsWith("spotify:", ignoreCase = true)
}

/** Puts [query] first, replacing an equal older entry. */
internal fun addHistory(list: List<String>, query: String): List<String> =
    if (!isHistoryQuery(query)) list
    else (listOf(query.trim()) + removeHistory(list, query)).take(MAX_HISTORY)

internal fun removeHistory(list: List<String>, query: String): List<String> {
    val key = historyKey(query)
    return list.filter { historyKey(it) != key }
}

internal fun encodeHistory(list: List<String>): String = JSONArray(list).toString()

/** Missing or damaged data reads as an empty history. */
internal fun decodeHistory(raw: String?): List<String> {
    if (raw.isNullOrEmpty()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { array.opt(it) as? String }
    }.getOrDefault(emptyList()).filter(::isHistoryQuery).take(MAX_HISTORY)
}

/** Distinct names in the given order, ready for [suggest]. */
internal fun suggestNames(names: List<String>): List<SuggestName> =
    names.filter { it.isNotBlank() }.distinct().map { SuggestName(it.trim()) }.distinctBy { it.key }

/** Recent searches when nothing is typed; otherwise matches from history, then from [libraryNames]. */
internal fun suggest(
    typed: String, history: List<String>, libraryNames: List<SuggestName>, limit: Int = MAX_SUGGESTIONS,
): List<Suggestion> {
    val text = typed.trim()
    if (text.isEmpty()) return history.take(limit).map { Suggestion(it, true) }
    val key = historyKey(text)
    // The key turns some whole names into others ("jay chou"), so half-typed ones need the raw text too.
    fun matches(name: SuggestName) = key in name.key || name.text.contains(text, ignoreCase = true)
    val recent = history.asSequence().map(::SuggestName).map { it to true }
    return (recent + libraryNames.asSequence().map { it to false })
        .filter { matches(it.first) }
        .distinctBy { it.first.key }
        .take(limit)
        .map { Suggestion(it.first.text, it.second) }
        .toList()
}
