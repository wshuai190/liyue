package com.wshuai.liyue
import org.junit.Assert.*
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl

class DiscoveryLinksTest {
    @Test fun status(){
        assertTrue(mediaError("ERROR: unable to download video data: HTTP Error 403: Forbidden")!!.contains("403"))
        assertTrue(mediaError("HTTP 429")!!.contains("429"))
        assertTrue(mediaError("unable to download video data")!!.contains("未提供状态码"))
        assertTrue(mediaError("Connection timed out")!!.contains("超时"))
    }
    @Test fun links(){
        assertTrue(DiscoveryLinks.archiveUrl("https://archive.org/download/sample/music.mp3".toHttpUrl()))
        for(u in listOf("https://archive.org.other.invalid/download/a/a.mp3","http://archive.org/download/a/a.mp3","https://archive.org/details/a","https://user@archive.org/download/a/a.mp3"))
            assertFalse(DiscoveryLinks.archiveUrl(u.toHttpUrl()))
    }
    private fun head(code:Int,type:String?=null,len:String?=null)=audioStep(true,code,type,len)
    private fun get(code:Int,type:String?=null,len:String?=null)=audioStep(false,code,type,len)
    private fun rejected(block:()->Unit)=assertThrows(IllegalStateException::class.java){block()}

    @Test fun declaredMp3Accepted(){
        assertEquals(AudioStep.ACCEPT,head(200,"Audio/MPEG; charset=x","500"))
        assertEquals(AudioStep.ACCEPT,get(200,"audio/mp3",null))
        assertEquals(AudioStep.ACCEPT,get(200,"audio/x-mpeg",MAX_OPEN_BYTES.toString()))
    }
    @Test fun headUnsupportedFallsBackToGet(){
        assertEquals(AudioStep.USE_GET,head(405))
        assertEquals(AudioStep.USE_GET,head(501))
    }
    @Test fun unsupportedOnGetIsTerminal(){
        assertEquals("HTTP 405",rejected{get(405)}.message)
        assertEquals("HTTP 501",rejected{get(501)}.message)
    }
    @Test fun missingTypeOnHeadProbesWithGet(){
        assertEquals(AudioStep.USE_GET,head(200,null,"500"))
        assertEquals(AudioStep.USE_GET,head(200," ","500"))
        assertEquals(AudioStep.USE_GET,head(200,"application/octet-stream","500"))
    }
    @Test fun missingTypeOnGetRequiresSniff(){
        assertEquals(AudioStep.SNIFF,get(200,null,"500"))
        assertEquals(AudioStep.SNIFF,get(200,"binary/octet-stream",null))
    }
    @Test fun wrongTypeRejected(){
        rejected{head(200,"text/html","500")}
        rejected{get(200,"text/html","500")}
        rejected{get(200,"audio/ogg","500")}
    }
    @Test fun sizeChecked(){
        rejected{head(200,"audio/mpeg","0")}
        rejected{head(200,"audio/mpeg",(MAX_OPEN_BYTES+1).toString())}
        rejected{get(200,"audio/mpeg","abc")}
        rejected{get(200,"audio/mpeg","-1")}
        // The size limit also applies before a GET fallback or a sniff.
        rejected{head(200,null,(MAX_OPEN_BYTES+1).toString())}
        rejected{get(200,null,"0")}
    }
    @Test fun accessRefusalsAreTerminal(){
        for(code in listOf(401,403,451,429,404,410,500,503,206,204)){
            assertEquals("HTTP $code",rejected{head(code)}.message)
            assertEquals("HTTP $code",rejected{get(code)}.message)
        }
        assertTrue(mediaError(rejected{head(403)}.message!!)!!.contains("403"))
    }
    @Test fun redirectsRevalidated(){
        for(code in listOf(301,302,303,307,308)){
            assertEquals(AudioStep.REDIRECT,head(code))
            assertEquals(AudioStep.REDIRECT,get(code))
        }
        rejected{head(304)}
        val from="https://archive.org/download/sample/music.mp3".toHttpUrl()
        assertEquals("https://ia800100.us.archive.org/1/items/sample/music.mp3",
            nextAudioUrl(from,"https://ia800100.us.archive.org/1/items/sample/music.mp3").toString())
        assertEquals("https://archive.org/download/sample/other.mp3",nextAudioUrl(from,"other.mp3").toString())
        for(bad in listOf(null,"http://ia800100.us.archive.org/1/items/sample/music.mp3",
            "https://cdn.other.invalid/1/items/sample/music.mp3","https://archive.org.other.invalid/download/a/a.mp3",
            "https://archive.org/account/login?next=a.mp3","https://archive.org:8443/download/sample/music.mp3",
            "https://user@archive.org/download/sample/music.mp3","https://archive.org/download/sample/music.html","ftp://x"))
            rejected{nextAudioUrl(from,bad)}
    }
    @Test fun sniff(){
        assertTrue(looksLikeMp3("ID3".toByteArray()+byteArrayOf(4,0)))
        assertTrue(looksLikeMp3(byteArrayOf(0xFF.toByte(),0xFB.toByte(),0x90.toByte())))
        assertTrue(looksLikeMp3(byteArrayOf(0xFF.toByte(),0xF3.toByte(),0x40.toByte())))
        assertFalse(looksLikeMp3("<ht".toByteArray()))
        assertFalse(looksLikeMp3("ID".toByteArray()))
        assertFalse(looksLikeMp3(byteArrayOf(0xFF.toByte(),0xFF.toByte(),0xFF.toByte()).copyOf(2)))
        assertFalse(looksLikeMp3(byteArrayOf(0xFF.toByte(),0xE9.toByte(),0)))   // reserved MPEG version
        assertFalse(looksLikeMp3(byteArrayOf(0xFF.toByte(),0xF9.toByte(),0)))   // reserved layer
        assertFalse(looksLikeMp3(byteArrayOf(0xFF.toByte(),0xD8.toByte(),0xFF.toByte())))   // JPEG
    }
    @Test fun selectHits(){
        fun hex(s:String)=s.toByteArray().joinToString(""){"%02x".format(it)}
        val hit=hex("古琴")+":"+hex("https://music.apple.com/cn/song/abc/123")
        assertEquals("古琴",parseHits("rows[1]{hit}:\n  \"$hit\"").single().title)
    }
}
