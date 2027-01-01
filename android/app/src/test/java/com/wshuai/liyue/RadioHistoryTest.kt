package com.wshuai.liyue

import com.wshuai.liyue.player.PlayEvent
import com.wshuai.liyue.player.TrackRef
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RadioHistoryTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    private fun page(title: String, id: Char) =
        mediaPage(title, "https://www.bilibili.com/video/BV1" + id.toString().repeat(9))!!

    private fun play(title: String, listenedMs: Long, completed: Boolean) =
        PlayEvent(TrackRef(title, ""), now, listenedMs, completed)

    @Test fun listeningCountsMoreThanOwning() {
        val library = listOf("周杰伦 晴天" to "", "周杰伦 稻香" to "", "刘宇宁《让酒》" to "", "林俊杰 江南" to "")
        val events = List(3) { play("刘宇宁《让酒》", 200_000, true) } + List(4) { play("林俊杰 江南", 3_000, false) }
        val seeds = weightedSeeds(library, events).toMap()
        assertTrue(seeds.getValue("刘宇宁 歌曲") > seeds.getValue("周杰伦 歌曲"))
        assertTrue(seeds.getValue("周杰伦 歌曲") > seeds.getValue("林俊杰 歌曲"))
        assertTrue(seeds.getValue("林俊杰 歌曲") > 0)
        assertTrue("华语 流行 新歌" in seeds)
    }

    @Test fun favouritesAndDislikesChangeTheSeeds() {
        val library = listOf("周杰伦 晴天" to "", "刘宇宁《让酒》" to "")
        val liked = weightedSeeds(library, favourites = listOf("刘宇宁《让酒》" to "")).toMap()
        assertTrue(liked.getValue("刘宇宁 歌曲") > liked.getValue("周杰伦 歌曲"))
        val without = weightedSeeds(library, dislikes = listOf(RadioDislike(DislikeScope.SINGER, "刘宇宁"))).toMap()
        assertFalse("刘宇宁 歌曲" in without)
        assertTrue("周杰伦 歌曲" in without)
    }

    @Test fun seedsAreWeightedAndNotRepeated() {
        val seeds = listOf("a" to 9.0, "b" to 1.0, "c" to 0.1)
        val random = Random(7)
        val picked = List(1000) { pickSeed(seeds, random = random) }
        assertTrue(picked.count { it == "a" } in 800..970)
        assertTrue(picked.any { it == "b" })
        repeat(100) { assertNotEquals("a", pickSeed(seeds, listOf("a"), random)) }
        // Everything was used lately: only the very last one is still avoided.
        repeat(100) { assertNotEquals("b", pickSeed(seeds, listOf("b", "a", "c"), random)) }
        assertEquals("x", pickSeed(listOf("x" to 1.0), listOf("x"), random))
        assertNull(pickSeed(emptyList(), random = random))
    }

    @Test fun nothingIsOfferedTwiceWithinAMonth() {
        val first = page("刘宇宁《讲真的》官方MV", 'a')
        val memory = RadioMemory().withOffers(listOf(first), now)
        val again = listOf(first, page("刘宇宁《讲真的》歌词版", 'b'), page("陈楚生《天外的天》MV", 'c'))
        fun titles(at: Long) = freshPicks(again, emptySet(), memory = memory, now = at).map { it.title }
        assertEquals(listOf("陈楚生《天外的天》MV"), titles(now + 29 * day))
        // Afterwards the song may return, still only one upload of it.
        assertEquals(listOf("刘宇宁《讲真的》官方MV", "陈楚生《天外的天》MV"), titles(now + 31 * day))
    }

    @Test fun memoryIsLimited() {
        val pages = List(RADIO_MEMORY_SIZE + 20) { MusicPage("《歌$it》", "", "", "id:$it", media = true) }
        val memory = RadioMemory().withOffers(pages, now)
        assertEquals(RADIO_MEMORY_SIZE, memory.offers.size)
        assertEquals("id:20", memory.offers.first().page)
        val moved = memory.withOffers(listOf(pages[30]), now + 1)
        assertEquals(RADIO_MEMORY_SIZE, moved.offers.size)
        assertEquals("id:30", moved.offers.last().page)
        assertEquals(listOf("d", "c", "b"), listOf("a", "b", "c", "d").fold(RadioMemory()) { m, s -> m.withSeed(s) }.seeds)
    }

    @Test fun dislikes() {
        val song = RadioDislike(DislikeScope.SONG, "刘宇宁《讲真的》官方MV", "bilibili:x", now)
        assertTrue(disliked("随便什么", "bilibili:x", listOf(song)))
        assertTrue(disliked("刘宇宁《讲真的》歌词版", "bilibili:y", listOf(song)))
        assertFalse(disliked("刘宇宁《让酒》", "bilibili:z", listOf(song)))
        val singer = RadioDislike(DislikeScope.SINGER, "刘宇宁", at = now)
        assertTrue(disliked("劉宇寧《讓酒》Official HD MV", "bilibili:z", listOf(singer)))
        assertFalse(disliked("周杰伦《晴天》", "bilibili:z", listOf(singer)))
        val memory = RadioMemory().withDislike(song).withDislike(singer).withDislike(singer.copy(at = now + 1))
        assertEquals(2, memory.dislikes.size)
        assertEquals(listOf(song), memory.withoutDislike(singer).dislikes)
        val rows = listOf(page("刘宇宁《让酒》MV", 'a'), page("周杰伦《晴天》MV", 'b'))
        assertEquals(listOf("周杰伦《晴天》MV"), freshPicks(rows, emptySet(), memory = memory, now = now).map { it.title })
    }

    @Test fun fileSurvivesDamage() {
        val memory = RadioMemory().withOffers(listOf(page("刘宇宁《让酒》", 'a')), now).withSeed("周杰伦 歌曲")
            .withDislike(RadioDislike(DislikeScope.SINGER, "刘宇宁", at = now))
        assertEquals(memory, decodeRadio(encodeRadio(memory)))
        for (bad in listOf("", "{", "[]", "null", encodeRadio(memory).dropLast(9))) assertEquals(RadioMemory(), decodeRadio(bad))
        val partly = """{"offers":[["p","歌",5],["q"],7,["","x",5]],"dislikes":[["WHAT","x","",1],["SONG","歌","p",1]],"seeds":[3,"a"]}"""
        assertEquals(
            RadioMemory(listOf(RadioOffer("p", "歌", 5)), listOf(RadioDislike(DislikeScope.SONG, "歌", "p", 1)), listOf("a")),
            decodeRadio(partly),
        )
    }

    @Test fun songsStillToCome() {
        val radio = setOf("stream:a", "stream:b", "stream:c")
        val queue = listOf("stream:a", "12", "stream:b", "stream:c")
        assertEquals(2, radioLeft(queue, 0, radio))
        assertEquals(1, radioLeft(queue, 2, radio))
        assertEquals(0, radioLeft(queue, 3, radio))
        assertEquals(0, radioLeft(emptyList(), -1, radio))
    }

    @Test fun searchAnswer() {
        val json = """{"results":[
            {"title":"凡人修仙传 EP206 MultiSub","url":"https://www.bilibili.com/video/BV1aaaaaaaaa"},
            {"title":"《不凡》王铮亮","url":"https://m.bilibili.com/video/BV1bbbbbbbbb?spm=1"},
            {"title":"《不凡》","url":"https://www.bilibili.com/video/BV1bbbbbbbbb"},
            {"title":"x","url":"http://www.bilibili.com/video/BV1ccccccccc"}, 5]}"""
        assertEquals(listOf("《不凡》王铮亮", "凡人修仙传 EP206 MultiSub"), radioPages(json).map { it.title })
    }
}
