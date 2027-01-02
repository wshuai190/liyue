package com.wshuai.liyue

import android.media.MediaMetadataRetriever
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Whole downloads with the programs that the app brings, from a page on the phone itself with a tone made for this test. */
@RunWith(AndroidJUnit4::class)
class DownloadTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    // Most covers on YouTube are of this kind.
    private val webp = Base64.decode("UklGRnwAAABXRUJQVlA4IHAAAADQBACdASpAACQAPu1grE6/pSQiLVzKS/AdiUAZ2/qQG22e6OyPJHBSZVsynRn3oAD+UsIMUs/428zwaC4+rj6+Hs84vv/36D9cF5a6cyWDzOYHIDhKJTkUdwHxfCxaxXrymSYX8nHPg76NWb9EwAAA", Base64.DEFAULT)

    /** Saves the tone, and returns its length in seconds and whether it has a cover. */
    private fun save(name: String, cover: ByteArray, quality: String): Pair<Int, Boolean> {
        val tone = InstrumentationRegistry.getInstrumentation().context.assets.open("tone.m4a").use { it.readBytes() }
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${server.localPort}"
        val page = """<html><head><title>$name</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"VideoObject","name":"$name",
            "description":"-","duration":"PT4S","thumbnailUrl":"$base/cover.webp","contentUrl":"$base/tone.m4a"}</script></head></html>"""
        thread(isDaemon = true) {
            while (true) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                // yt-dlp leaves after the first bytes when it only wants to know what something is.
                thread(isDaemon = true) { runCatching { client.use {
                    val lines = it.getInputStream().bufferedReader()
                    val path = lines.readLine().split(" ")[1]
                    while (lines.readLine().isNotEmpty()) { }
                    val (kind, answer) = when (path) { "/song" -> "text/html" to page.toByteArray(); "/cover.webp" -> "image/webp" to cover; else -> "audio/mp4" to tone }
                    it.getOutputStream().run { write("HTTP/1.1 200 OK\r\nContent-Type: $kind\r\nContent-Length: ${answer.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(answer); flush() }
                } } }
            }
        }
        try {
            val saved = Downloader.download(app, Track(name, url = "$base/song"), quality, null, System.nanoTime()) { _, _ -> }
            assertFalse("left over from an earlier run", saved.existed)
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(app, saved.uri)
                return reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt() / 1000 to (reader.embeddedPicture != null)
            } finally {
                reader.release()
                Downloader.discard(app, saved.uri)
            }
        } finally {
            server.close()
        }
    }

    @Test fun savesSongsWithTheUsualCover() {
        for (quality in listOf(ORIGINAL, "192")) save("Cover $quality ${System.nanoTime()}", webp, quality).let { (seconds, cover) ->
            assertTrue("$quality: $seconds s", seconds > 1)
            assertTrue("$quality has its cover", cover)
        }
    }

    @Test fun savesASongWhoseCoverCannotBeRead() {
        val (seconds, cover) = save("Broken cover ${System.nanoTime()}", webp.copyOf(40), ORIGINAL)
        assertTrue("$seconds s", seconds > 1)
        assertFalse(cover)
    }
}
