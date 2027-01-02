package com.wshuai.liyue

import org.junit.Assert.*
import org.junit.Test

class VideoQualityTest {
    @Test fun readsTheHeight() {
        assertEquals(720, videoHeight("mp4-720"))
        assertNull(videoHeight("192"))
        assertNull(videoHeight(""))
        assertNull(videoHeight("mp4-"))
        assertEquals("4K", heightName(2160))
    }

    @Test fun prefersWhatEveryPhoneOpens() {
        val format = videoFormat(1080)
        assertTrue(format.startsWith("bv*[vcodec^=avc1][height<=1080]+ba[ext=m4a]/"))
        assertTrue(format.endsWith("/b"))
    }

    @Test fun moreThan1080pIsReallyMore() {
        val first = videoFormat(2160).split("/").take(2)
        assertTrue(first.all { "[height>1080][height<=2160]" in it })
        assertTrue(videoFormat(2160).endsWith("/" + videoFormat(1080).replace("1080", "2160")))
    }

    @Test fun oneTextSaysWhatADownloadBecomes() {
        assertEquals(listOf("m4a", "m4a", "mp3", "mp4"), listOf(DEFAULT_QUALITY, "", "320", "mp4-720").map(::fileKind))
        assertEquals("MP3 320 kbps", qualityName("320"))
        assertEquals("m4a", fileKind(SMALL))
        assertTrue(qualityName(SMALL) != qualityName(ORIGINAL))
        assertEquals(ORIGINAL_FORMAT, soundFormat(ORIGINAL))
        assertTrue("what the site has comes before anything larger", soundFormat(SMALL).startsWith("ba[ext=m4a][abr<=135]/") && soundFormat(SMALL).endsWith(ORIGINAL_FORMAT))
    }

    @Test fun aSongSavedInTheOtherFormatIsNotDownloadedAgain() {
        assertEquals(listOf("A.m4a", "A.mp3"), savedNames("A", DEFAULT_QUALITY))
        assertEquals(listOf("A.mp3", "A.m4a"), savedNames("A", "192"))
        assertEquals(listOf("A.mp4"), savedNames("A", "mp4-720"))
    }

    @Test fun taggingCopiesTheSoundAndLeavesUnknownTagsAlone() {
        val a = tagArguments("in.m4a", "out.m4a", "T", "S", null)
        assertEquals("copy", a[a.indexOf("-c") + 1])
        assertTrue("title=T" in a && "artist=S" in a)
        assertFalse(a.any { it.startsWith("album=") })
        assertEquals("out.m4a", a.last())
    }

    @Test fun videosSurviveARestartOfTheQueue() {
        val item = DownloadItem(1, Track("Song", url = "https://www.youtube.com/watch?v=abcdefghijk"), null, quality = "mp4-720", state = DlState.RUNNING)
        val back = decodeDownloads(encodeDownloads(listOf(item)), System.currentTimeMillis()).single()
        assertEquals(DlState.INTERRUPTED, back.state)
        assertEquals(720, videoHeight(back.quality))
    }
}
