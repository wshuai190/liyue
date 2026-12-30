package com.wshuai.liyue

import android.content.Context
import android.util.AtomicFile
import com.wshuai.liyue.player.SongId
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.sameSong
import com.wshuai.liyue.player.songIdOf
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

// What "随便听听" has already offered and what the listener never wants to hear again.

internal const val RADIO_MEMORY_SIZE = 500
internal const val RADIO_REPEAT_AFTER_MS = 30L * 24 * 60 * 60 * 1000
private const val RECENT_SEEDS = 3

enum class DislikeScope { SONG, SINGER }

/** [name] is a song's title or a singer's name; [page] is the page of a disliked song, else empty. */
data class RadioDislike(val scope: DislikeScope, val name: String, val page: String = "", val at: Long = 0)

/** One song the radio has played or queued. [page] is [MusicPage.identity]. */
internal data class RadioOffer(val page: String, val title: String, val at: Long) {
    val song: SongId by lazy(LazyThreadSafetyMode.PUBLICATION) { songIdOf(title, "") }
}

/** [seeds] are the latest search phrases, newest first. */
internal data class RadioMemory(
    val offers: List<RadioOffer> = emptyList(),
    val dislikes: List<RadioDislike> = emptyList(),
    val seeds: List<String> = emptyList(),
) {
    /** What was offered so recently that it must not come up again. */
    fun recent(now: Long): List<RadioOffer> = offers.filter { now - it.at < RADIO_REPEAT_AFTER_MS }
}

internal fun RadioMemory.withOffers(picks: List<MusicPage>, now: Long): RadioMemory {
    val pages = picks.map { it.identity }.toSet()
    return copy(offers = (offers.filterNot { it.page in pages } + picks.map { RadioOffer(it.identity, it.title, now) })
        .takeLast(RADIO_MEMORY_SIZE))
}

internal fun RadioMemory.withSeed(seed: String): RadioMemory =
    copy(seeds = (listOf(seed) + seeds.filterNot { it == seed }).take(RECENT_SEEDS))

private fun RadioDislike.sameAs(other: RadioDislike) = scope == other.scope && name == other.name && page == other.page

internal fun RadioMemory.withDislike(dislike: RadioDislike): RadioMemory =
    copy(dislikes = (dislikes.filterNot { it.sameAs(dislike) } + dislike).takeLast(RADIO_MEMORY_SIZE))

internal fun RadioMemory.withoutDislike(dislike: RadioDislike): RadioMemory =
    copy(dislikes = dislikes.filterNot { it.sameAs(dislike) })

/** Whether a dislike covers this page: another upload of the song, or any title naming the singer. */
internal fun disliked(title: String, page: String, dislikes: List<RadioDislike>): Boolean {
    if (dislikes.isEmpty()) return false
    val text = localSearchKey(title)
    val songs = mutableListOf<SongId>()
    for (d in dislikes) when (d.scope) {
        DislikeScope.SINGER -> if (d.name.isNotBlank() && localSearchKey(d.name) in text) return true
        DislikeScope.SONG -> {
            if (d.page.isNotEmpty() && d.page == page) return true
            songs += songIdOf(d.name, "")
        }
    }
    if (songs.isEmpty()) return false
    val full = songIdOf(title, "").full
    return songs.any { it.full.isNotEmpty() && it.full == full } || sameSong(title, "", songs)
}

internal fun encodeRadio(memory: RadioMemory): String = JSONObject()
    .put("offers", JSONArray().apply { memory.offers.forEach { put(JSONArray().put(it.page).put(it.title).put(it.at)) } })
    .put("dislikes", JSONArray().apply {
        memory.dislikes.forEach { put(JSONArray().put(it.scope.name).put(it.name).put(it.page).put(it.at)) }
    })
    .put("seeds", JSONArray(memory.seeds))
    .toString()

/** Damaged entries are left out; an unreadable file gives an empty memory. */
internal fun decodeRadio(raw: String): RadioMemory {
    val o = runCatching { JSONObject(raw) }.getOrNull() ?: return RadioMemory()
    fun <T : Any> rows(name: String, read: (JSONArray) -> T?): List<T> {
        val a = o.optJSONArray(name) ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let(read) }.takeLast(RADIO_MEMORY_SIZE)
    }
    fun JSONArray.text(i: Int) = (opt(i) as? String).orEmpty()
    val seeds = o.optJSONArray("seeds")
    return RadioMemory(
        offers = rows("offers") { a ->
            if (a.text(0).isEmpty() || a.optLong(2) <= 0) null else RadioOffer(a.text(0), a.text(1), a.optLong(2))
        },
        dislikes = rows("dislikes") { a ->
            val scope = DislikeScope.entries.firstOrNull { it.name == a.text(0) }
            if (scope == null || a.text(1).isBlank()) null else RadioDislike(scope, a.text(1), a.text(2), a.optLong(3))
        },
        seeds = if (seeds == null) emptyList()
            else (0 until seeds.length()).mapNotNull { (seeds.opt(it) as? String)?.ifBlank { null } }.take(RECENT_SEEDS),
    )
}

/** Keeps [RadioMemory] in one small file. Reads and writes the disk: call it off the main thread. */
internal object RadioStore {
    private var memory: RadioMemory? = null

    @Synchronized
    fun load(ctx: Context): RadioMemory = memory ?: run {
        val raw = runCatching { String(file(ctx).readFully(), Charsets.UTF_8) }.getOrDefault("")
        decodeRadio(raw).also { memory = it }
    }

    @Synchronized
    fun update(ctx: Context, change: (RadioMemory) -> RadioMemory): RadioMemory {
        val before = load(ctx)
        val next = change(before)
        if (next == before) return before
        memory = next
        runCatching {
            val file = file(ctx)
            val out = file.startWrite()
            try {
                out.write(encodeRadio(next).toByteArray())
                file.finishWrite(out)
            } catch (e: java.io.IOException) {
                file.failWrite(out)
                throw e
            }
        }.onFailure { android.util.Log.w("Radio", "Could not save the radio history", it) }
        return next
    }

    private fun file(ctx: Context) = AtomicFile(File(ctx.applicationContext.filesDir, "radio_history.json"))
}
