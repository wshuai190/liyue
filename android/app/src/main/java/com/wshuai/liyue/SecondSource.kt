package com.wshuai.liyue

import android.util.Log
import com.wshuai.liyue.player.SEPARATORS
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.player.lyricQuery
import kotlin.concurrent.read
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
private val dash = Regex("\\s[-–—~～]\\s|\\s*[|｜]\\s*")
/** "Singer: Song" counts as well when nothing else divides the title. */
private val colon = Regex(":\\s+|：\\s*")
private val guests = Regex("(?i)\\s(feat\\.?|ft\\.?|prod\\.?)\\s.*$")

private val topic = Regex("(?i)\\s+-\\s+topic$")
private fun squash(s: String) = localSearchKey(s).replace(SEPARATORS, "")

/** "체포하겠어 (You’re Under Arrest)" is two names of one song, unless the brackets only hold decoration. */
private fun spellings(text: String): List<String> =
    (listOf(text.replace(brackets, " ")) + brackets.findAll(text).map { it.groupValues[1] }.filterNot { decoration.containsMatchIn(it) })
        .map { it.replace(guests, "").trim(' ', '-', '–', '—', '|', '｜', '·', ',', '，', ':', '：') }
        .filter { it.isNotBlank() && (squash(it).length >= 2 || it.any { c -> c.code > 0x2E80 }) }

internal fun songNames(title: String, artist: String): SongNames {
    val channel = listOf(artist.replace(topic, "")).filter { it.isNotBlank() && !label.containsMatchIn(it) }
    quoted.find(title)?.let { q ->
        val song = spellings(q.groupValues.drop(1).first { it.isNotEmpty() })
        val before = title.substring(0, q.range.first).split(dash).last()
        val after = title.substring(q.range.last + 1).split(dash).map { it.trim() }.filter { it.isNotEmpty() }
        val singers = spellings(before).ifEmpty { after.flatMap(::spellings) }.filterNot { decoration.containsMatchIn(it) }
        if (song.isNotEmpty()) return SongNames((singers + channel).distinct(), song)
    }
    fun split(by: Regex) = title.split(by, 2).map { it.trim() }.filter { it.isNotEmpty() }
    val parts = title.split(dash).map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.size >= 2 } ?: split(colon)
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
    /** When a song was not there; the same question is not asked twice while one attempt to play it goes through its steps. */
    private val missed = ConcurrentHashMap<String, Long>()
    private const val SAME_LENGTH_SEC = 25

    /**
     * Whether YouTube's last answer here was a refusal, also one from before the app was last closed. The
     * other source is then asked at once: waiting for the next refusal takes ten seconds and more.
     */
    fun refusing(): Boolean = refusedAt > 0 || runCatching { notes().getBoolean("refused", false) }.getOrDefault(false)
    /**
     * Whether YouTube has not answered here yet, neither way. After installing that takes ten seconds and more,
     * so the first song comes from the other source while YouTube is asked in the background.
     */
    fun unsure(): Boolean = refusedAt == 0L && runCatching { !notes().contains("refused") }.getOrDefault(false)

    @Volatile private var refusedAt = 0L
    @Volatile private var triedAt = 0L

    /** Stands for a refusal without asking again. */
    const val REMEMBERED = "Sign in to confirm you're not a bot (remembered)"

    fun refused(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(6).any { YouTubeCookies.isBotCheck(it.message) }
        .also { if (it && generateSequence(e) { x -> x.cause }.take(6).none { x -> x.message == REMEMBERED }) { triedAt = System.currentTimeMillis(); refusedAt = triedAt; remember(true) } }

    /** YouTube has answered: from now on it is asked first again. */
    fun welcome() { refusedAt = 0; remember(false) }

    /** True every ten minutes at most: time to see whether YouTube still refuses, for example after a change of network. */
    fun timeToTry(): Boolean = (System.currentTimeMillis() - triedAt > 10 * 60_000L).also { if (it) triedAt = System.currentTimeMillis() }

    private fun remember(refused: Boolean) { runCatching { if (unsure() || notes().getBoolean("refused", false) != refused) notes().edit().putBoolean("refused", refused).apply() } }
    private fun notes() = App.instance.getSharedPreferences("second_source", 0)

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
        ?: if (track.source != Source.ARCHIVE && "bilibili.com" !in page && refusing()) {
            runCatching { find(page, track.title, track.artist, track.durationSec) }.getOrNull()
                ?.also { com.wshuai.liyue.player.StreamResolver.tryAgain(page) }
        } else null

    /** Whether the song of a page is here; asks once, without the slow way round. Blocking. */
    fun has(page: String, title: String): Boolean {
        note(page, title, "")
        return runCatching { find(page, title, "", null, slowly = false) }.getOrNull() != null
    }

    /** Blocking. Null when nothing there is clearly the same song. */
    fun find(page: String, title: String, artist: String, seconds: Int?, slowly: Boolean = true): String? {
        found[page]?.let { return it }
        if (System.currentTimeMillis() - (missed[page] ?: 0) < 5 * 60_000L) return null
        for (words in searches(songNames(title, artist), title)) {
            val rows = try {
                searcher(words)
            } catch (e: IOException) {
                if (!slowly) throw e
                Log.w("SecondSource", "Search failed, asking yt-dlp", e)
                searchSlowly(words)
            }
            val chosen = pick(rows, title, artist, seconds)
            Log.i("SecondSource", "$words: ${rows.size} results, chose $chosen")
            if (chosen != null) return chosen.also { found[page] = it }
        }
        if (missed.size > 2_000) missed.clear()
        missed[page] = System.currentTimeMillis()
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

    private val http = Http.base.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
    private val visitor = "${UUID.randomUUID()}infoc"
    private const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

    private fun ask(path: String, vararg parameters: Pair<String, String>): String {
        val url = "https://api.bilibili.com/x/$path".toHttpUrl().newBuilder().apply { parameters.forEach { addQueryParameter(it.first, it.second) } }.build()
        val request = Request.Builder().url(url).header("User-Agent", BROWSER).header("Referer", HOME).header("Cookie", "buvid3=$visitor").build()
        return http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body!!.string()
        }
    }

    /** Replaced by tests. */
    @Volatile internal var searcher: (String) -> List<Candidate> = ::search

    private fun search(words: String): List<Candidate> =
        parseSearch(ask("web-interface/search/type", "search_type" to "video", "keyword" to words, "page" to "1"))

    private const val HOME = "https://www.bilibili.com/"
    private val video = Regex("^https://(?:www\\.|m\\.)?bilibili\\.com/video/(BV[0-9A-Za-z]{10})/?(?:\\?(.*))?$")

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

    private val tag = Regex("<[^>]*>")
    private val entity = Regex("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});")
    /** Takes the marks of the matched words and the HTML entities out of a title. */
    private fun plain(html: String) = html.replace(tag, "")
        .replace(entity) { m ->
            val code = m.groupValues[1].let { if (it[0] == 'x') it.drop(1).toInt(16) else it.toInt() }
            if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""
        }.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    /** What the site's own player is told about a page, without signing in. */
    internal class Details(val title: String, val uploader: String, val picture: String?, private val answer: String) {
        /** Addresses of the best sound, or of the best one up to so many kbps. */
        fun sounds(most: Int? = null) = parseSounds(answer, most)
        fun video(height: Int) = parseVideo(answer, height)
    }
    val headers = mapOf("User-Agent" to BROWSER, "Referer" to HOME)

    /** Servers that refused; the addresses on them are tried last. Some of the site's mirrors refuse whole countries. */
    private val unwilling = ConcurrentHashMap.newKeySet<String>()
    fun avoid(url: String) { url.toHttpUrlOrNull()?.let { unwilling += it.host } }

    /**
     * Addresses of a Bilibili page's best sound, the most promising first. Takes about half a second,
     * where starting yt-dlp takes three or more. Blocking; empty leaves the page to yt-dlp.
     */
    fun sounds(page: String): List<String> = asked(page) { id, part ->
        val parts = JSONObject(ask("player/pagelist", "bvid" to id)).optJSONArray("data")
        played(id, parts?.optJSONObject(part - 1))?.let { parseSounds(it) }
    }.orEmpty()

    /** The same with title, uploader and picture, for a file of its own. */
    fun details(page: String): Details? = asked(page) { id, part ->
        JSONObject(ask("web-interface/view", "bvid" to id)).optJSONObject("data")?.let { d ->
            val parts = d.optJSONArray("pages")
            val one = parts?.optJSONObject(part - 1)
            val name = if ((parts?.length() ?: 0) > 1) one?.str("part").orEmpty() else ""
            val answer = played(id, one)
            if (answer == null || parseSounds(answer).isEmpty()) null else Details(name.ifBlank { d.str("title") }, d.optJSONObject("owner")?.str("name").orEmpty(),
                d.str("pic").replace(Regex("^http://"), "https://").takeIf { it.startsWith("https://") }, answer)
        }
    }

    /** What is behind a link to the site, also a shortened one: a track, or all parts of a page that has several. Null for other links. Blocking. */
    fun listed(link: String): SearchResult? {
        val short = Regex("^https?://b23\\.tv/[0-9A-Za-z]+").find(link)?.value?.replace("http://", "https://")
        val page = if (short == null) link else unfollowed.newCall(Request.Builder().url(short).header("User-Agent", BROWSER).build()).execute().use { it.header("Location").orEmpty() }
        val m = video.find(page.replace(Regex("^http://"), "https://")) ?: return null
        val part = Regex("(?:^|&)p=(\\d{1,4})(?:&|$)").find(m.groupValues[2])?.groupValues?.get(1)?.toInt()
        return parseListing(ask("web-interface/view", "bvid" to m.groupValues[1]), part)
    }

    private val unfollowed by lazy { http.newBuilder().followRedirects(false).build() }

    /** Reads the site's description of a page; with [part], only that one of its parts. */
    internal fun parseListing(json: String, part: Int?): SearchResult? {
        val d = JSONObject(json).optJSONObject("data") ?: return null
        val page = "${HOME}video/${d.str("bvid").ifBlank { return null }}"
        val title = d.str("title").ifBlank { return null }
        // The picture as uploaded can be several megabytes large.
        val picture = d.str("pic").replace(Regex("^http://"), "https://").takeIf { it.startsWith("https://") }?.let { "$it@480w_270h_1c.jpg" }
        val all = d.optJSONArray("pages")
        val parts = (0 until (all?.length() ?: 0)).mapNotNull { all!!.optJSONObject(it) }
        val tracks = parts.map { p ->
            Track(if (parts.size == 1) title else p.str("part").ifBlank { "$title ${p.optInt("page")}" }, d.optJSONObject("owner")?.str("name").orEmpty(),
                p.optInt("duration").takeIf { it > 0 }, if (parts.size == 1) page else "$page?p=${p.optInt("page")}", picture)
        }
        if (part != null || tracks.size == 1) return tracks.getOrNull((part ?: 1) - 1)?.let { SearchResult(it.title, listOf(it)) }
        return if (tracks.isEmpty()) null else SearchResult(tr("歌单：$title", "Playlist: $title"), tracks, collection = title)
    }

    private fun <T> asked(page: String, question: (id: String, part: Int) -> T?): T? = try {
        video.find(page)?.let { m -> question(m.groupValues[1], Regex("(?:^|&)p=(\\d{1,4})").find(m.groupValues[2])?.groupValues?.get(1)?.toInt() ?: 1) }
    } catch (e: IOException) {
        null
    } catch (e: JSONException) {
        null
    }

    private fun played(id: String, part: JSONObject?): String? {
        val cid = part?.optLong("cid") ?: 0L
        return if (cid <= 0) null else ask("player/playurl", "bvid" to id, "cid" to "$cid", "fnval" to "16")
    }

    private fun streams(json: String, kind: String): List<JSONObject> {
        val rows = JSONObject(json).optJSONObject("data")?.optJSONObject("dash")?.optJSONArray(kind)
        return (0 until (rows?.length() ?: 0)).mapNotNull { rows!!.optJSONObject(it) }
    }

    /** The addresses of the best sound in the player's answer, regular servers first. */
    internal fun parseSounds(json: String, most: Int? = null): List<String> {
        val all = streams(json, "audio").filter { it.str("codecs").startsWith("mp4a") }.sortedBy { it.optLong("bandwidth") }
        return addresses(if (most == null) all.lastOrNull() else all.lastOrNull { it.optLong("bandwidth") <= most * 1_000L } ?: all.firstOrNull())
    }

    /** The same for the largest picture up to [height]: H.264, which every device shows, before HEVC. */
    internal fun parseVideo(json: String, height: Int): List<String> {
        fun side(o: JSONObject) = minOf(o.optInt("width"), o.optInt("height"))
        val fitting = streams(json, "video").filter { side(it) in 1..height }
        val kind = listOf("avc1", "hev1", "hvc1").firstOrNull { k -> fitting.any { it.str("codecs").startsWith(k) } } ?: return emptyList()
        return addresses(fitting.filter { it.str("codecs").startsWith(kind) }.maxWithOrNull(compareBy({ side(it) }, { it.optLong("bandwidth") })))
    }

    private fun addresses(best: JSONObject?): List<String> {
        if (best == null) return emptyList()
        val spare = best.optJSONArray("backupUrl")
        return (listOf(best.str("baseUrl")) + (0 until (spare?.length() ?: 0)).map { spare!!.optString(it) })
            .mapNotNull { url -> url.toHttpUrlOrNull()?.takeIf { it.isHttps }?.let { url to it } }
            // Viewers' own devices also serve parts, on odd ports, and come and go.
            .sortedBy { (_, u) -> (if (u.host in unwilling) 4 else 0) + (if (u.port != 443 || "mcdn" in u.host) 2 else 0) + (if ("akamai" in u.host) 1 else 0) }
            .map { it.first }
    }

    private val files = http.newBuilder().callTimeout(0, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    /** Copies what is at [url] into [file]; all of it or an exception. [progress] gets percentages. Blocking. */
    fun save(url: String, file: File, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        // Some of the servers refuse a request that names no range.
        val request = Request.Builder().url(url).apply { headers.forEach { header(it.key, it.value) } }.header("Range", "bytes=0-").build()
        files.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body!!
            val all = body.contentLength()
            if (all > MAX_BYTES) throw IOException("too large")
            var done = 0L
            var told = 0
            file.outputStream().use { out ->
                val input = body.byteStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (cancelled()) throw CancellationException()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (done > MAX_BYTES) throw IOException("too large")
                    val percent = if (all > 0) (done * 100 / all).toInt().coerceAtMost(99) else 0
                    if (percent > told) { told = percent; progress(percent.toFloat()) }
                }
            }
            if (done == 0L || all > 0 && done != all) throw IOException("incomplete: $done of $all")
        }
    }
    private const val MAX_BYTES = 600L * 1024 * 1024

    private fun searchSlowly(words: String): List<Candidate> {
        kotlinx.coroutines.runBlocking { App.instance.ready.await() }
        return parse(engineInUse.read {
            YtDlp.run(engineRequest("bilisearch4:$words").addOption("--dump-json").addOption("--ignore-errors").addOption("--no-warnings").addOption("-f", "ba/b"))
        })
    }

    /** yt-dlp's answer, one JSON object a line; results that cannot be read are simply missing. */
    internal fun parse(json: String): List<Candidate> = json.lineSequence().filter { it.startsWith("{") }
        .mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
        .map { Candidate(it.str("title"), it.str("uploader"), it.optDouble("duration", 0.0).toInt(), it.str("webpage_url").replace(Regex("^http://"), "https://")) }
        .filter { it.page.startsWith("https://www.bilibili.com/") }.toList()

    private val different = setOf("伴奏", "翻唱", "改编", "合集")
    private val stage = Regex("(?i)直拍|翻跳|练习室|镜面|舞蹈|编舞|打歌|舞台|人气歌谣|音银|音乐中心|现场|演唱会|fan\\s?cam|dance|choreo|mirror|practice|encore|\\bstage\\b|music ?(bank|core)|inkigayo|countdown|choom|fitness|\\blive\\b")
    private val musicVideo = Regex("(?i)\\bm/?v\\b|music video|official video")
    private val talk = Regex("(?i)reaction|反应|教学|教程|解析|盘点|混剪|[他琴鼓斯简乐态]谱|架子鼓|铃声|片段|试听|预告|teaser|联名|开箱|挑战|challenge|倍速|sped ?up|slowed|8d")
    private val filler = setOf("the", "and", "background", "music", "song", "copyright", "free", "best", "new")
    private val good = Regex("(?i)无损|hi-?res|flac|官方|official|完整|\\bmv\\b|音源")

    /** The best one that is this song in this version and about as long. */
    internal fun pick(rows: List<Candidate>, title: String, artist: String, seconds: Int?): String? {
        val names = songNames(title, artist)
        val singers = names.singers.map(::squash).filter { it.length >= 2 }
        val wanted = names.songs.map(::squash).filter { it.isNotEmpty() }
        val version = versionHint(title).takeIf { it in different }
        val onStage = stage.containsMatchIn(title)
        val film = musicVideo.containsMatchIn(title)
        val strict = rows.mapNotNull { c ->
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
        }.maxByOrNull { it.first }?.second
        // Titles that say who sings in an unusual way: nearly all of their words and the same length will do.
        val words = localSearchKey(title).replace(decoration, " ").split(SEPARATORS).filter { it.length >= 3 && it.all { c -> c.code < 128 } && it !in filler }.distinct()
        val loose = if (strict != null || seconds == null || words.size < 3) null else rows.filter { c ->
            val text = squash(c.title + " " + c.uploader)
            abs(c.seconds - seconds) <= 2 && versionHint(c.title).takeIf { it in different } == version && !talk.containsMatchIn(c.title) &&
                words.count { it in text } * 5 >= words.size * 4
        }.minByOrNull { abs(it.seconds - seconds) }
        return (strict ?: loose)?.also { Log.i("SecondSource", "“$title” (${seconds}s) -> “${it.title}” by ${it.uploader} (${it.seconds}s)") }?.page
    }
}
