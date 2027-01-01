package com.wshuai.liyue
import android.net.Uri
import com.wshuai.liyue.player.*
import org.junit.Assert.*
import org.junit.Test

class MediaPageTest {
    @Test fun pages(){
        val b=mediaPage("《凡人修仙传》主题曲《不凡》王铮亮_哔哩哔哩_bilibili","https://m.bilibili.com/video/BV1hurkBrE9L?spm=1")!!
        assertEquals("https://www.bilibili.com/video/BV1hurkBrE9L",b.link)
        assertEquals("《凡人修仙传》主题曲《不凡》王铮亮",b.title)
        assertTrue(b.media)
        assertEquals(b.identity,musicPage("x","https://bilibili.com/video/BV1hurkBrE9L")!!.identity)
        assertEquals("https://www.bilibili.com/video/av244518455",mediaPage("a","https://bilibili.com/video/av244518455")!!.link)
        val y=mediaPage("王錚亮【凡心】 - YouTube","https://youtube.com/watch?v=MbahN8ti3ho&xstg=CAMS")!!
        assertEquals("https://www.youtube.com/watch?v=MbahN8ti3ho",y.link)
        assertEquals("王錚亮【凡心】",y.title)
        assertEquals(y.identity,mediaPage("a","https://youtu.be/MbahN8ti3ho")!!.identity)
        assertEquals(y.identity,mediaPage("a","https://music.youtube.com/watch?v=MbahN8ti3ho")!!.identity)
        for(bad in listOf("https://search.bilibili.com/all?keyword=x","http://www.bilibili.com/video/BV1hurkBrE9L",
            "https://bilibili.com.invalid/video/BV1hurkBrE9L","https://www.bilibili.com/video/BV1/../x","https://www.bilibili.com/read/cv1",
            "https://music.youtube.com/podcast/z4tAjKu9UM0","https://youtube.com/watch?v=short","https://youtube.com/playlist?list=x",
            "https://user@youtube.com/watch?v=MbahN8ti3ho","https://youtube.com:8443/watch?v=MbahN8ti3ho"))
            assertNull(bad,mediaPage("标题",bad))
        // Results without a real title are dropped.
        assertNull(mediaPage("youtube.com/watch","https://youtube.com/watch?v=MbahN8ti3ho"))
        assertFalse(musicPage("晴天","https://music.apple.com/tw/song/x/456")!!.media)
    }
    @Test fun onlyDownloadable(){
        val rows=listOf(
            musicPage("晴天","https://music.apple.com/tw/song/x/456")!!,
            mediaPage("【4K完整版】凡人修仙传 EP206 MultiSub","https://www.bilibili.com/video/BV1aaaaaaaaa")!!,
            mediaPage("《不凡》王铮亮","https://www.bilibili.com/video/BV1bbbbbbbbb")!!)
        val r=downloadable(rows,"免费")
        assertEquals(listOf("《不凡》王铮亮","【4K完整版】凡人修仙传 EP206 MultiSub"),r.rows.map{it.title})
        assertEquals("2 条可下载 · 免费",r.info)
        assertEquals("未找到可下载的视频音源 · 免费",downloadable(rows.take(1),"免费").info)
        assertTrue(selectBody("不凡",MEDIA_SITES).toString().contains("site:bilibili.com OR site:youtube.com"))
    }
    @Test fun listenAtRandom(){
        val lib=listOf("《凡人修仙传》主题曲《不凡》王铮亮" to "x","凡人修仙传背景音乐" to "y","周杰倫 晴天" to "","Unknown" to "z")
        val seeds=listenSeeds(lib)
        assertEquals("凡人修仙传 主题曲 插曲",seeds.first())
        assertTrue("周杰伦 歌曲" in seeds && "王铮亮 歌曲" in seeds)
        assertEquals(listOf("华语 流行 新歌","经典 老歌","影视剧 OST 主题曲","民谣 歌曲","欧美 流行 热门歌曲"),listenSeeds(emptyList()))
        val rows=listOf(
            musicPage("晴天","https://music.apple.com/tw/song/x/456")!!,
            mediaPage("凡人修仙传 EP206 MultiSub","https://www.bilibili.com/video/BV1aaaaaaaaa")!!,
            mediaPage("刘宇宁 歌曲合集 30首","https://www.bilibili.com/video/BV1cccccccccc".dropLast(1))!!,
            mediaPage("周杰倫 - 晴天【歌詞】","https://www.bilibili.com/video/BV1dddddddddd".dropLast(1))!!,
            mediaPage("刘宇宁《讲真的》","https://www.bilibili.com/video/BV1bbbbbbbbb")!!)
        assertEquals(listOf("刘宇宁《讲真的》"),freshPicks(rows,setOf(com.wshuai.liyue.player.libraryKey("周杰倫 - 晴天【歌詞】"))).map{it.title})
    }
    @Test fun batch(){
        assertEquals(listOf("凡人修仙传 主题曲","刘宇宁","周杰伦"),bulkKeywords("凡人修仙传 主题曲\n\n 刘宇宁 ，周杰伦\n刘宇宁\nhttps://x.y/z"))
        assertEquals(2,bulkKeywords("歌手甲\n歌手乙").size)
        val list=listOf(
            Track("凡人修仙传 EP206 MultiSub",durationSec=1500,url="a"),
            Track("刘宇宁《讲真的》官方MV",durationSec=240,url="b"),
            Track("刘宇宁《讲真的》歌词版",durationSec=242,url="c"),
            Track("刘宇宁 歌曲合集 30首",durationSec=5400,url="d"),
            Track("刘宇宁《让酒》翻唱",durationSec=200,url="e"),
            Track("刘宇宁《让酒》",durationSec=20,url="f"),
            Track("刘宇宁《乞丐》",durationSec=null,url="g"),
            Track("刘宇宁《烽月》",durationSec=230,url="h"),
            Track("刘宇宁《天问》",durationSec=250,url="i"))
        val onPhone=setOf(com.wshuai.liyue.player.libraryKey("刘宇宁《烽月》"))
        assertEquals(listOf("b","g","i"),bulkPicks(list,onPhone,5).map{it.url})
        assertEquals(listOf("b"),bulkPicks(list,onPhone,1).map{it.url})
        // Clips about the singer are not songs; a song already known in any upload is skipped.
        val clips=listOf(Track("《開始推理吧》| 劉宇寧 張凌赫｜2026騰訊視頻星光大賞",durationSec=200,url="x"),
            Track("刘宇宁｜只要不開口！開口要麼垮，要麼蘇死你！",durationSec=200,url="y"),
            Track("刘宇宁 - 讲真的 (官方MV)",durationSec=240,url="z"),
            Track("刘宇宁《烽月》动态歌词",durationSec=230,url="w"))
        val known=mutableListOf(com.wshuai.liyue.player.songIdOf("【Official MV】《烽月》 by Liu Yuning 刘宇宁","x"))
        assertEquals(listOf("z"),bulkPicks(clips,emptySet(),5,known).map{it.url})
        assertEquals("刘宇宁 歌曲 官方 MV",bulkSearchText("刘宇宁"))
        assertEquals("劉宇寧 歌曲 官方 MV",bulkSearchText("劉宇寧"))
        assertEquals("凡人修仙传 主题曲",bulkSearchText("凡人修仙传 主题曲"))
        assertEquals("刘宇宁 让酒",bulkSearchText("刘宇宁 让酒"))
    }
    @Test fun radioPicksAreSongs(){
        assertTrue(looksMusical("陈楚生《天外的天》歌词版【牧神记】动画主题曲"))
        assertTrue(looksMusical("周杰倫 Jay Chou【青花瓷 Blue and White Porcelain】-Official Music Video"))
        assertTrue(looksMusical("牧神记 OST 式微"))
        assertFalse(looksMusical("牧神记：可爱的小狐狸狐灵儿"))
        assertFalse(looksMusical("《re一下》牧神记第一集"))
        assertFalse(looksMusical("牧神记 名场面 《天外的天》响起"))
        val rows=listOf(mediaPage("牧神记：可爱的小狐狸狐灵儿","https://www.bilibili.com/video/BV1aaaaaaaaa")!!,
            mediaPage("陈楚生《天外的天》【牧神记】动画主题曲","https://www.bilibili.com/video/BV1bbbbbbbbb")!!)
        assertEquals(listOf("陈楚生《天外的天》【牧神记】动画主题曲"),freshPicks(rows,emptySet()).map{it.title})
    }
    @Test fun episodesLast(){
        assertTrue(looksEpisode("【4K完整版】✨韩立深陷血罗罩【凡人修仙传】EP206 MultiSub #animation"))
        assertTrue(looksEpisode("凡人修仙传 第12集"))
        assertFalse(looksEpisode("《凡人》完整版 段奥娟 片尾曲"))
        assertFalse(looksEpisode("Deep Sleep"))
        val ep=Track("凡人修仙传 EP206 MultiSub",durationSec=1500,url="a")
        val song=Track("凡人修仙传 主题曲 不凡 王铮亮",durationSec=212,url="b")
        val mix=Track("凡人修仙传 OST 合集",durationSec=1600,url="c")
        assertEquals(listOf(song,mix,ep),orderResults("凡人修仙传",SearchResult("",listOf(ep,mix,song))).tracks)
    }
    @Test fun categories(){
        assertEquals(listOf("影视原声"),categoriesOf("不凡 (動畫《凡人修仙傳》主題曲)","王錚亮",null,null))
        assertEquals(listOf("古风国乐","纯音乐"),categoriesOf("古琴 流水","管平湖","纯音乐",null))
        assertEquals(listOf("现场"),categoriesOf("晴天 Live","周杰伦",null,null))
        assertEquals(listOf("自然白噪","开放音频"),categoriesOf("Thunderstorm with Soft Rain","",null,"Open"))
        assertEquals(listOf("其他"),categoriesOf("晴天","周杰伦","叶惠美",null))
        assertFalse("现场" in categoriesOf("Olive Tree","x",null,null))
        assertEquals("凡人修仙传",archiveFolder(Track("《凡人修仙傳》主题曲《不凡》王铮亮")))
        assertEquals("古风国乐",archiveFolder(Track("古琴 流水","管平湖")))
        assertEquals("周杰伦",archiveFolder(Track("周杰倫 Jay Chou【晴天 Sunny Day】Official MV","周杰倫 Jay Chou")))
        assertEquals("刘宇宁",archiveFolder(Track("摩登兄弟劉宇寧《讓酒》Official HD MV")))
        assertNull(archiveFolder(Track("Unknown Song","someone")))
    }
    @Test fun worksAndSingers(){
        assertEquals("仙逆",workOf("仙逆 动画 片尾曲"))
        assertEquals("牧神记",workOf("【牧神记】OST 合集"))
        assertEquals("沙海",workOf("讓酒 (電視劇《沙海》插曲)"))
        assertEquals("某某传",workOf("《某某传》主题曲《歌名》"))
        assertNull(workOf("《让酒》 刘宇宁"))
        assertEquals("林俊杰",singerOf("江南 Live","林俊傑 JJ Lin"))
        assertEquals("周杰伦",singerOf("Jay Chou 晴天",""))
        assertNull(singerOf("晴天 cover","某人"))
    }
}
