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

    @Test fun videosSurviveARestartOfTheQueue() {
        val item = DownloadItem(1, Track("Song", url = "https://www.youtube.com/watch?v=abcdefghijk"), null, quality = "mp4-720", state = DlState.RUNNING)
        val back = decodeDownloads(encodeDownloads(listOf(item)), System.currentTimeMillis()).single()
        assertEquals(DlState.INTERRUPTED, back.state)
        assertEquals(720, videoHeight(back.quality))
    }
}
