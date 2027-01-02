package com.wshuai.liyue
import org.junit.Assert.*
import org.junit.Test

class SearchOrderTest {
    private val studio = Track("周杰倫 Jay Chou【晴天 Sunny Day】-Official Music Video", url="a")
    private val live = Track("晴天 演唱會 LIVE", "周杰倫", url="b")
    private val cover = Track("周杰伦 晴天 翻唱", url="c")
    private val all = SearchResult("list", listOf(cover,live,studio,studio.copy()))
    @Test fun standard() {
        val list = orderResults("周杰伦 晴天", all).tracks
        assertEquals(studio,list.first())
        assertEquals(3,list.size)
    }
    @Test fun versions() {
        assertEquals(live,orderResults("晴天 现场",all).tracks.first())
        assertEquals(cover,orderResults("晴天 翻唱",all).tracks.first())
    }
    @Test fun ost() {
        val t = Track("凡人修仙傳 動畫原聲帶 不凡")
        val r = SearchResult("",listOf(Track("凡人修仙传 6首 合集"),t))
        assertEquals(t,orderResults("凡人修仙传 动画 OST",r).tracks.first())
    }
    @Test fun aliases() {
        val t = Track("摩登兄弟劉宇寧《讓酒》Official HD MV")
        assertEquals(t,orderResults("刘宇宁 让酒",SearchResult("",listOf(Track("让酒"),t))).tracks.first())
    }
    @Test fun preserveCollection() {
        assertEquals(all,orderResults("https://example.org",all))
        val playlist = all.copy(collection="A")
        assertEquals(playlist,orderResults("晴天",playlist))
    }
}

class VersionHintTest {
    @org.junit.Test fun kinds() {
        fun h(t: String) = versionHint(t)
        org.junit.Assert.assertEquals("翻唱", h("晴天cover周杰伦"))
        org.junit.Assert.assertEquals("现场", h("起风了live版"))
        org.junit.Assert.assertEquals("改编", h("晴天 (Remix)"))
        org.junit.Assert.assertEquals("改编", h("晴天 DJ版"))
        org.junit.Assert.assertEquals("改编", h("《不染》女声版"))
        org.junit.Assert.assertEquals("改编", h("让酒 钢琴版"))
        org.junit.Assert.assertEquals("改编", h("凉凉 加速版"))
        org.junit.Assert.assertEquals("翻唱", h("大鱼 翻自周深"))
        org.junit.Assert.assertEquals("合集", h("孤勇者 1小时循环"))
        org.junit.Assert.assertEquals("改编", h("光年之外 铃声"))
        org.junit.Assert.assertNull(h("DJ Snake - Taki Taki".replace("DJ Snake", "Snake")))
        org.junit.Assert.assertNull(h("周杰伦 晴天"))
        org.junit.Assert.assertNull(h("Olive Tree"))
        org.junit.Assert.assertNull(h("Discover the Mix".replace("Mix", "Mixture")))
    }
}

class QualityTest {
    @org.junit.Test fun estimate() {
        org.junit.Assert.assertEquals("m4a", DEFAULT_QUALITY)
        org.junit.Assert.assertEquals(80, estimateMb(21, DEFAULT_QUALITY))
        org.junit.Assert.assertEquals(80, estimateMb(21, "128"))
        org.junit.Assert.assertEquals(201, estimateMb(21, "320"))
        org.junit.Assert.assertEquals(3, estimateMb(1, "oops"))
    }

    @org.junit.Test fun chartsAndWholeAlbumsAreNoSongs() {
        for (t in listOf("第591期·新鲜华语流行歌曲榜TOP20单曲公布：张震岳《好糟糕的派对》夺冠", "2026年12月必聽新歌 KKBOX華語單曲排行週榜", "皇后乐队Queen全专辑曲目MV", "Top 100 Songs of 2026 MV"))
            org.junit.Assert.assertTrue(t, looksChatter(t))
        for (t in listOf("周杰伦《晴天》官方MV", "ZZ Top - La Grange (Official Music Video)", "【 等你下课 | 官方MV 】周杰伦 with 杨瑞代", "Top of the World - Carpenters MV"))
            org.junit.Assert.assertFalse(t, looksChatter(t))
    }
}
