package com.wshuai.liyue

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** What the app's own FFmpeg does with the files that downloads consist of. */
class FormatTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "liyue-format-${System.nanoTime()}").apply { mkdirs(); deleteOnExit() }
    private fun run(arguments: List<String>) {
        val p = Engine.ffmpeg(arguments).redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        assertEquals(said, 0, p.waitFor())
    }
    private fun ask(file: File, what: String): String =
        Engine.ffprobe(listOf("-v", "error", "-show_entries", what, "-of", "default=nw=1:nk=1", file.path)).start().inputStream.bufferedReader().readText().replace("\r", "").trim()

    /** The sound of the test clip with a cover, as yt-dlp leaves a song behind. */
    private fun song(): File {
        val clip = File(dir, "clip.mp4").apply { FormatTest::class.java.getResourceAsStream("/clip.mp4")!!.use { i -> outputStream().use { i.copyTo(it) } } }
        val cover = File(dir, "cover.png")
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", cover)
        return File(dir, "song.m4a").also {
            run(listOf("-v", "error", "-y", "-i", clip.path, "-i", cover.path, "-map", "0:a", "-map", "1:v", "-c:a", "copy", "-c:v", "mjpeg", "-disposition:v", "attached_pic", it.path))
        }
    }
    private fun sound(file: File): String {
        val p = Engine.ffmpeg(listOf("-v", "error", "-i", file.path, "-map", "0:a", "-c", "copy", "-f", "adts", "pipe:1")).start()
        return p.inputStream.readBytes().let { assertTrue(it.size > 1_000); it.contentHashCode().toString() }
    }

    @Test fun taggingAnM4aKeepsItsSoundAndCover() {
        val song = song()
        val out = File(dir, "tagged.m4a")
        run(tagArguments(song.path, out.path, "晴天", "测试歌手", "专辑", "https://example.com"))
        assertEquals(sound(song), sound(out))
        assertEquals("晴天\n测试歌手\n专辑", ask(out, "format_tags=title,artist,album"))
        assertEquals("aac\nmjpeg", ask(out, "stream=codec_name"))
        assertTrue("1" in ask(out, "stream_disposition=attached_pic"))
        val tags = com.wshuai.liyue.player.LocalLibrary
        assertNotNull("the library finds the cover", tags.cover(out))
    }

    @Test fun evenLoudnessKeepsLengthAndCover() {
        val song = song()
        val out = File(dir, "even.m4a")
        run(loudnessArguments(song.path, out.path))
        assertEquals("aac\nmjpeg", ask(out, "stream=codec_name"))
        assertEquals(12.0, ask(out, "format=duration").toDouble(), 0.3)
    }

    @Test fun aSongOfSoundAndPicture() {
        val sound = song()
        val picture = File(dir, "large.png")
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(1601, 901, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", picture)
        val m4a = File(dir, "a.m4a")
        run(songArguments(sound.path, picture.path, m4a.path, ORIGINAL, false, "晴天", "歌手", "https://example.com"))
        assertEquals("not encoded again", sound(sound), sound(m4a))
        assertEquals("aac\nmjpeg", ask(m4a, "stream=codec_name"))
        assertEquals("1000", ask(m4a, "stream=width"))
        assertEquals("晴天", ask(m4a, "format_tags=title"))
        val mp3 = File(dir, "a.mp3")
        run(songArguments(sound.path, picture.path, mp3.path, "192", true, "晴天", "歌手", "https://example.com"))
        assertEquals("mp3\nmjpeg", ask(mp3, "stream=codec_name"))
        assertEquals(12.0, ask(mp3, "format=duration").toDouble(), 0.3)
        val bare = File(dir, "b.m4a")
        run(songArguments(sound.path, null, bare.path, ORIGINAL, false, "t", "", ""))
        assertEquals("aac", ask(bare, "stream=codec_name"))
    }

    @Test fun aVideoOfPictureAndSound() {
        val clip = File(dir, "in.mp4").apply { FormatTest::class.java.getResourceAsStream("/clip.mp4")!!.use { i -> outputStream().use { i.copyTo(it) } } }
        val picture = File(dir, "v.mp4"); val sound = File(dir, "s.m4a"); val cover = File(dir, "c.png")
        run(listOf("-v", "error", "-y", "-i", clip.path, "-map", "0:v", "-c", "copy", picture.path))
        run(listOf("-v", "error", "-y", "-i", clip.path, "-map", "0:a", "-c", "copy", sound.path))
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(1601, 901, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", cover)
        val out = File(dir, "out.mp4")
        run(videoArguments(picture.path, sound.path, cover.path, out.path, "晴天", "歌手", "https://example.com"))
        assertEquals("h264\naac\nmjpeg", ask(out, "stream=codec_name"))
        assertEquals(12.0, ask(out, "format=duration").toDouble(), 0.3)
        assertEquals(sound(sound), sound(out))
        run(videoArguments(picture.path, sound.path, null, out.path, "晴天", "歌手", ""))
        assertEquals("h264\naac", ask(out, "stream=codec_name"))
    }
}
