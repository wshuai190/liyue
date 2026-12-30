package com.wshuai.liyue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryTest {
    private fun texts(typed: String, history: List<String>, names: List<String>, limit: Int = 8) =
        suggest(typed, history, suggestNames(names), limit).map { it.text }

    @Test fun newestFirstAndTrimmed() {
        assertEquals(listOf("晴天", "仙逆"), addHistory(listOf("仙逆"), "  晴天 "))
    }

    @Test fun repeatedQueryMovesToFront() {
        val list = listOf("仙逆", "周杰伦", "Hello")
        assertEquals(listOf("周杰倫", "仙逆", "Hello"), addHistory(list, "周杰倫"))
        assertEquals(listOf("HELLO", "仙逆", "周杰伦"), addHistory(list, "HELLO"))
    }

    @Test fun keepsAtMostThirty() {
        val list = (1..40).fold(emptyList<String>()) { acc, i -> addHistory(acc, "q$i") }
        assertEquals(30, list.size)
        assertEquals("q40", list.first())
        assertEquals("q11", list.last())
    }

    @Test fun linksAndBlanksAreNotRecorded() {
        val list = listOf("仙逆")
        for (q in listOf("", "  \n", "https://youtu.be/x", "看 https://youtu.be/x", "spotify:track:1", " Spotify:album:2"))
            assertEquals(list, addHistory(list, q))
    }

    @Test fun removesOneEntry() {
        assertEquals(listOf("仙逆"), removeHistory(listOf("凡人修仙传", "仙逆"), "凡人修仙傳"))
        assertEquals(listOf("仙逆"), removeHistory(listOf("仙逆"), "剑来"))
    }

    @Test fun encodingKeepsAnyCharacter() {
        val list = listOf("a,b", "line\nbreak", "\"quoted\" \\ [x]", "古琴 🎵", "</tag>\t|")
        assertEquals(list, decodeHistory(encodeHistory(list)))
        assertTrue(decodeHistory(encodeHistory(emptyList())).isEmpty())
    }

    @Test fun damagedDataIsEmptyHistory() {
        for (raw in listOf(null, "", "not json", "{}", "[")) assertTrue(decodeHistory(raw).isEmpty())
        assertEquals(listOf("仙逆"), decodeHistory("[1,null,\"仙逆\"]"))
    }

    @Test fun nothingTypedShowsRecentOnly() {
        val history = (1..12).map { "q$it" }
        assertEquals(history.take(8), texts(" ", history, listOf("周杰伦")))
        assertTrue(texts("", emptyList(), listOf("周杰伦")).isEmpty())
    }

    @Test fun historyComesBeforeLibrary() {
        val result = suggest("晴", listOf("周杰伦 晴天", "仙逆"), suggestNames(listOf("晴天", "雨天")))
        assertEquals(listOf(Suggestion("周杰伦 晴天", true), Suggestion("晴天", false)), result)
    }

    @Test fun simplifiedAndTraditionalMatchBothWays() {
        assertEquals(listOf("劍來"), texts("剑来", listOf("劍來"), emptyList()))
        assertEquals(listOf("剑来"), texts("劍", emptyList(), listOf("剑来")))
    }

    @Test fun halfTypedAliasStillMatches() {
        assertEquals(listOf("Jay Chou"), texts("jay", emptyList(), listOf("Jay Chou")))
    }

    @Test fun duplicatesAreMergedAndLimitApplies() {
        assertEquals(listOf("剑来"), texts("剑", listOf("剑来"), listOf("劍來", "剑来")))
        assertEquals(3, texts("s", emptyList(), (1..9).map { "s$it" }, limit = 3).size)
    }
}
