package com.wshuai.liyue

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
    private val found = ConcurrentHashMap<String, String>()
    private const val SAME_LENGTH_SEC = 20

    fun refused(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(4).any { YouTubeCookies.isBotCheck(it.message) }

    /** The page found earlier for [page], so that a song is only looked up once. */
    fun known(page: String): String? = found[page]

    /** Blocking. Null when nothing there is clearly the same recording. */
    fun find(page: String, title: String, artist: String, seconds: Int?): String? = found[page] ?: run {
        val (song, singer) = lyricQuery(title, artist)
        val words = "$song $singer".trim().ifEmpty { title }
        val answer = YoutubeDL.getInstance().execute(
            YoutubeDLRequest("bilisearch6:$words").addOption("-J").addOption("--no-warnings").addOption("--ignore-errors").addOption("-f", "ba/b"))
        pick(parse(answer.out), title, artist, seconds)?.also { found[page] = it }
    }

    internal class Candidate(val title: String, val uploader: String, val seconds: Int, val page: String)

    private fun parse(json: String): List<Candidate> {
        val rows = JSONObject(json).optJSONArray("entries") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            .map { Candidate(it.str("title"), it.str("uploader"), it.optDouble("duration", 0.0).toInt(), com.wshuai.liyue.ui.secure(it.str("webpage_url"))) }
            .filter { it.page.startsWith("https://www.bilibili.com/") }
    }

    /** The first one that is this song in this version and about as long. */
    internal fun pick(rows: List<Candidate>, title: String, artist: String, seconds: Int?): String? {
        val wanted = listOf(songIdOf(title, artist))
        return rows.firstOrNull { c ->
            sameSong(c.title, "", wanted) && (if (seconds != null && seconds > 0) abs(c.seconds - seconds) <= SAME_LENGTH_SEC else c.seconds in 60..600)
        }?.page
    }
}
