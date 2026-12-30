package com.wshuai.liyue.player

import org.junit.Assert.*
import org.junit.Test

class TagWriterTest {
    private fun suggest(title: String, artist: String = "", album: String = "") =
        tagSuggestions(SongTags(title, artist, album)).associate { it.field to it.value }

    @Test fun suggestsSongSingerAndShow() {
        assertEquals(
            mapOf(TagField.TITLE to "不凡", TagField.ARTIST to "王铮亮", TagField.ALBUM to "凡人修仙传"),
            suggest("《凡人修仙传》主题曲《不凡》王铮亮｜百万级录音棚试听", "JLRS-jayfm"),
        )
    }

    @Test fun keepsOriginalSpellingOfTheSong() {
        assertEquals("Some Song", suggest("Some Song (Official Video)", "Band")[TagField.TITLE])
        assertEquals("讓酒", suggest("摩登兄弟劉宇寧《讓酒》Official HD MV")[TagField.TITLE])
    }

    @Test fun cleanTagsNeedNoSuggestion() {
        assertTrue(suggest("晴天", "周杰伦", "叶惠美").isEmpty())
        assertTrue(suggest("").isEmpty())
    }

    @Test fun cleansWhitespaceAndControlCharacters() {
        assertEquals("a b c", cleanTag("  a\n b\u0000\tc "))
    }

    @Test fun validatesFields() {
        assertNull(tagProblem(SongTags("歌", "", "")))
        assertEquals("歌名不能为空", tagProblem(SongTags(" \n", "a", "b")))
        assertNull(tagProblem(SongTags("x".repeat(MAX_TAG_LENGTH), "", "")))
        assertTrue(tagProblem(SongTags("x", "y".repeat(MAX_TAG_LENGTH + 1), ""))!!.startsWith("歌手"))
        assertTrue(tagProblem(SongTags("x", "", "y".repeat(MAX_TAG_LENGTH + 1)))!!.startsWith("专辑"))
    }

    @Test fun recognisesMp3() {
        assertTrue(isMp3("audio/mpeg", null))
        assertTrue(isMp3(null, "a.MP3"))
        assertFalse(isMp3("audio/flac", "a.flac"))
        assertFalse(isMp3(null, null))
    }
}
