package com.wshuai.liyue.player

import com.wshuai.liyue.tr
import android.net.Uri
import com.wshuai.liyue.App
import com.wshuai.liyue.NetEase
import com.wshuai.liyue.SecondSource
import com.wshuai.liyue.SoundCloud
import com.wshuai.liyue.isNamed
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.read
import kotlin.concurrent.thread

// Playing before a download has finished: a public video page is resolved to its audio stream
// with the same engine that downloads it, and the player reads that stream directly.

/** A playable audio address for a page, valid until [expiresAt] (wall-clock ms). */
internal data class StreamAddress(val url: String, val headers: Map<String, String>, val expiresAt: Long)

private const val STREAM_SCHEME = "liyue-stream"
private const val STREAM_ID = "stream:"

/** Media id of a streamed item; local files use their numeric MediaStore id. */
internal fun streamMediaId(pageUrl: String) = STREAM_ID + pageUrl
internal fun isStreamId(mediaId: String) = mediaId.startsWith(STREAM_ID)
internal fun streamPage(mediaId: String) = mediaId.removePrefix(STREAM_ID)

/** The placeholder address the player is given; [StreamResolver] swaps in the real one on load. */
internal fun streamUri(pageUrl: String): Uri =
    Uri.Builder().scheme(STREAM_SCHEME).authority("page").appendQueryParameter("u", pageUrl).build()
internal fun isStreamUri(uri: Uri) = uri.scheme == STREAM_SCHEME
internal fun pageOf(uri: Uri): String? = uri.getQueryParameter("u")

private val youTube = Regex("^https://([a-z]+\\.)?(youtube\\.com|youtu\\.be)/")
private val videoId = Regex("[?&]v=([A-Za-z0-9_-]{11})")
internal fun isYouTube(pageUrl: String) = youTube.containsMatchIn(pageUrl)

/** Cover picture address for a streamed page, when the site has a predictable one. */
internal fun streamThumbnail(pageUrl: String): String? =
    SecondSource.picture(pageUrl) ?: videoId.find(pageUrl)?.let { "https://i.ytimg.com/vi/${it.groupValues[1]}/hqdefault.jpg" }

/**
 * When a resolved address stops working: stream addresses carry their own expiry in an
 * `expire(s)=` or `deadline=` parameter (epoch seconds); two minutes are kept in hand. Without one, 20 minutes.
 */
internal fun streamExpiry(url: String, now: Long): Long {
    val stated = Regex("[?&/](?:expires?|deadline)[=/](\\d{9,11})").find(url)?.groupValues?.get(1)?.toLongOrNull()
    return if (stated != null) stated * 1000 - 120_000 else now + 20 * 60_000
}

/** Reads the audio address and the request headers it needs from the engine's JSON for one page. */
internal fun parseStream(json: String, now: Long): StreamAddress? {
    val info = JSONObject(json)
    // A single chosen format puts its address at the top level; otherwise take the first audio one.
    val source = if (info.optString("url").startsWith("http")) info else
        info.optJSONArray("requested_formats")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .firstOrNull { it.optString("vcodec", "none") == "none" && it.optString("url").startsWith("http") }
        } ?: return null
    val url = source.optString("url")
    if (!url.startsWith("https://")) return null
    val headers = linkedMapOf<String, String>()
    (source.optJSONObject("http_headers") ?: info.optJSONObject("http_headers"))?.let { h ->
        for (k in h.keys()) h.optString(k).takeIf { it.isNotBlank() }?.let { headers[k] = it }
    }
    return StreamAddress(url, headers, streamExpiry(url, now))
}

internal object StreamResolver {
    private val cache = ConcurrentHashMap<String, StreamAddress>()
    private val locks = ConcurrentHashMap<String, Any>()

    /** Told when a song is played from elsewhere because its own page was refused. Called on a loading thread. */
    @Volatile var onSecondSource: (page: String) -> Unit = {}

    fun invalidate(pageUrl: String) {
        NetEase.forget(pageUrl)
        // Whatever went wrong there, another server gets the next try.
        listOfNotNull(pageUrl, SecondSource.known(pageUrl)).forEach { p -> cache.remove(p)?.let { SecondSource.avoid(it.url) } }
    }

    /**
     * The stream for a page, from a short-lived cache or the engine. Blocks; call it off the main
     * thread (the player calls it on its loading thread). Concurrent calls for one page share
     * one lookup.
     */
    @Throws(IOException::class)
    fun resolve(pageUrl: String): StreamAddress { SecondSource.rest(pageUrl); return lookUp(pageUrl) }

    /** The same song elsewhere, while YouTube refuses this network or has not answered yet; null to ask the page itself. Blocking. */
    fun instead(pageUrl: String): String? = if (isNamed(pageUrl)) {
        if (NetEase.sound(pageUrl) != null) null else SecondSource.place(pageUrl)
    } else (SecondSource.known(pageUrl)
        ?: if (isYouTube(pageUrl) && (SecondSource.refusing() || SecondSource.unsure())) runCatching { SecondSource.find(pageUrl) }.getOrNull() else null)
        ?.also { tryAgain(pageUrl) }

    /** Asks YouTube in the background now and then while it refuses, so that it is used again once it answers. */
    fun tryAgain(pageUrl: String) {
        if (isYouTube(pageUrl) && (SecondSource.refusing() || SecondSource.unsure()) && SecondSource.timeToTry())
            thread(isDaemon = true) { ask(pageUrl) }
    }

    /** Asks YouTube itself about a page, whatever is known already; [SecondSource] hears the answer. Blocking. */
    fun ask(pageUrl: String) {
        cache.remove(pageUrl)
        try { lookUp(pageUrl) } catch (e: Exception) { if (!SecondSource.refused(e)) throw e; SecondSource.refusedPage(pageUrl) }
    }

    /** Like [resolve], but falls back to the same song elsewhere when YouTube refuses this network. */
    @Throws(IOException::class)
    fun resolveAnywhere(pageUrl: String): StreamAddress {
        val instead = instead(pageUrl)
        if (instead != null) return if (isYouTube(instead)) resolveAnywhere(instead) else lookUp(instead)
        SecondSource.rest(pageUrl)
        return try {
            lookUp(pageUrl)
        } catch (e: IOException) {
            if (!isYouTube(pageUrl) || !SecondSource.refused(e)) throw e
            SecondSource.refusedPage(pageUrl)
            val other = runCatching { SecondSource.find(pageUrl) }.getOrNull() ?: throw e
            lookUp(other).also { onSecondSource(pageUrl) }
        }
    }

    private fun lookUp(pageUrl: String): StreamAddress {
        cache[pageUrl]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let { return it }
        synchronized(locks.getOrPut(pageUrl) { Any() }) {
            cache[pageUrl]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let { return it }
            val began = System.currentTimeMillis()
            val direct = (if (isNamed(pageUrl)) NetEase.sound(pageUrl) ?: throw IOException("no sound") else if (SoundCloud.owns(pageUrl)) SoundCloud.address(pageUrl) else SecondSource.sounds(pageUrl).firstOrNull())
                ?.let { StreamAddress(it, SecondSource.headers, streamExpiry(it, System.currentTimeMillis())) }
            val found = direct ?: try {
                runBlocking { App.instance.ready.await() }
                fun ask(vararg extra: String): StreamAddress? {
                    val request = com.wshuai.liyue.engineRequest(pageUrl)
                        .addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                        .addOption("--no-playlist")
                        .addOption("--no-warnings")
                        .addOption("-J")
                    extra.toList().chunked(2).forEach { request.addOption(it[0], it[1]) }
                    return parseStream(com.wshuai.liyue.engineInUse.read { com.wshuai.liyue.YtDlp.run(request) }, System.currentTimeMillis())
                }
                // Measured on 2026-12-30 against yt-dlp 2026.12.12: only YouTube's default route returns
                // a playable audio-only address. The android_vr client answers faster but with a
                // muxed format that is refused (HTTP 403); tv, ios, web_safari and mweb offer no
                // matching format. So there is no faster route to try first.
                ask()
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                throw IOException(e.message ?: tr("无法取得音频地址", "Could not get the audio address"), e)
            } ?: throw IOException(tr("这个页面没有可播放的音频", "This page has no playable audio"))
            android.util.Log.i("LiyueStream", "resolved in ${System.currentTimeMillis() - began} ms: ${Uri.parse(found.url).host} headers=${found.headers.keys}")
            cache[pageUrl] = found
            if (isYouTube(pageUrl)) SecondSource.welcome()
            if (cache.size > 64) cache.entries.removeIf { it.value.expiresAt < System.currentTimeMillis() }
            return found
        }
    }
}
