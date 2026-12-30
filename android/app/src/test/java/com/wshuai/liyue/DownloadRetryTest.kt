package com.wshuai.liyue

import org.junit.Assert.*
import org.junit.Test

class DownloadRetryTest {
    // ---- failures
    @Test fun failureKinds() {
        fun check(kind: FailureKind, vararg texts: String) = texts.forEach { assertEquals(it, kind, failureKind(it)) }
        check(FailureKind.TRANSIENT,
            "java.net.SocketTimeoutException: timeout", "ERROR: The read operation timed out",
            "java.net.SocketException: Connection reset", "[Errno 104] Connection reset by peer",
            "java.net.UnknownHostException: Unable to resolve host \"archive.org\": No address associated with hostname",
            "ERROR: Failed to resolve 'www.youtube.com' ([Errno 7] No address associated with hostname)",
            "HTTP Error 503: Service Unavailable", "java.lang.IllegalStateException: 音频不完整，未保存")
        check(FailureKind.FORBIDDEN, "ERROR: unable to download video data: HTTP Error 403: Forbidden")
        check(FailureKind.RATE_LIMITED, "HTTP Error 429: Too Many Requests", "HTTP 429")
        check(FailureKind.PERMANENT,
            "HTTP Error 404: Not Found", "HTTP Error 410: Gone",
            "ERROR: [youtube] x: Sign in to confirm you're not a bot. Use --cookies-from-browser",
            "ERROR: [youtube] x: Video unavailable", "OSError: [Errno 28] No space left on device", "没有生成 MP3 文件")
    }

    @Test fun retrySteps() {
        val t = FailureKind.TRANSIENT
        assertEquals(listOf(5_000L, 20_000L, 60_000L, null), (0..3).map { n -> retryStep(t, List(n) { t })?.waitMs })
        val f = FailureKind.FORBIDDEN
        assertNotNull(retryStep(f, listOf(t, t)))
        assertNull(retryStep(f, listOf(f)))
        val limited = retryStep(FailureKind.RATE_LIMITED, emptyList())!!
        assertTrue(limited.pauseQueue)
        assertEquals(300_000L, limited.waitMs)
        assertNull(retryStep(FailureKind.RATE_LIMITED, List(3) { FailureKind.RATE_LIMITED }))
        assertNull(retryStep(FailureKind.PERMANENT, emptyList()))
    }

    @Test fun commonErrorsAreChinese() {
        for (raw in listOf("ERROR: [youtube] x: Video unavailable", "ERROR: [youtube] x: Private video. Sign in if you've been granted access",
            "Requested format is not available", "Unable to resolve host \"x\"", "Could not create file in Music folder"))
            assertTrue(raw, mediaError(raw).orEmpty().any { it.code > 0x2E80 })
        assertEquals("来源没有可下载的音频", mediaError("Requested format is not available"))
    }

    // ---- lanes
    @Test fun batchLeavesOneSlotFree() {
        val batch = (1L..5L).map { Waiting(it, true) }
        assertEquals(1L, nextToStart(batch, emptyList(), 3)?.id)
        assertEquals(1L, nextToStart(batch, listOf(true), 3)?.id)
        assertNull(nextToStart(batch, listOf(true, true), 3))
        assertEquals(1L, nextToStart(batch, listOf(false, true), 3)?.id)
        assertNull(nextToStart(batch, listOf(false, false, true), 3))
        assertEquals(1L, nextToStart(batch, emptyList(), 1)?.id)
    }

    @Test fun interactiveGoesFirst() {
        val waiting = listOf(Waiting(1, true), Waiting(9, false), Waiting(8, false))
        assertEquals(8L, nextToStart(waiting, listOf(true, true), 3)?.id)
        assertEquals(8L, nextToStart(waiting, emptyList(), 3)?.id)
        assertNull(nextToStart(waiting, listOf(true, true, false), 3))
        assertNull(nextToStart(emptyList(), emptyList(), 3))
    }

    // ---- clean tags
    @Test fun clearTitlesGetCleanTags() {
        fun check(title: String, song: String, singer: String, album: String?, channel: String = "") =
            assertEquals(CleanTags(song, singer, album, title), cleanTagsFor(title, channel))
        check("周杰倫 Jay Chou【晴天 Sunny Day】-Official Music Video", "晴天", "周杰伦", null, "周杰倫 Jay Chou")
        check("《凡人修仙传》主题曲《不凡》王铮亮｜百万级录音棚试听", "不凡", "王铮亮", "凡人修仙传", "JLRS-jayfm")
        check("【黄霄雲】新OST《式微》动画《牧神记》片尾曲", "式微", "黄霄云", "牧神记")
        check("摩登兄弟劉宇寧《讓酒》Official HD MV", "讓酒", "刘宇宁", null)
        check("Daft Punk - Get Lucky (Official Audio)", "Get Lucky", "Daft Punk", null)
        check("周杰伦《晴天》演唱会现场", "晴天（现场）", "周杰伦", null)
    }

    @Test fun unclearTitlesAreLeftAlone() {
        for (title in listOf(
            "世间有我陈平安，尔等休想跨过半步。 剑来片尾曲《知我》 #剑来 #知我 #国漫",
            "讓酒 (電視劇《沙海》插曲)", "晴天 - 周杰伦（翻唱 by 小明）", "【新歌首发】《晴天》", "周杰伦《晴天》等50首合集", "",
        )) assertNull(title, cleanTagsFor(title, ""))
    }

    @Test fun tagsBySource() {
        assertEquals(CleanTags("Get Lucky", "Daft Punk", "RAM", null),
            tagsFor(Track("Get Lucky", "Daft Punk", album = "RAM", source = Source.SPOTIFY)))
        assertNull(tagsFor(Track("周杰伦《晴天》", source = Source.ARCHIVE)))
        assertEquals("晴天", tagsFor(Track("周杰伦《晴天》"))?.title)
    }
}
