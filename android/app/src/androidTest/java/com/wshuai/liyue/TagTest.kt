package com.wshuai.liyue

import android.content.ContentValues
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wshuai.liyue.player.SongTags
import com.wshuai.liyue.player.TagWriteResult
import com.wshuai.liyue.player.TagWriter
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The app's own FFmpeg on a real device, with a tone made for this test. */
@RunWith(AndroidJUnit4::class)
class TagTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun tone() = InstrumentationRegistry.getInstrumentation().context.assets.open("tone.m4a").use { it.readBytes() }

    @Test fun tagsOfAnM4aCanBeChanged() {
        val resolver = app.contentResolver
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Tag test ${System.nanoTime()}.m4a")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
            if (android.os.Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/MusicDownloader/")
        })!!
        try {
            resolver.openOutputStream(uri)!!.use { it.write(tone()) }
            val wanted = SongTags("晴天", "测试歌手", "专辑")
            assertEquals(TagWriteResult.Saved, runBlocking { TagWriter.write(app, uri, wanted) })
            assertEquals(wanted, runBlocking { TagWriter.read(app, uri, SongTags("", "", "")) })
            val reader = android.media.MediaMetadataRetriever()
            reader.setDataSource(app, uri)
            assertNotNull("the cover is still there", reader.embeddedPicture)
            reader.release()
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    @Test fun anMp3IsMadeFromAnySound() {
        val dir = File(app.cacheDir, "tag-test").apply { mkdirs() }
        try {
            val sound = File(dir, "in.m4a").apply { writeBytes(tone()) }
            val out = File(dir, "out.mp3")
            assertTrue(FfmpegTool.run(app, songArguments(sound.path, null, out.path, "192", true, "t", "a", "")))
            assertTrue("${out.length()} bytes", out.length() > 50_000)
        } finally {
            dir.deleteRecursively()
        }
    }
}
