package com.wshuai.liyue.ai

import com.wshuai.liyue.player.categoriesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AiFeaturesTest {
    private val messy = "【4K】魔道祖师 主题曲《何以歌》Aki阿杰 | 官方MV"

    private fun errorOf(raw: String): String {
        try { completionText(raw) } catch (e: AiException) { return e.message.orEmpty() }
        fail("expected an AiException")
        return ""
    }

    // ---- Engine ----

    @Test fun baseUrlIsNormalised() {
        assertEquals("https://openrouter.ai/api/v1", normalizeBaseUrl(" https://openrouter.ai/api/v1/ "))
        assertEquals("https://openrouter.ai/api/v1", normalizeBaseUrl("https://openrouter.ai/api/v1/chat/completions"))
        assertEquals("https://example.com", normalizeBaseUrl("https://example.com"))
        assertNull(normalizeBaseUrl("http://example.com/v1"))
        assertNull(normalizeBaseUrl("https://user:pw@example.com/v1"))
        assertNull(normalizeBaseUrl("https://example.com/v1?key=1"))
        assertNull(normalizeBaseUrl("example"))
    }

    @Test fun keyShape() {
        assertTrue(validKey("sk-test-0000"))
        assertFalse(validKey("short"))
        assertFalse(validKey("https://openrouter.ai/keys"))
        assertFalse(validKey("\"sk-test-0000\""))
        assertFalse(validKey("sk test 0000"))
    }

    @Test fun completionTextReadsContent() {
        assertEquals("好", completionText("""{"choices":[{"message":{"content":"好"}}]}"""))
        assertEquals("ab", completionText("""{"choices":[{"message":{"content":[{"type":"text","text":"a"},{"text":"b"}]}}]}"""))
    }

    @Test fun completionErrorsInsideOkResponse() {
        assertEquals(httpMessage(429), errorOf("""{"error":{"code":429,"message":"x"}}"""))
        assertEquals(httpMessage(502), errorOf("""{"choices":[{"error":{"code":502},"message":{"content":"half"}}]}"""))
        assertTrue(errorOf("""{"choices":[{"finish_reason":"length","message":{"content":null}}]}""").contains("没有写完"))
        assertTrue(errorOf("""{"choices":[]}""").isNotEmpty())
        assertTrue(errorOf("<html>").isNotEmpty())
        assertTrue(httpMessage(401).contains("Key 无效"))
    }

    @Test fun jsonIsFoundInsideFencesAndProse() {
        val fenced = "好的，结果如下：\n```json\n{\"queries\":[\"a}b\",\"c\\\"]\"]}\n```\n希望有帮助"
        assertEquals(2, answerArray(fenced, "queries")!!.length())
        assertEquals("a}b", answerArray(fenced, "queries")!!.getString(0))
        assertEquals("x", answerObject("<think>{\"works\":1}</think>{\"works\":\"x\"}", "works")!!.getString("works"))
        assertEquals(1, answerArray("参考 [1]：{\"lines\":[\"一\"]}", "lines")!!.length())
        assertEquals("一", answerArray("[1] {\"lines\":[\"一\"]}", "lines")!!.getString(0))
        assertNull(answerObject("{\"works\":[", "works"))
        assertNull(answerArray("没有结果", "lines"))
    }

    // ---- Titles ----

    @Test fun titleFieldsMustOccurInSource() {
        val good = validateCleanTitle(CleanTitle("何以歌", "Aki阿杰", "魔道祖師", "主题曲"), messy, "某上传者")
        assertEquals(CleanTitle("何以歌", "Aki阿杰", "魔道祖師", "主题曲"), good)
        val partly = validateCleanTitle(CleanTitle("何以歌", "周深", " ", "神曲"), messy, "某上传者")
        assertEquals(CleanTitle("何以歌", null, null, "其他"), partly)
        assertEquals("某上传者", validateCleanTitle(CleanTitle(null, "某上传者", null, "其他"), messy, "某上传者")!!.singer)
        assertNull(validateCleanTitle(CleanTitle("晴天", "周杰伦", null, "其他"), messy, "某上传者"))
        // Punctuation occurs in the title but is not a name.
        assertNull(validateCleanTitle(CleanTitle("|", null, null, "其他"), messy, ""))
    }

    @Test fun titlesAreMatchedByIndex() {
        val items = listOf(messy to "", "晴天 周杰伦" to "", "无关" to "")
        val out = parseCleanTitles("""{"items":[{"i":1,"song":"晴天","singer":"周杰伦","work":null,"kind":"其他"},
            {"i":0,"song":"何以歌","singer":null,"work":"魔道祖师","kind":"主题曲"},{"i":9,"song":"晴天"}]}""", items)
        assertEquals(3, out.size)
        assertEquals("何以歌", out[0]!!.song)
        assertEquals("周杰伦", out[1]!!.singer)
        assertNull(out[1]!!.work)
        assertNull(out[2])
        assertEquals(listOf(null, null, null), parseCleanTitles("抱歉", items))
    }

    @Test fun fileNameIsSentWhenItSaysMore() {
        assertEquals("魔道祖师 主题曲 何以歌", titleForAi("何以歌", "魔道祖师 主题曲 何以歌"))
        // The file name only lost the characters a file system forbids.
        assertEquals("何以歌 | MV", titleForAi("何以歌 | MV", "何以歌 MV"))
        assertEquals("何以歌", titleForAi("何以歌", ""))
        assertEquals("何以歌 | track01", titleForAi("何以歌", "track01"))
    }

    @Test fun onlyChangedNamesAreOffered() {
        val clean = CleanTitle("何以歌", "Aki阿杰", null, "主题曲")
        assertNull(changedNames(clean, "何以歌", "Aki阿杰", "魔道祖师"))
        assertEquals(CleanTitle("何以歌", null, null, "主题曲"), changedNames(clean, messy, "Aki阿杰", null))
    }

    // ---- Library filter ----

    private val library = listOf(
        TrackInfo("不谓侠 古风", "萧忆情", null, null, 240_000),
        TrackInfo("不谓侠 古风 cover", "路人", null, null, 230_000),
        TrackInfo("凡人修仙传 主题曲", "某人", null, "凡人修仙传", 600_000),
        TrackInfo("晴天", "Jay Chou", "叶惠美", null, 269_000),
        TrackInfo("古风 长曲", "佚名", null, null, 0),
    )

    @Test fun categoryNamesMatchTheApp() {
        val produced = listOf("主题曲", "古风", "京剧", "演唱会", "翻唱", "伴奏", "白噪音", "晴天")
            .flatMap { categoriesOf(it, "", null, null) } + categoriesOf("x", "", null, "Open")
        assertEquals(LIBRARY_CATEGORIES.toSet(), produced.toSet())
    }

    @Test fun filterIsParsedAndCleaned() {
        val spec = parseFilter("""```json
            {"categories":["古风","翻唱","摇滚"],"singers":[],"works":"凡人修仙传","excludeWords":["翻唱"],
             "includeWords":["a","","翻唱"],"maxMinutes":"5"}
            ```""")!!
        assertEquals(listOf("古风国乐"), spec.categories)
        assertEquals(listOf("凡人修仙传"), spec.works)
        assertEquals(listOf("翻唱"), spec.excludeWords)
        assertTrue(spec.includeWords.isEmpty())
        assertEquals(5.0, spec.maxMinutes!!, 0.0)
    }

    @Test fun unusableFilterIsNull() {
        assertNull(parseFilter("""{"categories":[],"singers":[],"maxMinutes":null}"""))
        assertNull(parseFilter("""{"songs":["晴天"]}"""))
        assertNull(parseFilter("听不懂"))
        assertNull(parseFilter("""{"maxMinutes":-3}"""))
    }

    @Test fun filterSelectsTracks() {
        assertEquals(listOf(0, 4), applyFilter(LibraryFilterSpec(categories = listOf("古风国乐"), excludeWords = listOf("翻唱")), library))
        assertEquals(listOf(3), applyFilter(LibraryFilterSpec(singers = listOf("周杰倫")), library))
        assertEquals(listOf(2), applyFilter(LibraryFilterSpec(works = listOf("凡人修仙傳")), library))
        // An unknown length cannot satisfy a limit.
        assertEquals(listOf(0, 1, 3), applyFilter(LibraryFilterSpec(maxMinutes = 5.0), library))
        assertEquals(listOf(0, 1, 3), applyFilter(LibraryFilterSpec(includeWords = listOf("不谓侠", "晴天")), library))
        assertEquals(listOf(2, 3), applyFilter(LibraryFilterSpec(excludeWords = listOf("古风")), library))
        assertTrue(applyFilter(LibraryFilterSpec(), library).isEmpty())
    }

    // ---- Search rewrite ----

    @Test fun queriesAreValidated() {
        val out = validateQueries(listOf(" 晴 天 ", "", "https://x.com", "周杰伦  晴天", "周杰倫 晴天", "字".repeat(41),
            "Jay 晴天 live", "叶惠美", "七里香"), "晴天")
        assertEquals(listOf("周杰伦 晴天", "Jay 晴天 live", "叶惠美"), out)
        assertEquals(listOf("晴天 周杰伦"), parseQueries("""["晴天 周杰伦", 3]""", "睛天"))
        assertTrue(parseQueries("无", "晴天").isEmpty())
    }

    // ---- Lyrics ----

    @Test fun chineseLyricsAreSkipped() {
        assertTrue(mostlyChinese(listOf("故事的小黄花", "从出生那年就飘着", "oh")))
        assertTrue(mostlyChinese(listOf("", "♪ 12")))
        assertFalse(mostlyChinese(listOf("Hello from the other side", "你好")))
        assertFalse(mostlyChinese(listOf("残酷な天使のように", "少年よ神話になれ")))
        assertFalse(mostlyChinese(listOf("사랑해요")))
    }

    @Test fun translationNeedsEveryLine() {
        val source = listOf("Hello", "Goodbye")
        assertEquals(listOf("你好", "再见"), parseTranslation("""{"lines":["你好"," 再见\n"]}""", source))
        assertNull(parseTranslation("""{"lines":["你好再见"]}""", source))
        assertNull(parseTranslation("""{"lines":["你好",""]}""", source))
        assertNull(parseTranslation("""{"lines":["你好",null]}""", source))
        assertNotNull(validateTranslation(listOf("Hello", ""), listOf("你好", "")))
    }
}
