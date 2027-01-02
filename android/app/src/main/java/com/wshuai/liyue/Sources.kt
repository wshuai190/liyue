package com.wshuai.liyue

import com.wshuai.liyue.player.isYouTube
import kotlin.concurrent.read
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Finding music: search on several sites at once, and links to those or to lists of songs elsewhere. */
@OptIn(ExperimentalCoroutinesApi::class)
object Sources {

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private val SPOTIFY_RE =
        Regex("""(?:open\.spotify\.com/(?:intl-[\w-]+/)?|spotify:)(track|album|playlist|artist)[/:]([A-Za-z0-9]+)""")
    private val URL_RE = Regex("""https?://\S+""")

    private val http = Http.base.newBuilder()
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Blocking – call from a background thread. */
    fun resolve(input: String): SearchResult {
        val text = input.trim()
        require(text.isNotEmpty()) { tr("请输入歌名或粘贴链接", "Enter a song or paste a link") }
        SPOTIFY_RE.find(text)?.let { return spotify(it.groupValues[1], it.groupValues[2]) }
        // Shared text from apps often looks like "Check this out https://youtu.be/xyz"
        URL_RE.find(text)?.let { return Catalogues.listed(it.value) ?: linked(it.value) ?: youtubeUrl(it.value) }
        return youtubeSearch(text)
    }

    // ------------------------------------------------------------------ all sites at once

    /** How long the other sites may take once the first one that matters has answered. */
    private const val GRACE_MS = 700L
    private const val FROM_OTHERS = 8

    /** Replaced by tests: what each site finds for some words, by its rank. */
    @Volatile internal var sites: List<(String) -> List<Track>> = listOf(
        { q -> youtubeSearch(q).tracks }, { q -> SecondSource.tracks(q) }, { q -> SoundCloud.search(q, 20).map { it.track() } },
        { q -> NetEase.search(q, 20) },
    )

    /**
     * Asks all sites at once. The first list has what came in time; what comes later is added below it, so that
     * nothing moves under a finger. Fails only when no site has anything to show.
     */
    fun everywhere(words: String, refused: Boolean = SecondSource.refusing()): Flow<SearchResult> = channelFlow {
        val asked = sites.map { site -> async(Dispatchers.IO) { runCatching { runInterruptible { site(words) } } } }
        // While YouTube refuses, what can be heard at once matters more than its own list.
        asked[if (refused) 1 else 0].await()
        withTimeoutOrNull(GRACE_MS) { asked.joinAll() }
        if (asked.none { it.isCompleted && it.getCompleted().getOrNull()?.isNotEmpty() == true }) asked.joinAll()
        val early = asked.map { a -> a.takeIf { it.isCompleted }?.getCompleted()?.getOrNull() }
        val meant = SecondSource.isTalk(words)
        fun best(n: Int, list: List<Track>?) = list.orEmpty().let { all ->
            if (n == 0) all else orderResults(words, SearchResult("", all.filter { (it.durationSec ?: 0) in 45..1_800 && fits(words, it) && (meant || !SecondSource.isTalk(it.title)) })).tracks.take(FROM_OTHERS)
        }
        val mixed = mix(early.mapIndexed(::best), if (refused) listOf(1, 2, 1, 1) else listOf(2, 1, 1, 1))
        if (mixed.isEmpty()) asked.firstNotNullOfOrNull { it.getCompleted().exceptionOrNull() }?.let { throw it }
        // Anyone puts up anything on SoundCloud; and what YouTube does not play now is no use at the top.
        val first = orderResults(words, SearchResult("“$words”", mixed)) { t -> t.url.orEmpty().let { SoundCloud.owns(it) || refused && isYouTube(it) } }
        send(first)
        val late = asked.indices.filter { early[it] == null }.flatMap { best(it, asked[it].await().getOrNull()) }
        if (late.isNotEmpty()) send(first.copy(tracks = first.tracks + late))
    }

    /** Takes [shares] songs from each list in turn, so that every site shows up near the top. */
    internal fun mix(lists: List<List<Track>>, shares: List<Int>): List<Track> {
        val rest = lists.map { ArrayDeque(it) }
        return buildList { while (rest.any { it.isNotEmpty() }) rest.forEachIndexed { i, r -> repeat(shares.getOrElse(i) { 1 }) { r.removeFirstOrNull()?.let(::add) } } }
    }

    // ------------------------------------------------------------------ YouTube
    private fun ytJson(target: String): JSONObject {
        val ctx = App.instance
        // Just after installing, the engine may still be unpacking.
        kotlinx.coroutines.runBlocking { ctx.ready.await() }
        val work = java.io.File(ctx.cacheDir, "search/${System.nanoTime()}")
        try {
            val req = engineRequest(target)
                .addOption("--flat-playlist")
                .addOption("-J")
                .addOption("--no-warnings")
            return JSONObject(engineInUse.read { YtDlp.run(req) })
        } finally {
            work.deleteRecursively()
        }
    }

    /** Asks YouTube's own search page directly, which takes a fraction of a second; yt-dlp is the way when that fails. */
    private fun youtubeSearch(query: String): SearchResult {
        try {
            val tracks = quickSearch(query)
            if (tracks.isNotEmpty()) return SearchResult("“$query”", tracks)
        } catch (e: java.io.InterruptedIOException) {
            if (Thread.currentThread().isInterrupted) throw e
        } catch (e: java.io.IOException) {
            // Below.
        } catch (e: org.json.JSONException) {
            // Below.
        }
        return slowSearch(query)
    }

    private fun quickSearch(query: String): List<Track> {
        val body = JSONObject().put("query", query).put("params", "EgIQAQ==")   // videos only
            .put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", "2.20261201.00.00").put("hl", "zh-CN").put("gl", "US")))
        val request = Request.Builder().url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return searchRows(answer(request))
    }

    /** What YouTube's own search shows, without the engine as the way out: for looking up a song by its name. */
    internal fun onYouTube(words: String): List<Track> = try { quickSearch(words) } catch (e: org.json.JSONException) { throw java.io.IOException("unreadable answer", e) }

    private fun answer(request: Request): String = quick.newCall(request).execute().use { r ->
        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
        r.body!!.string()
    }

    /**
     * What is behind a link to one song, asked from the site directly. That takes a second, needs no engine, and
     * names a YouTube video also while YouTube refuses the engine, so that the same song can be found elsewhere.
     * Null leaves the link to the engine.
     */
    private fun linked(url: String): SearchResult? = try {
        videoId(url)?.let(::youtubeVideo) ?: SoundCloud.listed(url) ?: SecondSource.listed(url)
    } catch (e: java.io.IOException) {
        if (Thread.currentThread().isInterrupted) throw e
        null
    } catch (e: org.json.JSONException) {
        null
    }

    /** The id of the one video a YouTube link is about; null for lists and everything else. */
    internal fun videoId(url: String): String? {
        val u = url.toHttpUrlOrNull()?.takeIf { it.queryParameter("list") == null } ?: return null
        val id = when (u.host.removePrefix("www.").removePrefix("m.").removePrefix("music.")) {
            "youtu.be" -> u.pathSegments.first()
            "youtube.com" -> if (u.encodedPath == "/watch") u.queryParameter("v") else if (u.pathSegments[0] == "shorts") u.pathSegments.getOrNull(1) else null
            else -> null
        }
        return id?.takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }
    }

    private fun youtubeVideo(id: String): SearchResult? {
        val page = "https://www.youtube.com/watch?v=$id"
        val ask = "https://www.youtube.com/oembed?format=json".toHttpUrl().newBuilder().addQueryParameter("url", page).build()
        val about = JSONObject(answer(Request.Builder().url(ask).build()))
        val title = about.str("title").ifBlank { return null }
        val by = about.str("author_name")
        // Only the search tells the length, by which the song is recognised elsewhere.
        val listed = try { quickSearch("$by $title").firstOrNull { it.url == page } } catch (e: java.io.IOException) { null } catch (e: org.json.JSONException) { null }
        return SearchResult(title, listOf(listed ?: Track(title, by, url = page, thumbnail = "https://i.ytimg.com/vi/$id/mqdefault.jpg")))
    }

    private val quick = http.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()

    /** The videos in a search answer, wherever in it they are. */
    internal fun searchRows(json: String): List<Track> {
        val out = mutableListOf<Track>()
        fun text(o: JSONObject?): String = o?.str("simpleText")?.ifBlank { null }
            ?: o?.optJSONArray("runs")?.let { r -> (0 until r.length()).joinToString("") { r.optJSONObject(it)?.str("text").orEmpty() } }.orEmpty()
        fun walk(x: Any?) {
            when (x) {
                is JSONArray -> for (i in 0 until x.length()) walk(x.opt(i))
                is JSONObject -> {
                    val v = x.optJSONObject("videoRenderer")
                    if (v == null) { for (k in x.keys()) walk(x.opt(k)); return }
                    val id = v.str("videoId")
                    val title = text(v.optJSONObject("title"))
                    // Without a length it is a live broadcast.
                    val seconds = text(v.optJSONObject("lengthText")).split(':').fold(0) { sum, n -> sum * 60 + (n.trim().toIntOrNull() ?: return) }
                    if (id.length == 11 && title.isNotBlank() && seconds > 0) out += Track(title, text(v.optJSONObject("ownerText")).ifBlank { text(v.optJSONObject("longBylineText")) },
                        seconds, "https://www.youtube.com/watch?v=$id", "https://i.ytimg.com/vi/$id/mqdefault.jpg")
                }
            }
        }
        walk(JSONObject(json))
        return out.distinctBy { it.url }
    }

    private fun slowSearch(query: String, limit: Int = 25): SearchResult {
        val info = ytJson("ytsearch$limit:$query")
        val tracks = info.optJSONArray("entries").toTracks()
        return SearchResult("“$query”", tracks)
    }

    private fun youtubeUrl(url: String): SearchResult {
        val info = ytJson(url)
        val entries = info.optJSONArray("entries")
        if (entries != null) {
            val name = info.str("title").ifBlank { "Playlist" }
            return SearchResult(tr("歌单：$name", "Playlist: $name"), entries.toTracks(), collection = name)
        }
        val t = entryToTrack(info)
        return SearchResult(info.str("title").ifBlank { "Video" }, listOfNotNull(t))
    }

    private fun JSONArray?.toTracks(): List<Track> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it)?.let(::entryToTrack) }
    }

    private fun entryToTrack(e: JSONObject): Track? {
        val title = e.str("title")
        if (title.isBlank() || title == "[Private video]" || title == "[Deleted video]") return null
        val id = e.str("id")
        var url = e.str("webpage_url").ifBlank { e.str("url") }
        val isYoutube = e.str("ie_key").contains("Youtube", true) ||
            e.str("extractor").contains("youtube", true) || url.contains("youtu")
        if (!url.startsWith("http") && id.isNotBlank()) url = "https://www.youtube.com/watch?v=$id"
        val thumb = when {
            isYoutube && id.isNotBlank() -> "https://i.ytimg.com/vi/$id/mqdefault.jpg"
            e.str("thumbnail").isNotBlank() -> e.str("thumbnail")
            else -> e.optJSONArray("thumbnails")?.let { arr ->
                if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.str("url") else null
            }
        }
        val dur = e.optDouble("duration", Double.NaN)
        return Track(
            title = title,
            artist = e.str("channel").ifBlank { e.str("uploader") },
            durationSec = if (dur.isNaN()) null else dur.toInt(),
            url = url,
            thumbnail = thumb,
            source = Source.YOUTUBE,
        )
    }

    // ------------------------------------------------------------------ Spotify
    /** Reads the public Spotify embed page (no login / API key needed). */
    private fun spotify(kind: String, sid: String): SearchResult {
        val req = Request.Builder()
            .url("https://open.spotify.com/embed/$kind/$sid")
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en")
            .build()
        val html = http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error(tr("Spotify 返回 HTTP ${resp.code}", "Spotify answered HTTP ${resp.code}"))
            resp.body?.string().orEmpty()
        }
        val m = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html) ?: error(tr("读不了这个 Spotify 链接（页面格式可能变了）", "Could not read this Spotify link (the page format may have changed)"))
        val entity = findKey(JSONObject(m.groupValues[1]), "entity") as? JSONObject
            ?: error(tr("没找到这个 Spotify 内容，链接是公开的吗？", "Spotify item not found. Is the link public?"))

        val name = clean(entity.str("name").ifBlank { entity.str("title") }).ifBlank { "Spotify" }
        val cover = cover(entity)

        if (kind == "track") {
            val artistsArr = entity.optJSONArray("artists")
            var artists = if (artistsArr != null)
                (0 until artistsArr.length()).joinToString(", ") { clean(artistsArr.optJSONObject(it)?.str("name") ?: "") }
            else ""
            if (artists.isBlank()) artists = clean(entity.str("subtitle"))
            val dur = entity.optLong("duration", 0)
            val t = Track(name, artists, if (dur > 0) (dur / 1000).toInt() else null,
                url = "https://open.spotify.com/track/$sid", thumbnail = cover, source = Source.SPOTIFY)
            return SearchResult(tr("Spotify 单曲：$name", "Spotify track: $name"), listOf(t))
        }

        val list = entity.optJSONArray("trackList") ?: JSONArray()
        val tracks = (0 until list.length()).mapNotNull { i ->
            val it = list.optJSONObject(i) ?: return@mapNotNull null
            val title = clean(it.str("title"))
            if (title.isBlank()) return@mapNotNull null
            val dur = it.optLong("duration", 0)
            Track(
                title = title,
                artist = clean(it.str("subtitle")),
                durationSec = if (dur > 0) (dur / 1000).toInt() else null,
                url = it.str("uri").removePrefix("spotify:track:").let { id -> "https://open.spotify.com/track/$id" }.takeIf(::isNamed),
                thumbnail = cover,
                album = if (kind == "album") name else null,
                source = Source.SPOTIFY,
            )
        }
        // The public page shows the first hundred songs, and of a singer the ten that are played most.
        val title = if (kind == "artist") tr("$name · Spotify 上最热的 ${tracks.size} 首", "$name · the ${tracks.size} most played on Spotify")
            else if (tracks.size == 100) tr("$name（Spotify 网页最多公开前 100 首）", "$name (Spotify's site shows no more than the first 100)") else name
        return SearchResult(title, tracks, collection = name)
    }

    private fun cover(entity: JSONObject): String? {
        val sources = entity.optJSONObject("coverArt")?.optJSONArray("sources")
            ?: entity.optJSONObject("visualIdentity")?.optJSONArray("image")
            ?: return null
        val imgs = (0 until sources.length()).mapNotNull { sources.optJSONObject(it) }
            .sortedBy { it.optInt("maxWidth", it.optInt("width", 0)) }
        return (imgs.firstOrNull { it.optInt("maxWidth", it.optInt("width", 0)) >= 64 } ?: imgs.firstOrNull())
            ?.str("url")
    }

    private fun findKey(obj: Any?, key: String): Any? {
        when (obj) {
            is JSONObject -> {
                if (obj.has(key) && !obj.isNull(key)) return obj.get(key)
                for (k in obj.keys()) findKey(obj.opt(k), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until obj.length()) findKey(obj.opt(i), key)?.let { return it }
        }
        return null
    }

    private fun clean(s: String) = s.replace(' ', ' ').replace(com.wshuai.liyue.player.SPACES, " ").trim()
}

/** optString that returns "" instead of "null" for JSON null. */
internal fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")
