package com.wshuai.liyue.player
import org.junit.Assert.*
import org.junit.Test

class StreamResolverTest {
    @Test fun ids(){
        val page="https://www.youtube.com/watch?v=MbahN8ti3ho"
        assertTrue(isStreamId(streamMediaId(page)))
        assertFalse(isStreamId("12345"))
        assertEquals(page,streamPage(streamMediaId(page)))
        assertEquals("https://i.ytimg.com/vi/MbahN8ti3ho/hqdefault.jpg",streamThumbnail(page))
        assertNull(streamThumbnail("https://www.bilibili.com/video/BV1hurkBrE9L"))
    }
    @Test fun expiry(){
        assertEquals(1_800_000_000_000L-120_000,streamExpiry("https://rr1.googlevideo.com/videoplayback?expire=1800000000&id=x",5))
        assertEquals(1_800_000_000_000L-120_000,streamExpiry("https://x.googlevideo.com/videoplayback/expire/1800000000/ei/a",5))
        assertEquals(5+20*60_000L,streamExpiry("https://upos-sz.bilivideo.com/a.m4s?deadline=1",5))
        assertEquals(1_800_000_000_000L-120_000,streamExpiry("https://upos-sz.bilivideo.com/a.m4s?e=1&deadline=1800000000&gen=x",5))
    }
    @Test fun parse(){
        val top="""{"url":"https://a.example/audio.m4a?expire=1800000000","http_headers":{"User-Agent":"UA","Referer":"https://www.bilibili.com/","Empty":""}}"""
        val s=parseStream(top,0)!!
        assertEquals("https://a.example/audio.m4a?expire=1800000000",s.url)
        assertEquals(mapOf("User-Agent" to "UA","Referer" to "https://www.bilibili.com/"),s.headers)
        val split="""{"requested_formats":[{"vcodec":"avc1","url":"https://v.example/v.mp4"},{"vcodec":"none","url":"https://a.example/a.m4a","http_headers":{"Referer":"r"}}]}"""
        assertEquals("https://a.example/a.m4a",parseStream(split,0)!!.url)
        assertEquals(mapOf("Referer" to "r"),parseStream(split,0)!!.headers)
        assertNull(parseStream("""{"title":"no address"}""",0))
        assertNull(parseStream("""{"url":"http://insecure.example/a.m4a"}""",0))
    }
    @Test fun youtubePages(){
        assertTrue(isYouTube("https://www.youtube.com/watch?v=MbahN8ti3ho"))
        assertTrue(isYouTube("https://youtu.be/MbahN8ti3ho"))
        assertTrue(isYouTube("https://music.youtube.com/watch?v=MbahN8ti3ho"))
        assertFalse(isYouTube("https://www.bilibili.com/video/BV1hurkBrE9L"))
        assertFalse(isYouTube("https://youtube.com.invalid/watch?v=MbahN8ti3ho"))
        assertFalse(isYouTube("http://www.youtube.com/watch?v=MbahN8ti3ho"))
    }
}
