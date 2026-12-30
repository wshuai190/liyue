package com.wshuai.liyue

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

/** One line of a public chart: names and a picture, nothing playable. [artwork] is empty when there is none. */
internal data class ChartSong(
    val rank: Int, val name: String, val artist: String, val artwork: String, val released: LocalDate? = null,
) {
    val query: String get() = "$artist $name".trim().take(200)

    fun isNew(today: LocalDate): Boolean = released != null && released.isAfter(today.minusDays(NEW_FOR_DAYS))
}

private const val NEW_FOR_DAYS = 90L

private fun JSONObject.words(key: String) = (opt(key) as? String)?.trim()?.take(160).orEmpty()

/** Reads Apple's marketing RSS (JSON flavour). Anything that is not such a feed gives an empty list. */
internal fun parseChart(json: String): List<ChartSong> {
    val rows = try {
        JSONObject(json).optJSONObject("feed")?.optJSONArray("results")
    } catch (_: JSONException) {
        null
    } ?: return emptyList()
    return (0 until rows.length()).mapNotNull { i ->
        val row = rows.optJSONObject(i) ?: return@mapNotNull null
        val name = row.words("name")
        val artist = row.words("artistName")
        if (name.isEmpty() || artist.isEmpty()) return@mapNotNull null
        // Pictures are only ever loaded from Apple's own image servers.
        val art = (row.opt("artworkUrl100") as? String)?.toHttpUrlOrNull()
            ?.takeIf { it.isHttps && it.host.endsWith(".mzstatic.com") }?.toString().orEmpty()
        ChartSong(i + 1, name, artist, art.replace("/100x100bb.", "/200x200bb."),
            runCatching { LocalDate.parse(row.words("releaseDate")) }.getOrNull())
    }
}

/** The most played songs on Apple Music in Taiwan, refreshed at most every six hours. */
internal object Charts {
    private const val URL = "https://rss.marketingtools.apple.com/api/v2/tw/music/most-played/25/songs.json"
    private const val MAX_BYTES = 500_000L
    private const val FRESH_MS = 6L * 60 * 60 * 1000
    private const val RETRY_MS = 10L * 60 * 1000

    // OkHttp keeps no cookies unless it is given a jar.
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(10, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
    private val lock = Mutex()
    private var failedAt: Long? = null

    /** The last chart shown since the app started, for drawing it at once. */
    @Volatile var latest: List<ChartSong> = emptyList()
        private set

    /** The saved chart, however old; empty when there is none. */
    suspend fun cached(ctx: Context): List<ChartSong> = withContext(Dispatchers.IO) {
        if (latest.isEmpty()) latest = try {
            file(ctx).takeIf { it.exists() }?.let { parseChart(it.readText()) }.orEmpty()
        } catch (e: IOException) {
            Log.w("Charts", "Could not read the saved chart", e)
            emptyList()
        }
        latest
    }

    /** Fetches the chart when the saved one is too old. Null when it is still fresh or cannot be loaded. */
    suspend fun refresh(ctx: Context): List<ChartSong>? = withContext(Dispatchers.IO) {
        lock.withLock {
            val saved = file(ctx)
            val age = System.currentTimeMillis() - saved.lastModified()
            val waiting = failedAt?.let { SystemClock.elapsedRealtime() - it < RETRY_MS } ?: false
            if (waiting || saved.exists() && age in 0 until FRESH_MS) return@withLock null
            try {
                val raw = fetch()
                val songs = parseChart(raw)
                if (songs.isEmpty()) throw IOException("The chart is empty")
                latest = songs
                failedAt = null
                val temp = File(saved.path + ".tmp")
                temp.writeText(raw)
                if (!temp.renameTo(saved)) throw IOException("Could not replace ${saved.name}")
                songs
            } catch (e: IOException) {
                Log.w("Charts", "Could not refresh the chart", e)
                failedAt = SystemClock.elapsedRealtime()
                null
            }
        }
    }

    private fun fetch(): String = http.newCall(Request.Builder().url(URL).build()).execute().use {
        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
        val source = (it.body ?: throw IOException("No body")).source()
        if (source.request(MAX_BYTES + 1)) throw IOException("The chart is too large")
        source.readUtf8()
    }

    private fun file(ctx: Context) = File(ctx.applicationContext.cacheDir, "chart_tw.json")
}
