package com.wshuai.liyue

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Songs on SoundCloud, asked the way its own web page asks for a visitor who has not signed in. Only what such a
 * visitor hears in full is used: previews of thirty seconds and protected (encrypted) songs are left out.
 */
internal object SoundCloud {
    private const val SITE = "https://soundcloud.com/"
    private const val API = "https://api-v2.soundcloud.com/"
    private const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    val headers = mapOf("User-Agent" to BROWSER)

    /** One sound of a song: [mp3] or AAC, and where to ask for its current address. */
    internal class Sound(val ask: String, val kbps: Int, val mp3: Boolean)
    /** A song that can be heard in full, its [sounds] from the best to the smallest. */
    internal class Song(
        val title: String, val artist: String, val uploader: String, val seconds: Int, val page: String,
        val picture: String?, val sounds: List<Sound>, val pass: String,
    ) {
        /** The best sound, or the best one up to so many kbps. */
        fun sound(most: Int? = null): Sound = sounds.firstOrNull { most == null || it.kbps <= most } ?: sounds.last()
        fun track() = Track(title, artist.ifBlank { uploader }, seconds, page, picture)
    }

    private val song = Regex("^https://(?:www\\.|m\\.)?soundcloud\\.com/([\\w-]+)/([\\w-]+)/?(?:[?#].*)?$")
    private val set = Regex("^https://(?:www\\.|m\\.)?soundcloud\\.com/[\\w-]+/sets/[\\w-]+")
    /** Pages of the site itself, which have two parts as well. */
    private val noUser = setOf("discover", "stream", "you", "search", "charts", "pages", "settings", "upload", "tags", "jobs", "imprint")
    private val noSong = setOf("sets", "tracks", "albums", "popular-tracks", "reposts", "likes", "followers", "following", "comments")

    /** Whether [page] is a song there. */
    fun owns(page: String): Boolean = song.find(page)?.let { it.groupValues[1] !in noUser && it.groupValues[2] !in noSong } == true

    // ------------------------------------------------------------------ asking

    private val http by lazy { Http.base.newBuilder().callTimeout(10, TimeUnit.SECONDS).build() }
    private fun notes() = App.instance.getSharedPreferences("soundcloud", 0)
    private class Unwelcome(code: Int) : IOException("HTTP $code")

    /** The number the site gives its own page to ask with; it changes now and then. */
    private fun visitor(old: String?): String = synchronized(this) {
        notes().getString("visitor", null)?.takeIf { it != old }?.let { return it }
        val scripts = Regex("<script[^>]+src=\"(https://[^\"]+\\.js)\"").findAll(text(SITE)).map { it.groupValues[1] }.toList()
        val found = scripts.asReversed().firstNotNullOfOrNull { runCatching { scan(it) }.getOrNull() } ?: throw IOException("SoundCloud has changed")
        notes().edit().putString("visitor", found).apply()
        found
    }

    /** Fetches that number ahead of the first search, which would otherwise wait a second for it. */
    fun prepare() {
        if (notes().contains("visitor") || !preparing.compareAndSet(false, true)) return
        kotlin.concurrent.thread(isDaemon = true) { try { visitor(null) } catch (e: IOException) { preparing.set(false) } }
    }
    private val preparing = java.util.concurrent.atomic.AtomicBoolean()

    private fun text(url: String) = http.newCall(Request.Builder().url(url).header("User-Agent", BROWSER).build()).execute().use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        r.body!!.string()
    }

    /** Reads a script only as far as needed: it has three megabytes. */
    private fun scan(script: String): String? = http.newCall(Request.Builder().url(script).header("User-Agent", BROWSER).build()).execute().use { r ->
        if (!r.isSuccessful) return null
        val input = r.body!!.charStream()
        val buffer = CharArray(64 * 1024)
        var found: String? = null
        var rest = ""
        while (found == null) {
            val n = input.read(buffer)
            if (n < 0) break
            val part = rest + String(buffer, 0, n)
            found = visitorIn(part)
            rest = part.takeLast(80)
        }
        found
    }

    private val number = Regex("client_id\\s*[:=]\\s*\"([0-9A-Za-z]{32})\"")
    internal fun visitorIn(script: String): String? = number.find(script)?.groupValues?.get(1)

    private fun ask(url: HttpUrl): String {
        fun once(id: String) = http.newCall(
            Request.Builder().url(url.newBuilder().setQueryParameter("client_id", id).build()).header("User-Agent", BROWSER).build(),
        ).execute().use { r ->
            if (r.code == 401 || r.code == 403) throw Unwelcome(r.code)
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body!!.string()
        }
        val id = visitor(null)
        return try { once(id) } catch (e: Unwelcome) { once(visitor(id)) }
    }

    private fun api(path: String, vararg parameters: Pair<String, String>): HttpUrl =
        (API + path).toHttpUrl().newBuilder().apply { parameters.forEach { addQueryParameter(it.first, it.second) } }.build()

    // ------------------------------------------------------------------ songs

    /** Songs seen lately, so that playing one of them needs one question less. */
    private val seen = ConcurrentHashMap<String, Pair<Long, Song>>()
    private fun keep(songs: List<Song>) = songs.also {
        if (seen.size > 500) seen.clear()
        it.forEach { s -> seen[s.page] = System.currentTimeMillis() to s }
    }

    /** Blocking. */
    fun search(words: String, most: Int): List<Song> = keep(read(ask(api("search/tracks", "q" to words, "limit" to "$most"))))

    /** The song of a page; null when it cannot be heard in full without signing in. Blocking. */
    fun song(page: String): Song? {
        if (!owns(page)) return null
        seen[page]?.takeIf { System.currentTimeMillis() - it.first < 20 * 60_000L }?.let { return it.second }
        return keep(read(ask(api("resolve", "url" to page.substringBefore('?'))))).firstOrNull()
    }

    /** What is behind a link: one song, or the songs of a set. Null for other links. Blocking. */
    fun listed(link: String): SearchResult? {
        if (owns(link)) return song(link)?.let { SearchResult(it.title, listOf(it.track())) }
        if (!set.containsMatchIn(link)) return null
        val about = JSONObject(ask(api("resolve", "url" to link.substringBefore('?'))))
        val rows = about.optJSONArray("tracks") ?: return null
        // Only the first few come with their description.
        val ids = (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.optLong("id")?.takeIf { id -> id > 0 } }.take(500)
        val songs = ids.chunked(50).flatMap { some ->
            val byId = HashMap<Long, Song>()
            val answer = JSONArray(ask(api("tracks", "ids" to some.joinToString(","))))
            for (i in 0 until answer.length()) answer.optJSONObject(i)?.let { o -> song(o)?.let { byId[o.optLong("id")] = it } }
            keep(some.mapNotNull { byId[it] })
        }
        val title = about.str("title").ifBlank { "SoundCloud" }
        return if (songs.isEmpty()) null else SearchResult(tr("歌单：$title", "Playlist: $title"), songs.map { it.track() }, collection = title)
    }

    /** The songs in an answer: a list of them or one alone. */
    internal fun read(json: String): List<Song> = try {
        val o = JSONObject(json)
        val rows = o.optJSONArray("collection")
        if (rows == null) listOfNotNull(song(o)) else (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.let(::song) }
    } catch (e: JSONException) {
        throw IOException("unreadable answer", e)
    }

    private fun song(o: JSONObject): Song? {
        val page = o.str("permalink_url").substringBefore('?').replace("http://", "https://")
        val length = o.optLong("full_duration", o.optLong("duration"))
        val whole = o.str("policy") !in setOf("SNIP", "BLOCK") && length > 0 && o.optLong("duration") >= length - 1_000
        if (!whole || !owns(page) || o.str("title").isBlank()) return null
        val rows = o.optJSONObject("media")?.optJSONArray("transcodings") ?: return null
        val sounds = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.mapNotNull { t ->
            val preset = t.str("preset")
            val mp3 = preset.startsWith("mp3")
            // Without exception "hls": "progressive" is only there for old songs, the others are protected.
            if (t.optJSONObject("format")?.str("protocol") != "hls" || t.optBoolean("snipped") || !mp3 && !preset.startsWith("aac") || !t.str("url").startsWith(API)) null
            else Sound(t.str("url"), Regex("(\\d+)k").find(preset)?.groupValues?.get(1)?.toInt() ?: 128, mp3)
        }.sortedWith(compareBy({ it.mp3 }, { -it.kbps }))
        if (sounds.isEmpty()) return null
        return Song(o.str("title"), o.optJSONObject("publisher_metadata")?.str("artist").orEmpty().trim(), o.optJSONObject("user")?.str("username").orEmpty().trim(),
            (length / 1000).toInt(), page, o.str("artwork_url").takeIf { it.startsWith("https://") }?.replace("-large.", "-t200x200."), sounds, o.str("track_authorization"))
    }

    /** The current address of a sound: a list of its parts, good for about two hours. Blocking. */
    fun address(song: Song, sound: Sound): String =
        JSONObject(ask(sound.ask.toHttpUrl().newBuilder().addQueryParameter("track_authorization", song.pass).build())).str("url")
            .takeIf { it.startsWith("https://") } ?: throw IOException("no address")

    fun address(page: String): String? = song(page)?.let { address(it, it.sound()) }

    // ------------------------------------------------------------------ parts

    /** A list of parts rather than a file. */
    fun isList(url: String): Boolean = url.toHttpUrlOrNull()?.encodedPath?.endsWith(".m3u8") == true

    /** The addresses in a list, in order; joined they are one file. */
    internal fun parts(list: String, from: HttpUrl): List<HttpUrl> {
        if (!list.startsWith("#EXTM3U")) throw IOException("no list")
        // A key would mean that the song is protected.
        if ("#EXT-X-KEY" in list || "#EXT-X-SESSION-KEY" in list) throw IOException("protected")
        return list.lineSequence().mapNotNull { line ->
            val at = if (line.startsWith("#EXT-X-MAP:")) line.substringAfter("URI=\"", "").substringBefore('"') else line.trim().takeIf { it.isNotEmpty() && it[0] != '#' }
            at?.takeIf { it.isNotEmpty() }?.let { from.resolve(it)?.takeIf { u -> u.isHttps } ?: throw IOException("unreadable list") }
        }.toList()
    }

    private val files by lazy { http.newBuilder().callTimeout(30, TimeUnit.SECONDS).build() }

    /** Copies all parts of the list at [url] into [file], four at a time. All of it or an exception. Blocking. */
    fun save(url: String, file: File, cancelled: () -> Boolean, progress: (Float) -> Unit) {
        val parts = parts(text(url), url.toHttpUrl())
        if (parts.size < 2) throw IOException("empty list")
        val helpers = java.util.concurrent.Executors.newFixedThreadPool(4) { r -> Thread(r, "parts").apply { isDaemon = true } }
        try {
            file.outputStream().use { out ->
                val coming = ArrayDeque<java.util.concurrent.Future<ByteArray>>()
                var next = 0
                for (done in parts.indices) {
                    // A few ahead and no more, so that little is held in memory.
                    while (next < parts.size && coming.size < 4) { val part = parts[next++]; coming += helpers.submit<ByteArray> { part(part) } }
                    if (cancelled()) throw CancellationException()
                    out.write(try { coming.removeFirst().get() } catch (e: java.util.concurrent.ExecutionException) { throw IOException(e.cause?.message, e.cause) })
                    progress(((done + 1) * 100f / parts.size).coerceAtMost(99f))
                }
            }
        } finally {
            helpers.shutdownNow()
        }
    }

    private fun part(url: HttpUrl): ByteArray {
        fun once() = files.newCall(Request.Builder().url(url).header("User-Agent", BROWSER).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body!!.bytes()
        }
        return try { once() } catch (e: IOException) { if (Thread.currentThread().isInterrupted) throw e; once() }
    }
}
