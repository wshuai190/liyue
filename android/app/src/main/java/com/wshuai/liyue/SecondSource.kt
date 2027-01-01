package com.wshuai.liyue

import android.util.Log
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.lyricQuery
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

/** The names in a video title: who sings and what, each in every spelling the title gives. */
internal data class SongNames(val singers: List<String>, val songs: List<String>)

private val brackets = Regex("[(（\\[【]([^()（）\\[\\]【】]*)[)）\\]】]")
private val decoration = Regex("(?i)official|\\bm/?v\\b|music video|audio|lyrics?|visuali[sz]er|performance|\\bver\\.?\\b|version|remaster(ed)?|\\bhd\\b|\\b4k\\b|\\d{3,4}p|hi-?res|\\bfeat\\b|\\bft\\b|\\bprod\\b|color coded|eng sub|歌词|动态|完整版|官方|无损|音质|高清|修复|自制|字幕|中字")
private val label = Regex("(?i)\\b(labels?|records|entertainment|music|official|channel|topic|vevo|tv)\\b|频道|唱片|娱乐")
// An apostrophe inside a word ("You’re") is no quotation mark: one opens after a space and closes before one.
private val quoted = Regex("(?:^|[\\s)）\\]】|｜-])['‘’\"“”](.{2,80}?)['‘’\"“”](?=$|[\\s(（\\[【|｜,.!-])|《([^《》]{1,40})》|「([^「」]{1,40})」|『([^『』]{1,40})』")
private val dash = Regex("\\s[-–—]\\s|\\s*[|｜]\\s*")
private val guests = Regex("(?i)\\s(feat\\.?|ft\\.?|prod\\.?)\\s.*$")

private fun squash(s: String) = localSearchKey(s).replace(Regex("[\\s\\p{P}\\p{S}]+"), "")

/** "체포하겠어 (You’re Under Arrest)" is two names of one song, unless the brackets only hold decoration. */
private fun spellings(text: String): List<String> =
    (listOf(text.replace(brackets, " ")) + brackets.findAll(text).map { it.groupValues[1] }.filterNot { decoration.containsMatchIn(it) })
        .map { it.replace(guests, "").trim(' ', '-', '–', '—', '|', '｜', '·', ',', '，', ':', '：') }
        .filter { it.isNotBlank() && (squash(it).length >= 2 || it.any { c -> c.code > 0x2E80 }) }

internal fun songNames(title: String, artist: String): SongNames {
    val channel = listOf(artist.replace(Regex("(?i)\\s+-\\s+topic$"), "")).filter { it.isNotBlank() && !label.containsMatchIn(it) }
    quoted.find(title)?.let { q ->
        val song = spellings(q.groupValues.drop(1).first { it.isNotEmpty() })
        val before = title.substring(0, q.range.first).split(dash).last()
        val after = title.substring(q.range.last + 1).split(dash).map { it.trim() }.filter { it.isNotEmpty() }
        val singers = spellings(before).ifEmpty { after.flatMap(::spellings) }.filterNot { decoration.containsMatchIn(it) }
        if (song.isNotEmpty()) return SongNames((singers + channel).distinct(), song)
    }
    val parts = title.split(dash).map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size >= 2) {
        val song = spellings(parts[1]).filterNot { squash(it.replace(decoration, "")).isEmpty() }
        if (song.isNotEmpty()) return SongNames((spellings(parts[0]) + channel).distinct(), song)
    }
    val (song, singer) = lyricQuery(title, artist)
    return SongNames((listOf(singer).filter { it.isNotBlank() } + channel).distinct(), spellings(song))
}

/**
 * The same song on Bilibili, for when YouTube turns this network away ("confirm you're not a bot").
 * That check is respected, not worked around: the song is looked up elsewhere instead.
 */
internal object SecondSource {
    private class Song(val title: String, val artist: String, val seconds: Int?)
    private val songs = ConcurrentHashMap<String, Song>()
    private val found = ConcurrentHashMap<String, String>()
    private const val SAME_LENGTH_SEC = 25

    /** While YouTube is known to refuse, the other source is asked first instead of waiting for a refusal each time. */
    @Volatile private var refusedAt = 0L
    fun refusing(): Boolean = System.currentTimeMillis() - refusedAt < 10 * 60_000L

    fun refused(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(6).any { YouTubeCookies.isBotCheck(it.message) }
        .also { if (it) refusedAt = System.currentTimeMillis() }

    /** Remembers what a page is called, so that its song can be looked up if the page itself is refused. */
    fun note(page: String, title: String, artist: String, seconds: Int? = null) {
        if (songs.size > 2_000) songs.clear()
        songs[page] = Song(title, artist, seconds ?: songs[page]?.seconds)
    }

    /** [find] for a page given to [note] before. */
    fun find(page: String): String? = found[page] ?: songs[page]?.let { find(page, it.title, it.artist, it.seconds) }

    /** The page found earlier for [page], so that a song is only looked up once. */
    fun known(page: String): String? = found[page]

    /** Where to get [track] from instead of its [page] right away, while YouTube is known to refuse. Blocking. */
    fun first(page: String, track: Track): String? = known(page)
        ?: if (track.source != Source.ARCHIVE && "bilibili.com" !in page && refusing()) runCatching { find(page, track.title, track.artist, track.durationSec) }.getOrNull() else null

    /** Blocking. Null when nothing there is clearly the same song. */
    fun find(page: String, title: String, artist: String, seconds: Int?): String? {
        found[page]?.let { return it }
        for (words in searches(songNames(title, artist), title)) {
            val rows = try {
                search(words)
            } catch (e: IOException) {
                Log.w("SecondSource", "Search failed, asking yt-dlp", e)
                searchSlowly(words)
            }
            val chosen = pick(rows, title, artist, seconds)
            Log.i("SecondSource", "$words: ${rows.size} results, chose $chosen")
            if (chosen != null) return chosen.also { found[page] = it }
        }
        return null
    }

    /** What to ask for: singer and song, in the spelling most likely to be used there first. */
    internal fun searches(names: SongNames, title: String): List<String> {
        // Korean songs are mostly listed under their English or Chinese name.
        fun rank(s: String) = if (s.any { it in '\uac00'..'\ud7a3' }) 1 else 0
        val singer = names.singers.sortedBy(::rank).firstOrNull().orEmpty()
        return names.songs.sortedBy(::rank).take(2).map { "$singer $it".trim() }
            .ifEmpty { listOf(title.replace(brackets, " ").trim().take(60)) }.distinct()
    }

    internal class Candidate(val title: String, val uploader: String, val seconds: Int, val page: String)

    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    private val visitor = "${UUID.randomUUID()}infoc"
    private const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

    private fun search(words: String): List<Candidate> {
        val url = "https://api.bilibili.com/x/web-interface/search/type".toHttpUrl().newBuilder()
            .addQueryParameter("search_type", "video").addQueryParameter("keyword", words).addQueryParameter("page", "1").build()
        val request = Request.Builder().url(url).header("User-Agent", BROWSER).header("Referer", "https://www.bilibili.com/")
            .header("Cookie", "buvid3=$visitor").build()
        return http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            parseSearch(r.body!!.string())
        }
    }

    /** The site's own search answer: titles with marked words, lengths as "3:18". */
    internal fun parseSearch(json: String): List<Candidate> = try {
        val answer = JSONObject(json)
        if (answer.optInt("code") != 0) throw IOException("code ${answer.optInt("code")}")
        val rows = answer.optJSONObject("data")?.optJSONArray("result")
        (0 until (rows?.length() ?: 0)).mapNotNull { rows!!.optJSONObject(it) }.filter { it.str("bvid").startsWith("BV") }.map { o ->
            val title = plain(o.str("title"))
            val seconds = o.str("duration").split(':').fold(0) { sum, n -> sum * 60 + (n.toIntOrNull() ?: 0) }
            Candidate(title, o.str("author"), seconds, "https://www.bilibili.com/video/${o.str("bvid")}")
        }
    } catch (e: JSONException) {
        throw IOException("unreadable answer", e)
    }

    /** Takes the marks of the matched words and the HTML entities out of a title. */
    private fun plain(html: String) = html.replace(Regex("<[^>]*>"), "")
        .replace(Regex("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});")) { m ->
            val code = m.groupValues[1].let { if (it[0] == 'x') it.drop(1).toInt(16) else it.toInt() }
            if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""
        }.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    private fun searchSlowly(words: String): List<Candidate> = parse(YoutubeDL.getInstance().execute(
        YoutubeDLRequest("bilisearch4:$words").addOption("--dump-json").addOption("--ignore-errors").addOption("--no-warnings").addOption("-f", "ba/b")).out)

    /** yt-dlp's answer, one JSON object a line; results that cannot be read are simply missing. */
    internal fun parse(json: String): List<Candidate> = json.lineSequence().filter { it.startsWith("{") }
        .mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
        .map { Candidate(it.str("title"), it.str("uploader"), it.optDouble("duration", 0.0).toInt(), it.str("webpage_url").replace(Regex("^http://"), "https://")) }
        .filter { it.page.startsWith("https://www.bilibili.com/") }.toList()

    private val different = setOf("伴奏", "翻唱", "改编", "合集")
    private val stage = Regex("(?i)直拍|翻跳|练习室|镜面|舞蹈|编舞|打歌|舞台|人气歌谣|音银|音乐中心|现场|演唱会|fan\\s?cam|dance|choreo|mirror|practice|encore|\\bstage\\b|music ?(bank|core)|inkigayo|countdown|choom|fitness|\\blive\\b")
    private val talk = Regex("(?i)reaction|反应|教学|教程|解析|盘点|混剪|吉他谱|钢琴谱|铃声|片段|试听|预告|teaser|联名|开箱|挑战|challenge|倍速|sped ?up|slowed|8d")
    private val good = Regex("(?i)无损|hi-?res|flac|官方|official|完整|\\bmv\\b|音源")

    /** The best one that is this song in this version and about as long. */
    internal fun pick(rows: List<Candidate>, title: String, artist: String, seconds: Int?): String? {
        val names = songNames(title, artist)
        val singers = names.singers.map(::squash).filter { it.length >= 2 }
        val wanted = names.songs.map(::squash).filter { it.isNotEmpty() }
        val version = versionHint(title).takeIf { it in different }
        val onStage = stage.containsMatchIn(title)
        val film = Regex("(?i)\\bm/?v\\b|music video|official video").containsMatchIn(title)
        return rows.mapNotNull { c ->
            val off = if (seconds != null && seconds > 0) abs(c.seconds - seconds) else if (c.seconds in 60..600) 10 else return@mapNotNull null
            if (versionHint(c.title).takeIf { it in different } != version || talk.containsMatchIn(c.title)) return@mapNotNull null
            val text = squash(c.title + " " + c.uploader)
            if (wanted.none { it in text }) return@mapNotNull null
            // Songs share names: without a singer to go by, only the very same length counts.
            val allowed = if (singers.isEmpty()) 5 else if (singers.any { it in text }) SAME_LENGTH_SEC else return@mapNotNull null
            // A music video can tell a story around the song and be far longer than the song itself.
            val shorter = film && allowed == SAME_LENGTH_SEC && good.containsMatchIn(c.title) && c.seconds in 120..(seconds ?: 0)
            if (off > allowed && !shorter) return@mapNotNull null
            val score = -off + (if (stage.containsMatchIn(c.title) == onStage) 30 else 0) + (if (good.containsMatchIn(c.title)) 12 else 0) +
                (if (squash(c.uploader) in singers) 20 else 0)   // the singer's own account
            score to c
        }.maxByOrNull { it.first }?.second?.also { Log.i("SecondSource", "“$title” (${seconds}s) -> “${it.title}” by ${it.uploader} (${it.seconds}s)") }?.page
    }
}
