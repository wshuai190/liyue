package com.wshuai.liyue
import org.junit.Assert.*
import org.junit.Test
class DiscoveryTest {
    @Test fun domains(){
        for(url in listOf("http://music.apple.com/song/1","https://music.apple.com.invalid/song/1","https://music.apple.com@invalid.com/song/1","https://open.spotify.com:8080/track/1"))
            assertNull(musicPage("晴天",url))
    }
    @Test fun editions(){
        val a=musicPage("晴天","https://music.apple.com/tw/album/abc/123?i=456")!!
        val b=musicPage("晴天","https://music.apple.com/au/song/xyz/456")!!
        assertEquals(a.identity,b.identity)
        assertNotEquals(a.identity,musicPage("不同","https://music.apple.com/tw/album/abc/123?i=789")!!.identity)
    }
    @Test fun matches(){
        val list=listOf("讓酒 (電視劇《沙海》插曲)","让酒 - 刘宇宁","毒酒 - 刘宇宁","刘宇宁").mapIndexed{i,s->MusicPage(s,"","",i.toString())}
        assertEquals(list.take(2),titleMatches("刘宇宁 让酒",list))
    }
}
