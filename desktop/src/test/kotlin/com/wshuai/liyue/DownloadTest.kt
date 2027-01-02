package com.wshuai.liyue

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Test

/** Whole downloads with the programs that the app brings, from a page on this computer with a sound made here. */
class DownloadTest {
    // Most covers on YouTube are of this kind.
    private val webp = Base64.getDecoder().decode("UklGRnwAAABXRUJQVlA4IHAAAADQBACdASpAACQAPu1grE6/pSQiLVzKS/AdiUAZ2/qQG22e6OyPJHBSZVsynRn3oAD+UsIMUs/428zwaC4+rj6+Hs84vv/36D9cF5a6cyWDzOYHIDhKJTkUdwHxfCxaxXrymSYX8nHPg76NWb9EwAAA")

    private fun wav(seconds: Int): ByteArray {
        val p = Engine.ffmpeg(listOf("-v", "error", "-f", "s16le", "-ar", "44100", "-ac", "1", "-i", "pipe:0", "-f", "wav", "pipe:1")).start()
        Thread { p.outputStream.use { it.write(ByteArray(88_200 * seconds) { i -> if (i / 100 % 2 == 0) 0 else 8 }) } }.start()
        return p.inputStream.readBytes()
    }

    /** What FFmpeg says about the file that the app saved. */
    private fun save(name: String, cover: ByteArray, quality: String): String {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } } }
        val base = "http://127.0.0.1:${server.address.port}"
        val page = """<html><head><title>$name</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"VideoObject","name":"$name",
            "description":"-","duration":"PT4S","thumbnailUrl":"$base/cover.webp","contentUrl":"$base/tone.wav"}</script></head></html>"""
        mapOf("/song" to ("text/html" to page.toByteArray()), "/cover.webp" to ("image/webp" to cover), "/tone.wav" to ("audio/x-wav" to wav(4))).forEach { (path, answer) ->
            server.createContext(path) { x ->
                x.responseHeaders["Content-Type"] = answer.first
                // yt-dlp leaves after the first bytes when it only wants to know what something is.
                runCatching { x.sendResponseHeaders(200, answer.second.size.toLong()); x.responseBody.use { it.write(answer.second) } }
            }
        }
        server.start()
        try {
            App.instance.ready.complete(Unit)
            val saved = Downloader.download(App.instance, Track(name, url = "$base/song"), quality, null, System.nanoTime()) { _, _ -> }
            val file = File(saved.uri.path!!)
            assertEquals("$name.${fileKind(quality)}", file.name)
            return Engine.ffprobe(listOf(file.path)).redirectErrorStream(true).start().inputStream.bufferedReader().readText().also { file.delete() }
        } finally {
            server.stop(0)
        }
    }

    private fun sound(seen: String) = assertTrue(seen, "Duration: 00:00:04" in seen && "Audio:" in seen)

    @Test fun savesSongsWithTheUsualCover() {
        for (quality in listOf(ORIGINAL, "192")) save("Cover $quality", webp, quality).let { sound(it); assertTrue(it, "(attached pic)" in it) }
    }

    @Test fun savesASongWhoseCoverCannotBeRead() {
        save("Broken cover", webp.copyOf(40), ORIGINAL).let { sound(it); assertFalse(it, "(attached pic)" in it) }
    }

    @Test fun onlyTroubleWithTheCoverIsTriedAgain() {
        var runs = 0
        val folder = java.nio.file.Files.createTempDirectory("cover").toFile()
        assertThrows(java.io.IOException::class.java) { withCoverIfPossible(folder) { runs++; throw java.io.IOException("ERROR: HTTP Error 403: Forbidden") } }
        assertEquals(1, runs)
        folder.delete()
    }
}
