package com.wshuai.liyue

import android.util.Log
import com.wshuai.liyue.player.lyricQuery
import com.wshuai.liyue.player.sameSong
import com.wshuai.liyue.player.songIdOf
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import org.json.JSONObject

/**
 * The same song on Bilibili, for when YouTube turns this network away ("confirm you're not a bot").
 * That check is respected, not worked around: the song is looked up elsewhere instead.
 */
internal object SecondSource {
    private class Song(val title: String, val artist: String, val seconds: Int?)
    private val songs = ConcurrentHashMap<String, Song>()
    private val found = ConcurrentHashMap<String, String>()
    private const val SAME_LENGTH_SEC = 20

    fun refused(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(6).any { YouTubeCookies.isBotCheck(it.message) }

    /** Remembers what a page is called, so that its song can be looked up if the page itself is refused. */
    fun note(page: String, title: String, artist: String, seconds: Int? = null) {
        if (songs.size > 2_000) songs.clear()
        songs[page] = Song(title, artist, seconds ?: songs[page]?.seconds)
    }

    /** [find] for a page given to [note] before. */
    fun find(page: String): String? = found[page] ?: songs[page]?.let { find(page, it.title, it.artist, it.seconds) }

    /** The page found earlier for [page], so that a song is only looked up once. */
    fun known(page: String): String? = found[page]

    /** Blocking. Null when nothing there is clearly the same recording. */
    fun find(page: String, title: String, artist: String, seconds: Int?): String? = found[page] ?: run {
        val (song, singer) = lyricQuery(title, artist)
        val words = "$song $singer".trim().ifEmpty { title }
        val answer = YoutubeDL.getInstance().execute(
            YoutubeDLRequest("bilisearch4:$words").addOption("--dump-json").addOption("--ignore-errors")
                .addOption("--no-warnings").addOption("-f", "ba/b"))
        val rows = parse(answer.out)
        pick(rows, title, artist, seconds).also { Log.i("SecondSource", "$words: ${rows.size} results, chose $it") }?.also { found[page] = it }
    }

    internal class Candidate(val title: String, val uploader: String, val seconds: Int, val page: String)

    /** One JSON object a line; results that cannot be read are simply missing. */
    internal fun parse(json: String): List<Candidate> {
        return json.lineSequence().filter { it.startsWith("{") }.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
            .map { Candidate(it.str("title"), it.str("uploader"), it.optDouble("duration", 0.0).toInt(), it.str("webpage_url").replace(Regex("^http://"), "https://")) }
            .filter { it.page.startsWith("https://www.bilibili.com/") }.toList()
    }

    /** The first one that is this song in this version and about as long. */
    internal fun pick(rows: List<Candidate>, title: String, artist: String, seconds: Int?): String? {
        val wanted = listOf(songIdOf(title, artist))
        return rows.firstOrNull { c ->
            sameSong(c.title, "", wanted) && (if (seconds != null && seconds > 0) abs(c.seconds - seconds) <= SAME_LENGTH_SEC else c.seconds in 60..600)
        }?.page
    }
}
