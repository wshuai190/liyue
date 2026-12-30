package com.wshuai.liyue.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorksTest {
    private fun track(title: String, artist: String = "", album: String? = null, folder: String? = null, file: String = "", ms: Long = 60_000) =
        WorkTrack(title, artist, album, folder, file, ms)

    @Test fun rolesComeFromTheOriginalTitle() {
        assertEquals(SongRole.THEME, roleOf("不凡", "动画《凡人修仙传》主题曲《不凡》", "凡人修仙传"))
        assertEquals(SongRole.OPENING, roleOf("某歌 片頭曲", "", null))
        assertEquals(SongRole.ENDING, roleOf("剑来 片尾主题曲", "", null))
        assertEquals(SongRole.ENDING, roleOf("剑来 ED2", "", null))
        assertEquals(SongRole.INSERT, roleOf("仙逆 OST 插曲", "", null))
        assertEquals(SongRole.CHARACTER, roleOf("韩立角色曲", "", null))
        assertEquals(SongRole.SCORE, roleOf("战斗", "", "凡人修仙传 原聲帶"))
        assertEquals(SongRole.OTHER, roleOf("Lost Red", "", "凡人修仙传"))
    }

    @Test fun tracksAreGroupedByShow() {
        val works = groupWorks(listOf(
            track("晴天", "周杰伦"),
            track("《藏海传》片尾曲《归途》"),
            track("晚风", folder = "凡人修仙传", file = "片尾曲 晚风"),
            track("动画《凡人修仙传》主题曲《不凡》 王铮亮"),
            track("不凡", "王铮亮", album = "凡人修仙傳", ms = -1),
            // The show is only known from the other track's title.
            track("海上", album = "藏海传"),
        ))
        assertEquals(listOf("凡人修仙传", "藏海传"), works.map { it.name })
        assertEquals(listOf(3, 2, 4), works[0].members.map { it.index })
        assertEquals(listOf(SongRole.THEME, SongRole.ENDING, SongRole.OTHER), works[0].members.map { it.role })
        assertEquals(120_000L, works[0].durationMs)
        assertEquals(listOf("不凡", "晚风"), works[0].songs)
        assertEquals(listOf(1, 5), works[1].members.map { it.index })
        assertTrue(groupWorks(emptyList()).isEmpty())
    }

    @Test fun suffixesAreNotPartOfTheName() {
        assertEquals("不凡", plainSongName("不凡 （動畫《凡人修仙傳》主題曲） [Live]"))
        assertEquals("不凡", plainSongName("不凡 - 《凡人修仙传》动画主题曲"))
        assertEquals("不凡", plainSongName("不凡《凡人修仙传》片尾曲"))
        assertEquals("《不凡》", plainSongName("《不凡》"))
        assertEquals("凡人修仙传 OST - 夜曲", plainSongName("凡人修仙传 OST - 夜曲"))
        assertEquals("(序)", plainSongName("(序)"))
    }

    @Test fun missingSongsIgnoreScriptAndSuffix() {
        val catalogue = listOf("不凡 (動畫主題曲)", "時光序曲", "时光序曲 - 伴奏", "Lost", "晚風", "")
        assertEquals(listOf("時光序曲", "Lost"), missingSongs(listOf("不凡", "晚风 (Live)"), catalogue))
        assertEquals(listOf("Lost", "晚風"), missingSongs(listOf("不凡"), catalogue, listOf("【4K】时光序曲 完整")))
        assertTrue(missingSongs(listOf("不凡"), emptyList()).isEmpty())
    }

    @Test fun catalogueRowsMustNameTheShow() {
        val rows = listOf(WorkSong("不凡", "a", "凡人修仙傳 動畫原聲帶"), WorkSong("凡人歌", "b", "精选"))
        assertEquals(listOf("不凡"), songsOfWork("凡人修仙传", rows).map { it.title })
    }

    @Test fun lengthAndSearchWords() {
        assertEquals("", workLength(0))
        assertEquals("1 分钟", workLength(5_000))
        assertEquals("1 小时 5 分", workLength(65 * 60_000L))
        assertEquals("剑来 晚風", workSearch("剑来", "晚風 (片尾曲)"))
        assertEquals("劍來 晚風", workSearch("剑来", "劍來 晚風"))
    }
}
