package com.wshuai.liyue.player
import org.junit.Assert.*
import org.junit.Test

class SongIdentityTest {
    private val lib = listOf(songIdOf("《凡人修仙传》主题曲《不凡》王铮亮｜百万级录音棚试听", "JLRS-jayfm"))

    @Test fun sameSongDifferentUploads() {
        for (t in listOf(
            "不凡 (凡人修仙传 结婴曲 高清音源 回顾版MV) / 王铮亮 唱",
            "王铮亮《不凡（动画《凡人修仙传》主题曲）》百万豪装录音棚大声听",
            "国漫《凡人修仙传》片头曲——王铮亮-《不凡》，你我皆凡人",
            "王錚亮 - 不凡",
            "【凡人修仙传】主题曲 不凡 完整版",
        )) assertTrue(t, sameSong(t, "某上传者", lib))
    }
    @Test fun differentSongsStay() {
        for (t in listOf(
            "【Hi-Res无损MV|4K】段奥娟《凡人》《凡人修仙传》片尾曲",
            "【旅人】王铮亮（凡人修仙传重返天南插曲）",
            "《凡人修仙传》 钱润玉 插曲《归期》录音室版",
            "周杰伦 晴天",
        )) assertFalse(t, sameSong(t, "某上传者", lib))
        // The same title by another singer is a different recording.
        assertFalse(sameSong("《不凡》 张杰", "张杰", lib))
    }
    @Test fun unknownSingersAreNotMerged() {
        // The singer is not in the app's list: the part before the dash is still the singer.
        assertEquals("hello", songIdOf("Adele - Hello", "Adele").song)
        assertEquals("adele", songIdOf("Adele - Hello", "Adele").singer)
        assertEquals("黄昏", songIdOf("周传雄 - 黄昏", "某频道").song)
        // "Song - Singer" is recognised when the artist tag names the singer.
        assertEquals("hello", songIdOf("Hello - Adele", "Adele").song)
        val adele = listOf(songIdOf("Adele - Hello", "Adele"))
        assertFalse(sameSong("Adele - Someone Like You", "Adele", adele))
        assertTrue(sameSong("Adele - Hello (Official Music Video)", "AdeleVEVO", adele))
        assertFalse(sameSong("周传雄 - 寂寞沙洲冷", "x", listOf(songIdOf("周传雄 - 黄昏", "x"))))
        // The same song name by two singers the app does not know stays two songs.
        assertFalse(sameSong("乙歌手 - 夜曲", "乙", listOf(songIdOf("甲歌手 - 夜曲", "甲"))))
        // No singer on either side: only identical titles count.
        assertFalse(sameSong("夜曲 钢琴版 上传者乙", "", listOf(songIdOf("夜曲", ""))))
        assertTrue(sameSong("夜曲", "", listOf(songIdOf("夜曲", ""))))
        val items = listOf(
            Triple("周传雄 - 黄昏", "a", 5_000_000L), Triple("周传雄 - 寂寞沙洲冷", "a", 4_000_000L),
            Triple("Adele - Hello", "Adele", 6_000_000L), Triple("Adele - Someone Like You", "Adele", 3_000_000L))
        assertTrue(duplicateIndexes(items).isEmpty())
    }
    @Test fun duplicatesKeepTheLargest() {
        val items = listOf(
            Triple("王錚亮 - 不凡", "a", 3_000_000L),
            Triple("《凡人修仙传》主题曲《不凡》王铮亮", "b", 9_000_000L),
            Triple("周杰倫 Jay Chou【晴天 Sunny Day】Official MV", "周杰倫 Jay Chou", 8_000_000L),
            Triple("不凡 王铮亮 凡人修仙传主题曲", "c", 5_000_000L),
            Triple("段奥娟《凡人》", "d", 4_000_000L),
        )
        assertEquals(setOf(0, 3), duplicateIndexes(items))
        assertTrue(duplicateIndexes(items.take(1)).isEmpty())
    }
    @Test fun versionsAreDifferentRecordings() {
        val studio = listOf(songIdOf("周杰伦 晴天", ""))
        for (t in listOf("晴天 (Live) 周杰伦", "晴天 伴奏 周杰伦", "晴天cover周杰伦", "周杰伦 晴天 DJ版", "周杰伦 晴天 钢琴版", "周杰伦 晴天 加速版", "周杰伦 晴天 Remix"))
            assertFalse(t, sameSong(t, "", studio))
        assertTrue(sameSong("周杰倫 Jay Chou【晴天 Sunny Day】-Official Music Video", "", studio))
        assertTrue(sameSong("周杰伦 - 晴天【歌词】", "", studio))
        assertTrue(sameSong("晴天 (Live) 周杰伦 2019", "", listOf(songIdOf("周杰伦 晴天 现场", ""))))
        val items = listOf(Triple("周杰伦 晴天", "", 9L), Triple("周杰伦 晴天 现场", "", 8L), Triple("周杰伦 晴天 伴奏", "", 7L), Triple("周杰伦《晴天》MV", "", 6L))
        assertEquals(setOf(3), duplicateIndexes(items))
    }
}
