package com.wshuai.liyue.player

import android.content.Context
import com.wshuai.liyue.I18n
import com.wshuai.liyue.ai.inInterfaceLanguage
import com.wshuai.liyue.ai.translateLyrics
import com.wshuai.liyue.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** One lyric line. [timeMs] is -1 for plain lyrics without timing. */
data class LyricLine(val timeMs: Long, val text: String, val translation: String? = null)

private val stamp = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
private val wordStamp = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")
private val manyBlanks = Regex(" {2,}")
private val offsetTag = Regex("(?im)^\\s*\\[offset:\\s*([+-]?\\d{1,6})\\s*]")

/**
 * Parses LRC text. Lines may carry several time stamps; text without stamps becomes plain lines.
 * Word-level tags are removed, a positive [offset:] shows lines earlier, and the credits at the
 * start are dropped.
 */
internal fun parseLrc(raw: String): List<LyricLine> {
    val offset = offsetTag.find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val timed = mutableListOf<LyricLine>()
    val plain = mutableListOf<LyricLine>()
    for (line in raw.removePrefix("\uFEFF").lineSequence()) {
        val stamps = stamp.findAll(line).toList()
        var text = line.replace(stamp, "")
        if (wordStamp.containsMatchIn(text)) text = text.replace(wordStamp, "").replace(manyBlanks, " ")
        text = text.trim()
        if (stamps.isEmpty()) {
            if (text.isNotEmpty() && !text.startsWith("[")) plain += LyricLine(-1, text)
            continue
        }
        if (text.isEmpty()) continue
        for (m in stamps) {
            val (min, sec, frac) = m.destructured
            val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
            timed += LyricLine((min.toLong() * 60_000 + sec.toLong() * 1000 + ms - offset).coerceAtLeast(0), text)
        }
    }
    return dropCredits(if (timed.isNotEmpty()) timed.sortedBy { it.timeMs } else plain)
}

private val creditWord = Regex("作词|填词|作曲|谱曲|词曲|编曲|改编|制作|监制|出品|发行|混音|母带|录音|配唱|和声|和音|合声|吉他|贝斯|鼓|钢琴|键盘|弦乐|二胡|古筝|琵琶|笛子|原唱|演唱|歌手|版权|企划|统筹|策划|词|曲")
private val creditFiller = Regex("工程师|工作室|人员|公司|助理|指导|执行|编写|演奏|设计|音乐|总|师|人|室|手|者|棚|方")
private val englishCredit = Regex("(lyrics?|lyricist|music|compos(er|ed)|written|produc(er|ed)|arrang(er|ed|ement)|mix(ed|ing)|master(ed|ing)|vocals?|artist|singer|op|sp|isrc)( by)?")

// "男：…", "合：…": who sings a line in a duet, which is lyrics.
private val partLabel = Regex("^(男|女|合|男女|女男|合唱|独白|旁白|rap|all|[a-z])\\s*[:：]", RegexOption.IGNORE_CASE)
private val headerLine = Regex("[\\p{IsHan}A-Za-z0-9 /&.()（）]{1,16}\\s*[:：]\\s*\\S.*")

/** "作词 : 某某", "Produced by: X": who made the song, not something that is sung. */
internal fun isCreditLine(text: String): Boolean {
    val label = text.replace('：', ':').substringBefore(':', "").trim()
    if (label.length !in 1..40) return false
    val key = localSearchKey(label).trim()
    if (englishCredit.matches(key)) return true
    // Every Chinese character of the label must belong to a credit, so "他谱的曲子说：…" stays.
    return creditWord.containsMatchIn(key) && !han.containsMatchIn(key.replace(creditWord, "").replace(creditFiller, ""))
}

/** Removes the credits at the start, with a "song - singer" line directly above them. */
internal fun dropCredits(lines: List<LyricLine>): List<LyricLine> {
    var n = 0
    if (lines.size > 1 && " - " in lines[0].text && isCreditLine(lines[1].text)) n = 1
    while (n < lines.size && isCreditLine(lines[n].text)) n++
    // Once the credits have begun, any further "短标签 : 值" line directly below them is one too
    // (音乐总监, OP, 录音室…), whatever the label says.
    if (n > 0) while (n < lines.size && n < 40 && headerLine.matches(lines[n].text.trim()) && !partLabel.containsMatchIn(lines[n].text.trim())) n++
    return lines.drop(n)
}

/** Adds the translated line with the same time stamp (300 ms tolerance) to each original line. */
internal fun mergeTranslation(lines: List<LyricLine>, translated: List<LyricLine>): List<LyricLine> {
    val byTime = TreeMap<Long, String>()
    translated.forEach { if (it.timeMs >= 0) byTime[it.timeMs] = it.text }
    if (byTime.isEmpty()) return lines
    return lines.map { line ->
        if (line.timeMs < 0) return@map line
        val near = listOfNotNull(byTime.floorEntry(line.timeMs), byTime.ceilingEntry(line.timeMs))
            .minByOrNull { abs(it.key - line.timeMs) }?.takeIf { abs(it.key - line.timeMs) <= 300 }
        line.withTranslation(near?.value)
    }
}

/** Ignores a "translation" that is empty, a "//" placeholder or the line itself. */
private fun LyricLine.withTranslation(text: String?): LyricLine {
    val t = text?.trim().orEmpty()
    return if (t.isEmpty() || t == "//" || t == this.text) this else copy(translation = t)
}

// ---- Following the music ----

/** Player position now: the last reported one plus the time since, never far past the last report. */
internal fun estimatePosition(reportedMs: Long, sinceMs: Long, playing: Boolean, durationMs: Long): Long {
    if (!playing) return reportedMs
    val now = reportedMs + sinceMs.coerceIn(0L, MAX_GUESS_MS)
    return if (durationMs > 0) now.coerceAtMost(durationMs) else now
}
internal const val MAX_GUESS_MS = 1_500L

/** [activeLine], but a report slightly behind the estimate does not make the highlight jump back. */
internal fun steadyLine(lines: List<LyricLine>, positionMs: Long, previous: Int): Int {
    val now = activeLine(lines, positionMs)
    return if (previous == now + 1 && previous in lines.indices && lines[previous].timeMs - positionMs in 1..150) previous else now
}

/** Time until the next line starts, or null after the last one and for plain lyrics. */
internal fun untilNextLine(lines: List<LyricLine>, positionMs: Long): Long? {
    if (lines.isEmpty() || lines.first().timeMs < 0) return null
    return lines.getOrNull(activeLine(lines, positionMs) + 1)?.let { it.timeMs - positionMs }
}

/** Where to seek so that the line at [timeMs] becomes current. A positive offset shows lyrics earlier. */
internal fun seekTarget(timeMs: Long, offsetMs: Long): Long = (timeMs - offsetMs).coerceAtLeast(0)

internal const val OFFSET_STEP_MS = 500L
internal fun stepOffset(offsetMs: Long, deltaMs: Long): Long = (offsetMs + deltaMs).coerceIn(-60_000L, 60_000L)

/** "提前 0.5 秒", "延后 2 秒", or "" without an offset. */
internal fun offsetLabel(offsetMs: Long): String {
    if (offsetMs == 0L) return ""
    val tenths = abs(offsetMs) / 100
    val seconds = if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
    return if (offsetMs > 0) tr("提前 $seconds 秒", "$seconds s early") else tr("延后 $seconds 秒", "$seconds s late")
}

/** Index of the line being sung at [positionMs], or -1 before the first line or for plain lyrics. */
internal fun activeLine(lines: List<LyricLine>, positionMs: Long): Int {
    if (lines.isEmpty() || lines.first().timeMs < 0) return -1
    var lo = 0
    var hi = lines.size - 1
    var found = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].timeMs <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
    }
    return found
}

private val brackets = Regex("[\\[(（【][^\\])）】]{0,60}[\\])）】]")
private val titled = Regex("《([^《》]{1,30})》")
private val noise = Regex("(?i)official|music video|\\bmv\\b|\\bhd\\b|\\b4k\\b|lyrics?|歌词版?|高清|完整版|官方|无损|hi-res|动态歌词|纯享版?|现场版?|live")

private val round = Regex("[(（]([^()（）]{0,60})[)）]")
private val corner = Regex("[【「『\\[]([^】」』\\]]{1,40})[】」』\\]]")
private val han = Regex("\\p{IsHan}")
private val hanHead = Regex("^[\\p{IsHan}\\p{N}·、，,\\s]+")
private val styleWords = Regex("主题曲|片尾曲|片头曲|插曲|推广曲|角色曲|印象曲|原声带?|\\bost\\b|动画|动漫|国漫|电视剧|电影|网剧|影视剧?|音源|回顾版|录音棚|试听|演唱|\\b唱\\b")
private val edges = Regex("^[\\s\\p{P}\\p{S}]+|[\\s\\p{P}\\p{S}]+$")

/** "晴天 sunny day" -> "晴天": a Chinese name followed by its translation keeps the Chinese part. */
private fun chinesePart(s: String): String =
    hanHead.find(s.trim())?.value?.trim()?.takeIf { han.containsMatchIn(it) } ?: s.trim()

/**
 * Song name and singer to look lyrics up with, from a file's tags. Downloaded titles are video
 * titles, so the song is looked for in this order: a 《》 name that is not the show; a name in
 * 【】「」; the first plain segment once brackets, the singer, the show and words such as 主题曲
 * are removed; and for romanised titles a Chinese name in round brackets.
 */
internal fun lyricQuery(title: String, artist: String): Pair<String, String> {
    var singer = singerOf(title, artist).orEmpty()
    val work = workOf(title)
    val key = localSearchKey(title)
    fun usable(n: String) = n.length in 1..30 && n != work && n != singer && !noise.containsMatchIn(n) && !styleWords.containsMatchIn(n)
    // 《X》 names the show, not the song, when it contains the show's name, is followed by a
    // word such as 主题曲, or follows a word such as 电视剧.
    fun showLike(text: String, m: MatchResult): Boolean {
        val n = m.groupValues[1]
        return (work != null && work in n) || showAfter.containsMatchIn(text.substring(m.range.last + 1)) ||
            showBefore.containsMatchIn(text.substring(0, m.range.first))
    }
    fun named(text: String) = titled.findAll(text).filter { !showLike(text, it) }
        .map { chinesePart(it.groupValues[1]) }.firstOrNull(::usable)
    // Round brackets usually hold credits ("（动画《作品》主题曲）"), so look outside them first.
    val song = named(key.replace(round, " ")) ?: named(key)
        ?: corner.findAll(key).map { chinesePart(it.groupValues[1]) }.firstOrNull { usable(it) && han.containsMatchIn(it) }
        ?: quoted.findAll(key).map { chinesePart(it.groupValues[1]) }.firstOrNull(::usable)
        ?: run {
            var t = key.replace(brackets, " ").replace(titled, " ").replace(noise, " ")
            if (singer.isNotEmpty()) t = t.replace(singer, " ")
            if (work != null) t = t.replace(work, " ")
            t = t.replace(styleWords, " ").replace(hashTags, " ")
            val parts = t.split(segments).map { it.replace(edges, "") }.filter { it.isNotBlank() }
            // "X - Y" with a singer this app does not know: X is the singer and Y the song, unless
            // the file's artist tag says it is the other way round. Taking X as the song would
            // make every track by that singer look like the same song.
            val dashed = singerDashSong.find(t.trim())
            val plain = if (singer.isEmpty() && dashed != null && parts.size >= 2) {
                val tag = localSearchKey(artist).replace(SEPARATORS, "")
                fun flat(x: String) = x.replace(SEPARATORS, "")
                val swapped = tag.length >= 2 && flat(parts[1]).let { it == tag || it in tag || tag in it } &&
                    !flat(parts[0]).let { it == tag || it in tag || tag in it }
                singer = (if (swapped) parts[1] else parts[0]).take(30)
                chinesePart(if (swapped) parts[0] else parts[1])
            } else {
                // After the singer is removed a Latin alias may be left in front ("JJ Lin - 修煉愛情
                // Practice Love"); the part with Chinese in it is the song.
                (parts.firstOrNull { han.containsMatchIn(it) } ?: parts.firstOrNull()).orEmpty().let(::chinesePart)
            }
            when {
                // A Chinese name inside an otherwise English title ("… Opening Theme 天外的天 The Sky …").
                han.containsMatchIn(plain) && latinWord.containsMatchIn(plain) ->
                    hanRun.findAll(plain).map { it.value }.firstOrNull(::usable) ?: plain
                han.containsMatchIn(plain) -> plain
                // A Chinese name in round brackets after a romanised title, e.g. "Qing Tian (晴天)".
                // Brackets holding credits or labels ("華納official 高畫質HD官方完整版MV") are not names.
                else -> round.findAll(key).filter { !noise.containsMatchIn(it.groupValues[1]) && !styleWords.containsMatchIn(it.groupValues[1]) }
                    .map { chinesePart(it.groupValues[1]) }
                    .firstOrNull { usable(it) && han.containsMatchIn(it) } ?: plain
            }
        }.replace(edges, "").take(60)
    if (singer.isEmpty()) singer = guessSinger(key, song, work).orEmpty()
    // A file whose tags were cleaned on download has a bare song name as its title and the
    // singer in its artist tag, including singers this app has no list entry for.
    if (singer.isEmpty() && cleanTitle.matches(title.trim()) && !noise.containsMatchIn(key)) {
        val tag = localSearchKey(artist).trim()
        if (tag.length in 2..20 && tag != "<unknown>" && tag != song) singer = tag
    }
    return song to singer
}

private val segments = Regex("\\s[-–—]+\\s|[-–—]{2,}|[|｜/]")
private val singerDashSong = Regex("^(.{1,40}?)\\s[-–—]+\\s(.{1,60})$")
private val latinWord = Regex("[a-z]{3,}")
private val clauseEnd = Regex("[。，,！!？?｜|丨•·】」』\\])）]")
private val cleanTitle = Regex("[^《》【】\\[\\]()（）|｜#/]{1,30}")
private val showAfter = Regex("^\\s*(的)?(情感|电视剧|影视剧|动画|电影|网剧)?(主题曲|片尾曲|片头曲|插曲|推广曲|原声|ost)")
private val showBefore = Regex("(电视剧|电影|动画|动漫|国漫|网剧|影视剧|游戏)\\s*$")
private val quoted = Regex("[“\"]([^”\"]{2,40})[”\"]")
private val hashTags = Regex("#\\S+")
private val hanRun = Regex("\\p{IsHan}{2,}")
private val notHan = Regex("[^\\p{IsHan}]+")

/**
 * A singer this app has no list entry for, read from the usual "歌手《歌名》" and "【歌手】…"
 * layouts: two to six Chinese characters that are not the show or a word such as 片尾曲.
 */
private fun guessSinger(key: String, song: String, work: String?): String? {
    fun ok(n: String) = n.length in 2..6 && n != song && (work == null || (work !in n && n !in work)) &&
        !styleWords.containsMatchIn(n) && !noise.containsMatchIn(n)
    val at = titled.findAll(key).firstOrNull { chinesePart(it.groupValues[1]) == song }
    if (at != null) {
        val before = key.substring(0, at.range.first).split(clauseEnd).last()
        before.replace(notHan, "").takeIf(::ok)?.let { return it }
    }
    return corner.findAll(key).map { it.groupValues[1].replace(notHan, "") }.firstOrNull(::ok)
}

/** Picks the best catalogue entry: synced over plain, closest duration, matching singer first. */
internal fun pickLyrics(rows: List<Triple<String, Double, String>>, singer: String, durationMs: Long): String? {
    // Triple: artist name, duration in seconds, lyrics text (LRC or plain).
    val want = durationMs / 1000.0
    return rows.filter { it.third.isNotBlank() }
        // Video uploads carry intros, so the same singer's entry may differ by more than a studio cut.
        .filter { durationMs <= 0 || it.second <= 0 || kotlin.math.abs(it.second - want) <=
            (if (singer.isNotEmpty() && singer in localSearchKey(it.first)) 45 else 12) }
        .sortedWith(
            compareByDescending<Triple<String, Double, String>> { singer.isNotEmpty() && singer in localSearchKey(it.first) }
                .thenByDescending { stamp.containsMatchIn(it.third) }
                .thenBy { if (durationMs > 0 && it.second > 0) kotlin.math.abs(it.second - want) else 0.0 }
        ).firstOrNull()?.third
}

// ---- What is stored for a song ----

/** Lyrics kept for one song: [text] and [translated] as received, [ai] one translation per parsed line. */
internal data class LyricEntry(
    val source: String,
    val text: String,
    val translated: String? = null,
    /** AI translation into Chinese, one per line. */
    val ai: List<String> = emptyList(),
    /** Chosen or pasted by the listener; automatic matching never replaces it. */
    val manual: Boolean = false,
    /** The listener wants no lyrics for this song. */
    val hidden: Boolean = false,
    /** AI translation into English. Kept apart from [ai], so each interface language has its own. */
    val aiEnglish: List<String> = emptyList(),
)

internal fun encodeEntry(e: LyricEntry): String = JSONObject()
    .put("source", e.source).put("text", e.text).put("translated", e.translated ?: "")
    .put("ai", JSONArray(e.ai)).put("aiEnglish", JSONArray(e.aiEnglish)).put("manual", e.manual).put("hidden", e.hidden).toString()

/** Null when [raw] is damaged. */
internal fun decodeEntry(raw: String): LyricEntry? = try {
    val o = JSONObject(raw)
    fun lines(name: String) = o.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    LyricEntry(o.getString("source"), o.getString("text"), o.optString("translated").ifBlank { null },
        lines("ai"), o.optBoolean("manual"), o.optBoolean("hidden"), lines("aiEnglish"))
} catch (e: Exception) { null }

/**
 * The lines to show, with the source's translation, else the AI one when it still fits the text.
 * The source only translates into Chinese, so with an [english] interface only the AI one counts.
 */
internal fun entryLines(e: LyricEntry, english: Boolean = I18n.english): List<LyricLine> {
    val lines = parseLrc(e.text)
    if (english) return if (e.aiEnglish.size != lines.size) lines
        else lines.mapIndexed { i, line -> line.withTranslation(e.aiEnglish[i]) }
    val merged = e.translated?.let { mergeTranslation(lines, parseLrc(it)) } ?: lines
    if (merged.any { it.translation != null } || e.ai.size != lines.size) return merged
    return lines.mapIndexed { i, line -> line.withTranslation(e.ai[i]) }
}

/** True when a translation would help: lyrics in another language than the interface, without one. */
internal fun needsTranslation(lines: List<LyricLine>): Boolean =
    lines.isNotEmpty() && lines.none { it.translation != null } && !inInterfaceLanguage(lines.map { it.text })

/** Song, singer and a 10-second length bucket, so that a live cut does not share the studio cut's lyrics. */
internal fun lyricKey(song: String, singer: String, durationMs: Long): String =
    MessageDigest.getInstance("SHA-256").digest("$song|$singer|${durationMs.coerceAtLeast(0) / 10_000}".toByteArray())
        .take(10).joinToString("") { "%02x".format(Locale.ROOT, it) }

private const val MISS_DAYS_MS = 7L * 24 * 60 * 60 * 1000

/** Whether "nothing found" noted at [notedAt] still counts. A note from the future (clock change) does not. */
internal fun missStillCounts(notedAt: Long?, now: Long): Boolean = notedAt != null && now - notedAt in 0 until MISS_DAYS_MS

/** [failed]: nothing was found, but at least one source could not be asked. */
internal class Lookup<T : Any>(val value: T?, val failed: Boolean) {
    /** Only a complete search may be remembered as "this song has no lyrics". */
    val isMiss: Boolean get() = value == null && !failed
}

/** The first source that has something; a source that throws counts as not reachable. */
internal fun <T : Any> firstFound(sources: List<() -> T?>): Lookup<T> {
    var failed = false
    for (source in sources) {
        val found = try { source() } catch (e: Exception) { failed = true; null }
        if (found != null) return Lookup(found, false)
    }
    return Lookup(null, failed)
}

sealed interface LyricsResult {
    data class Found(val lines: List<LyricLine>, val source: String) : LyricsResult {
        val hasTranslation: Boolean get() = lines.any { it.translation != null }
    }
    data object NotFound : LyricsResult
    data object NetworkError : LyricsResult
    /** The listener turned lyrics off for this song. */
    data object Hidden : LyricsResult
}

/** One lyric the listener can pick. [text] is complete, so picking needs no further request. */
data class LyricCandidate(
    val name: String, val artist: String, val durationMs: Long,
    val source: String, val text: String, val translated: String? = null,
) {
    val synced: Boolean get() = stamp.containsMatchIn(text)
}

/** [failed]: at least one source could not be asked, so [rows] may be incomplete. */
data class LyricSearch(val rows: List<LyricCandidate>, val failed: Boolean)

/** Same name first, then synced, then the closest length; the sources' own order breaks ties. */
internal fun rankCandidates(rows: List<LyricCandidate>, song: String, durationMs: Long): List<LyricCandidate> {
    val want = flatName(song)
    return rows.distinctBy { it.text }.sortedWith(
        compareByDescending<LyricCandidate> { sameName(flatName(it.name), want) }
            .thenByDescending { it.synced }
            .thenBy { if (durationMs > 0 && it.durationMs > 0) abs(it.durationMs - durationMs) / 5_000 else Long.MAX_VALUE }
    ).take(30)
}

/** Lyrics from the phone, else from NetEase and LRCLIB (free, no key). Only song name and singer are sent. */
object Lyrics {
    const val NETEASE = "网易云"
    const val LRCLIB = "LRCLIB"
    const val PASTED = "粘贴"
    private const val MAX_TEXT = 200_000

    /** How a saved source is shown; the saved names never change with the interface language. */
    fun sourceName(source: String): String = when (source) {
        NETEASE -> tr("网易云", "NetEase")
        PASTED -> tr("粘贴", "Pasted")
        else -> source
    }

    private val http = com.wshuai.liyue.Http.base.newBuilder().followSslRedirects(false).callTimeout(12, TimeUnit.SECONDS).build()
    /** For a lookup that only improves lyrics already found. */
    private val quick = http.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()

    // ---- Storage: <key>.json, or <key>.miss with the time nothing was found ----

    private fun file(ctx: Context, name: String) = File(File(ctx.filesDir, "lyrics3").apply { mkdirs() }, name)

    private fun read(ctx: Context, key: String): LyricEntry? =
        runCatching { file(ctx, "$key.json").takeIf { it.exists() }?.readText()?.let(::decodeEntry) }.getOrNull()

    /** Changes the stored entry in one step; returning null removes it. */
    @Synchronized
    private fun edit(ctx: Context, key: String, change: (LyricEntry?) -> LyricEntry?): LyricEntry? {
        val next = change(read(ctx, key))
        runCatching {
            val target = file(ctx, "$key.json")
            if (next == null) target.delete() else {
                val temp = file(ctx, "$key.tmp")
                temp.writeText(encodeEntry(next))
                if (!temp.renameTo(target)) temp.delete()
                file(ctx, "$key.miss").delete()
            }
        }
        return next
    }

    private fun result(e: LyricEntry): LyricsResult {
        if (e.hidden) return LyricsResult.Hidden
        val lines = entryLines(e)
        return if (lines.isEmpty()) LyricsResult.NotFound else LyricsResult.Found(lines, e.source)
    }

    // ---- Sources. They throw when the service cannot be asked; null or empty means "has nothing". ----

    private fun get(client: OkHttpClient, url: HttpUrl, vararg headers: Pair<String, String>): String {
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        return client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val src = requireNotNull(r.body).source()
            check(!src.request(3_000_001))
            src.readUtf8()
        }
    }

    private fun lrclib(q: String): List<LyricCandidate> {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("q", q).build()
        val arr = JSONArray(get(http, url, "User-Agent" to "Liyue/1.0 (personal Android music player)"))
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
            val synced = if (it.isNull("syncedLyrics")) "" else it.optString("syncedLyrics")
            val plain = if (it.isNull("plainLyrics")) "" else it.optString("plainLyrics")
            LyricCandidate(it.optString("trackName"), it.optString("artistName"),
                (it.optDouble("duration", 0.0).takeIf { d -> d > 0 } ?: 0.0).times(1000).toLong(), LRCLIB, synced.ifBlank { plain })
        }
    }

    private fun neteaseJson(client: OkHttpClient, url: HttpUrl): JSONObject {
        val o = JSONObject(get(client, url, "User-Agent" to "Mozilla/5.0", "Referer" to "https://music.163.com/"))
        // Refusals (rate limit, region) also arrive as HTTP 200.
        if (o.optInt("code", 200) != 200 || o.opt("result") is String) throw IOException("refused")
        return o
    }

    private fun neteaseHits(client: OkHttpClient, q: String): List<NeteaseHit> {
        val found = neteaseJson(client, "https://music.163.com/api/search/get".toHttpUrl().newBuilder()
            .addQueryParameter("s", q).addQueryParameter("type", "1").addQueryParameter("limit", "8").build())
            .optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return (0 until found.length()).mapNotNull { found.optJSONObject(it) }.map { o ->
            val artists = o.optJSONArray("artists")
            val names = (0 until (artists?.length() ?: 0)).joinToString(" ") { artists!!.optJSONObject(it)?.optString("name").orEmpty() }
            NeteaseHit(o.optLong("id"), o.optString("name"), names, o.optLong("duration"))
        }
    }

    /** Lyrics and, for foreign songs, often a Chinese translation in a second LRC text. */
    private fun neteaseLyric(client: OkHttpClient, hit: NeteaseHit): LyricCandidate? {
        val o = neteaseJson(client, "https://music.163.com/api/song/lyric".toHttpUrl().newBuilder()
            .addQueryParameter("id", hit.id.toString()).addQueryParameter("lv", "1").addQueryParameter("tv", "1").build())
        fun text(name: String) = o.optJSONObject(name)?.let { if (it.isNull("lyric")) "" else it.optString("lyric") }.orEmpty()
        val lyric = text("lrc")
        // One or two lines are notices such as "纯音乐，请欣赏".
        if (parseLrc(lyric).size < 3) return null
        return LyricCandidate(hit.name, hit.artists, hit.durationMs, NETEASE, lyric, text("tlyric").ifBlank { null })
    }

    private fun netease(client: OkHttpClient, song: String, extra: String, singer: String, durationMs: Long): LyricCandidate? {
        val rows = neteaseHits(client, "$song $extra".trim())
        val id = pickNetease(rows, song, singer, durationMs) ?: return null
        return neteaseLyric(client, rows.first { it.id == id })
    }

    private fun LyricCandidate.entry(manual: Boolean = false) = LyricEntry(source, text, translated, manual = manual)

    /** Looks the song up online; no cache involved. */
    private fun fetch(song: String, singer: String, durationMs: Long, work: String?): Lookup<LyricEntry> {
        val want = flatName(song)
        // The catalogue search is fuzzy; only entries whose name is this song may be used.
        fun rows(q: String) = lrclib(q).filter { sameName(flatName(it.name), want) && parseLrc(it.text).isNotEmpty() }
            .map { Triple(it.artist, it.durationMs / 1000.0, it.text) }
        val fromLrclib = {
            (pickLyrics(rows("$song $singer".trim()), singer, durationMs)
                ?: if (singer.isNotEmpty()) pickLyrics(rows(song), singer, durationMs) else null)
                ?.let { LyricEntry(LRCLIB, it) }
        }
        // Without a singer the show's name narrows a short song name such as 《追》.
        val fromNetease = { netease(http, song, singer.ifEmpty { work.orEmpty() }, singer, durationMs)?.entry() }
        // Chinese songs are far better covered by the second source; others by LRCLIB.
        if (song.any { it.code > 0x2E80 }) return firstFound(listOf(fromNetease, fromLrclib))
        val found = firstFound(listOf(fromLrclib, fromNetease))
        val entry = found.value ?: return found
        // The other side only has Chinese translations, which the English interface does not show.
        if (I18n.english || entry.source != LRCLIB || singer.isEmpty() || !needsTranslation(entryLines(entry))) return found
        // Same recording with a translation on the other side: use that text, as its time stamps match the translation.
        val better = runCatching { netease(quick, song, singer, singer, durationMs) }.getOrNull()
            ?.takeIf { sameRecording(it, singer, durationMs) }?.entry()
            ?.takeIf { e -> entryLines(e).any { it.translation != null } }
        return if (better != null) Lookup(better, false) else found
    }

    // ---- Used by the player ----

    /** Identifies the lyrics of a song in every call below. */
    fun key(title: String, artist: String, durationMs: Long): String {
        val (song, singer) = lyricQuery(title, artist)
        return lyricKey(song.ifEmpty { title }, singer, durationMs)
    }

    /** [retry] asks the sources again although nothing was found recently. */
    suspend fun load(ctx: Context, title: String, artist: String, durationMs: Long, retry: Boolean = false): LyricsResult =
        withContext(Dispatchers.IO) {
            val songKey = key(title, artist, durationMs)
            read(ctx, songKey)?.let { e -> result(e).takeIf { it != LyricsResult.NotFound }?.let { return@withContext it } }
            val (song, singer) = lyricQuery(title, artist)
            if (song.isEmpty()) return@withContext LyricsResult.NotFound
            val miss = file(ctx, "$songKey.miss")
            if (!retry && missStillCounts(runCatching { miss.readText().trim().toLong() }.getOrNull(), System.currentTimeMillis()))
                return@withContext LyricsResult.NotFound
            val found = fetch(song, singer, durationMs, workOf(title))
            val entry = found.value
            if (entry == null) {
                if (found.isMiss) runCatching { miss.writeText(System.currentTimeMillis().toString()) }
                return@withContext if (found.isMiss) LyricsResult.NotFound else LyricsResult.NetworkError
            }
            // The listener may have chosen something while the request was running.
            result(edit(ctx, songKey) { old -> if (old != null && (old.manual || old.hidden)) old else entry } ?: entry)
        }

    /** Lyrics from both sources for the listener to choose from. */
    suspend fun candidates(song: String, singer: String, durationMs: Long): LyricSearch = withContext(Dispatchers.IO) {
        val q = "${song.trim()} ${singer.trim()}".trim()
        if (q.isEmpty()) return@withContext LyricSearch(emptyList(), false)
        val first = async { runCatching { neteaseHits(http, q) } }
        val second = async { runCatching { lrclib(q).filter { parseLrc(it.text).isNotEmpty() } } }
        val hits = first.await()
        val texts = hits.getOrDefault(emptyList()).map { hit -> async { runCatching { neteaseLyric(http, hit) } } }.awaitAll()
        val other = second.await()
        LyricSearch(
            rankCandidates(texts.mapNotNull { it.getOrNull() } + other.getOrDefault(emptyList()), song, durationMs),
            failed = hits.isFailure || other.isFailure || texts.any { it.isFailure },
        )
    }

    /** Keeps [candidate] for this song from now on. */
    suspend fun choose(ctx: Context, key: String, candidate: LyricCandidate) = keep(ctx, key, candidate.entry(manual = true))

    /** Keeps pasted plain or LRC text for this song; false when it holds no lyric line. */
    suspend fun paste(ctx: Context, key: String, text: String): Boolean {
        val clean = text.take(MAX_TEXT)
        if (withContext(Dispatchers.Default) { parseLrc(clean).isEmpty() }) return false
        keep(ctx, key, LyricEntry(PASTED, clean, manual = true))
        return true
    }

    private suspend fun keep(ctx: Context, key: String, entry: LyricEntry) = withContext(Dispatchers.IO) {
        edit(ctx, key) { entry }
        setOffset(ctx, key, 0)   // the old offset belonged to the old text
    }

    /** Turns lyrics off for this song, or on again with whatever was stored before. */
    suspend fun setHidden(ctx: Context, key: String, hidden: Boolean): Unit = withContext(Dispatchers.IO) {
        edit(ctx, key) { old ->
            if (hidden) (old ?: LyricEntry("", "")).copy(hidden = true)
            else old?.copy(hidden = false)?.takeIf { it.text.isNotBlank() }
        }
        Unit
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("lyrics_prefs", Context.MODE_PRIVATE)
    fun offset(ctx: Context, key: String): Long = prefs(ctx).getLong("offset_$key", 0L)
    fun setOffset(ctx: Context, key: String, offsetMs: Long) {
        prefs(ctx).edit().apply { if (offsetMs == 0L) remove("offset_$key") else putLong("offset_$key", offsetMs) }.apply()
    }

    // ---- AI translation: finishes and is stored even when the player is closed meanwhile ----

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = mutableMapOf<String, Deferred<LyricsResult.Found?>>()

    /** Translates the stored lyrics once and keeps the result; null when that failed. */
    suspend fun translate(ctx: Context, key: String): LyricsResult.Found? {
        val app = ctx.applicationContext
        val english = I18n.english
        val id = "$key|$english"
        val job = synchronized(running) {
            running.getOrPut(id) {
                scope.async {
                    try { translateNow(app, key, english) } catch (e: Exception) { null }
                    finally { synchronized(running) { running.remove(id) } }
                }
            }
        }
        return job.await()
    }

    private suspend fun translateNow(ctx: Context, key: String, english: Boolean): LyricsResult.Found? {
        val entry = read(ctx, key) ?: return null
        val lines = entryLines(entry, english)
        if (!needsTranslation(lines)) return result(entry) as? LyricsResult.Found
        val ai = translateLyrics(lines.map { it.text }, english) ?: return null
        // Other lyrics may have been chosen while the model was working.
        val saved = edit(ctx, key) { old ->
            if (old == null || old.text != entry.text) old else if (english) old.copy(aiEnglish = ai) else old.copy(ai = ai)
        }
        return saved?.takeIf { it.text == entry.text }?.let { result(it) as? LyricsResult.Found }
    }
}

/** Whether a catalogue entry is by [singer] and about as long as the file, so its time stamps fit. */
internal fun sameRecording(c: LyricCandidate, singer: String, durationMs: Long): Boolean {
    val want = flatName(singer)
    val name = flatName(c.artist)
    return want.isNotEmpty() && name.isNotEmpty() && (want in name || name in want) &&
        durationMs > 0 && c.durationMs > 0 && abs(c.durationMs - durationMs) <= 5_000
}

internal data class NeteaseHit(val id: Long, val name: String, val artists: String, val durationMs: Long)

/**
 * The catalogue entry that is this song: same name (ignoring a bracketed suffix), not a backing
 * track, by the singer asked for when the catalogue has one, then the closest length. Length only
 * ranks: uploads of a song as a video carry intros, so a difference must not reject it.
 */
internal fun pickNetease(rows: List<NeteaseHit>, song: String, singer: String, durationMs: Long): Long? {
    val want = flatName(song)
    val named = rows.filter { sameName(flatName(it.name), want) && !localSearchKey(it.name).contains("伴奏") && !localSearchKey(it.name).contains("instrumental") }
    fun bySinger(h: NeteaseHit) = singer.isNotEmpty() && flatName(singer).let { g -> g in flatName(h.artists) || flatName(h.artists) in g }
    // When the catalogue has this song by the singer asked for, other singers' versions are out.
    val pool = if (named.any(::bySinger)) named.filter(::bySinger) else named
    return pool.withIndex().sortedWith(
        compareBy<IndexedValue<NeteaseHit>> { if (durationMs > 0 && it.value.durationMs > 0) kotlin.math.abs(it.value.durationMs - durationMs) / 15_000 else 0L }
            .thenBy { it.index }   // the catalogue's own order breaks ties
    ).firstOrNull()?.value?.id
}

/** A catalogue name without its bracketed suffix, spaces or punctuation: "讓酒 (電視劇…插曲)" -> "让酒". */
private val suffix = Regex("[(（\\[【].*$")
internal fun flatName(s: String) = localSearchKey(s).replace(suffix, "").replace(SEPARATORS, "")
private fun sameName(name: String, want: String) = want.isNotEmpty() && name == want
