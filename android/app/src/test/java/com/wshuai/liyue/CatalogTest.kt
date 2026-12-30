package com.wshuai.liyue

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class CatalogTest {
    @Test fun musicdl(){
        val refs=importSongs("""[{"song_name":"晴天","singers":"周杰倫","duration_s":269,"download_url":"untrusted"},{"song_name":"晴天","singers":"周杰伦"}]""")
        assertEquals(1,refs.size)
        assertEquals(269000L,refs.single().durationMs)
        assertEquals(refs,readRefs(saveRefs(refs)))
        assertFalse(saveRefs(refs).contains("untrusted"))
    }
    @Test fun musicFree(){
        val list=importSongs("""{"sections":{"plugins":[{"title":"bad","artist":"bad"}],"musicSheets":[{"musicList":[{"title":"讓酒","artist":"劉宇寧"}]}]}}""")
        assertEquals("MusicFree",list.single().origin)
    }
    @Test fun nuclear(){
        assertEquals("A, B",importSongs("""{"playlist":{"items":[{"track":{"title":"Song","artists":[{"name":"A"},{"name":"B"}]}}]}}""").single().artist)
    }
    @Test fun lake(){
        assertEquals(185000L,importSongs("""{"title":"x","artist":"a","duration":185000,"uri":"file:///x"}""").single().durationMs)
    }
    @Test fun guard(){
        val s=SongRef("讓酒 (電視劇《沙海》插曲)","劉宇寧","musicdl",220000)
        assertTrue(s.matchesLocal("让酒","刘宇宁",221000))
        assertFalse(s.matchesLocal("让酒","刘宇宁",270000))
        assertFalse(s.matchesLocal("让酒 (Live)","刘宇宁",220000))
        assertFalse(s.matchesLocal("让酒","别人",220000))
    }
    @Test fun grouping(){
        val a=catalogPages(JSONObject("""{"results":[{"trackName":"讓酒","artistName":"劉宇寧","trackViewUrl":"https://music.apple.com/tw/album/a/1?i=3"},{"trackName":"X","artistName":"Y","trackViewUrl":"https://fake.example/song/4"}]}""")).single()
        val b=musicPage("让酒","https://open.spotify.com/track/a")!!
        assertEquals(2,aggregate(listOf(a),listOf(a,b)).single().size)
        val other=a.copy(identity="other",song=SongRef("让酒","别人","Apple Music"))
        assertEquals(3,aggregate(listOf(a,other),listOf(b)).size)
        assertEquals(2,aggregate(listOf(a),listOf(b.copy(title="让酒 Live"))).size)
    }
    @Test fun query(){assertEquals("A+B & 晴天",catalogUrl("A+B & 晴天").queryParameter("term"))}
}
