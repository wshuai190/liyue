package com.wshuai.liyue

import com.wshuai.liyue.media.NowPlaying
import com.wshuai.liyue.media.needsUpdate
import com.wshuai.liyue.player.EqualizerFilter
import com.wshuai.liyue.player.PlayQueue
import com.wshuai.liyue.player.Sound
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

/** The parts that only the desktop app has. */
class DesktopTest {
    private fun songs(n: Int) = (1..n).map { PlayQueue.Item("$it", "song $it", "") }
    private fun PlayQueue.ids() = order.joinToString("") { it.mediaId }

    @Test fun queueKeepsThePlayingSongWhenItChanges() {
        val q = PlayQueue()
        val s = songs(5)
        q.set(s, 2, false)
        assertEquals("12345", q.ids())
        q.add(listOf(PlayQueue.Item("n", "", "")), next = true)
        assertEquals("123n45", q.ids())
        assertFalse(q.remove(s[2]))
        assertTrue(q.remove(s[0]))
        q.move(s[4], -1)
        assertEquals("2354n".length, q.ids().length)
        assertEquals("23n54", q.ids())
        assertEquals("3", q.current?.mediaId)
        assertEquals(1, q.position)
    }

    @Test fun shuffleStartsWithThePlayingSongAndCanBeUndone() {
        val q = PlayQueue()
        val s = songs(30)
        q.set(s, 7, true)
        assertEquals("8", q.order.first().mediaId)
        assertEquals(s.toSet(), q.order.toSet())
        q.setShuffle(false)
        assertEquals(s, q.order)
        assertEquals(7, q.position)
    }

    @Test fun neighboursEndOrWrap() {
        val q = PlayQueue()
        assertNull(q.neighbour(1, true))
        q.set(songs(3), 2, false)
        assertNull(q.neighbour(1, false))
        assertEquals("1", q.neighbour(1, true)?.mediaId)
        assertEquals("2", q.neighbour(-1, false)?.mediaId)
    }

    private fun tone(hz: Int, peak: Int = 8000) = ByteArray(44_100 * 4).also { pcm ->
        for (i in 0 until 44_100) {
            val v = (sin(2 * PI * hz * i / 44_100) * peak).toInt()
            for (c in 0..1) { pcm[i * 4 + c * 2] = v.toByte(); pcm[i * 4 + c * 2 + 1] = (v shr 8).toByte() }
        }
    }
    // The second half, after the filters have settled.
    private fun loudness(pcm: ByteArray) = (88_200 until pcm.size step 2).maxOf { abs((pcm[it].toInt() and 0xff) or (pcm[it + 1].toInt() shl 8)) }

    @Test fun equalizerChangesOnlyItsBand() {
        val cut = List(10) { if (it == 5) -12f else 0f }   // 1 kHz
        val at1k = tone(1000).also { EqualizerFilter().process(it, it.size, cut, 1f) }
        val at8k = tone(8000).also { EqualizerFilter().process(it, it.size, cut, 1f) }
        assertEquals(8000 * 0.251, loudness(at1k).toDouble(), 150.0)
        assertTrue(loudness(at8k) > 7700)
    }

    @Test fun boostNeverClipsAndVolumeScales() {
        val loud = tone(1000, 32_000).also { EqualizerFilter().process(it, it.size, List(10) { i -> if (i == 5) 12f else 0f }, 1f) }
        assertTrue(loudness(loud) <= 32_100)
        assertEquals(4000.0, loudness(tone(500).also { EqualizerFilter().process(it, it.size, List(10) { 0f }, 0.5f) }).toDouble(), 20.0)
    }

    @Test fun readsLengthFromFfmpeg() {
        assertEquals(269_850L, Sound.parseDuration("  Duration: 00:04:29.85, start: 0.000000, bitrate: 129 kb/s"))
        assertNull(Sound.parseDuration("  Duration: N/A, start: 0"))
    }

    @Test fun videoChoices() {
        assertEquals(720, videoHeight("mp4-720"))
        assertNull(videoHeight("192"))
        assertTrue(videoFormat(720).startsWith("bv*[vcodec^=avc1][height<=720]+ba[ext=m4a]/"))
        assertEquals(1280 to 720, com.wshuai.liyue.ui.fitVideo(1920, 1080))
        assertEquals(640 to 360, com.wshuai.liyue.ui.fitVideo(640, 360))
        assertEquals(606 to 1080, com.wshuai.liyue.ui.fitVideo(1080, 1920))
    }

    @Test fun secondSourceMustBeTheSameRecording() {
        fun c(title: String, seconds: Int, id: String) = SecondSource.Candidate(title, "", seconds, id)
        val rows = listOf(c("周杰伦《晴天》演唱会现场", 270, "live"), c("晴天 翻唱 小明", 268, "cover"), c("周杰伦 - 稻香", 269, "other"),
            c("周杰伦《晴天》一小时循环", 3600, "loop"), c("周杰伦 - 晴天 完整版", 269, "right"))
        assertEquals("right", SecondSource.pick(rows, "晴天 周杰伦 (歌词版)", "", 270))
        assertNull(SecondSource.pick(rows, "晴天 周杰伦", "", 120))
        assertTrue(SecondSource.refused(java.io.IOException("x", Exception("Sign in to confirm you’re not a bot"))))
        assertFalse(SecondSource.refused(java.io.IOException("HTTP Error 403: Forbidden")))
    }

    @Test fun systemPanelIsOnlyToldWhatItCannotKnow() {
        val a = NowPlaying("Song", "Singer", true, 200_000, 10_000)
        assertTrue(needsUpdate(null, 0, a, 0))
        assertFalse(needsUpdate(null, 0, null, 0))
        assertTrue(needsUpdate(a, 0, null, 0))
        assertFalse("played on for five seconds", needsUpdate(a, 1_000, a.copy(positionMs = 15_100), 6_000))
        assertTrue("jumped", needsUpdate(a, 1_000, a.copy(positionMs = 60_000), 6_000))
        assertTrue(needsUpdate(a, 1_000, a.copy(playing = false), 1_100))
        assertFalse("paused stays where it is", needsUpdate(a.copy(playing = false), 0, a.copy(playing = false), 60_000))
        assertFalse("twice as fast", needsUpdate(a.copy(speed = 2f), 0, a.copy(speed = 2f, positionMs = 20_000), 5_000))
    }

    @Test fun readsChecksums() {
        val sums = "aa  yt-dlp\nbb  yt-dlp_macos.zip\ncc  yt-dlp_macos\n"
        assertEquals("bb", Engine.checksum(sums, "yt-dlp_macos.zip"))
        assertNull(Engine.checksum(sums, "yt-dlp.exe"))
    }

    @Test fun unzipRefusesToLeaveItsFolder() {
        val dir = Files.createTempDirectory("unzip").toFile()
        val zip = File(dir, "a.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("../out.txt")); it.write(1) }
        assertThrows(java.io.IOException::class.java) { Engine.unzip(zip, File(dir, "in")) }
        assertFalse(File(dir, "out.txt").exists())
        dir.deleteRecursively()
    }
}
