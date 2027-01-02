package com.wshuai.liyue

import com.wshuai.liyue.player.StreamResolver
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** SoundCloud, searching all sites at once and how YouTube is treated after a refusal. Made-up answers, except with `-Ponline`. */
class SourcesTest {
    private fun sound(preset: String, protocol: String = "hls", snipped: Boolean = false) =
        """{"url":"https://api-v2.soundcloud.com/media/$preset","preset":"$preset","snipped":$snipped,"format":{"protocol":"$protocol"}}"""
    private fun song(name: String, sounds: List<String>, policy: String = "MONETIZE", duration: Int = 200_000, full: Int = duration) =
        """{"title":"$name","duration":$duration,"full_duration":$full,"policy":"$policy","permalink_url":"https://soundcloud.com/someone/${name.lowercase()}?in=x",
            "artwork_url":"https://i1.sndcdn.com/artworks-1-large.jpg","track_authorization":"pass","user":{"username":"Someone"},
            "publisher_metadata":{"artist":"Singer"},"media":{"transcodings":[${sounds.joinToString(",")}]}}"""

    @Test fun onlyWhatAVisitorHearsInFullIsUsed() {
        val songs = SoundCloud.read("""{"collection":[
            ${song("Good", listOf(sound("mp3_0_0"), sound("mp3_0_0", "progressive"), sound("aac_96k"), sound("aac_160k"), sound("abr_sq")))},
            ${song("Preview", listOf(sound("mp3_0_0", snipped = true)), "SNIP", 30_000, 295_000)},
            ${song("Short", listOf(sound("aac_160k")), "MONETIZE", 30_000, 295_000)},
            ${song("Protected", listOf(sound("aac_160k", "ctr-encrypted-hls"), sound("aac_160k", "cbc-encrypted-hls")))},
            ${song("Old", listOf(sound("mp3_0_1")))},
            {"kind":"user","permalink_url":"https://soundcloud.com/someone"}]}""")
        assertEquals(listOf("Good", "Old"), songs.map { it.title })
        val good = songs[0]
        assertEquals(listOf(160, 96, 128), good.sounds.map { it.kbps })
        assertFalse(good.sound().mp3)
        assertEquals("space saver", 96, good.sound(135).let { if (it.mp3) -1 else it.kbps })
        assertTrue(songs[1].sound().mp3)
        good.track().let {
            assertEquals("https://soundcloud.com/someone/good", it.url)
            assertEquals("Singer", it.artist)
            assertEquals(200, it.durationSec)
            assertEquals("SoundCloud", it.site)
        }
        assertThrows(IOException::class.java) { SoundCloud.read("<html>") }
    }

    @Test fun knowsItsPages() {
        for (yes in listOf("https://soundcloud.com/a-b/c_d", "https://m.soundcloud.com/a/b?si=1", "https://www.soundcloud.com/a/b/")) assertTrue(yes, SoundCloud.owns(yes))
        for (no in listOf("https://soundcloud.com/a", "https://soundcloud.com/a/sets/b", "https://soundcloud.com/a/sets", "https://soundcloud.com/search/sounds", "https://evil.example/soundcloud.com/a/b", "http://soundcloud.com/a/b"))
            assertFalse(no, SoundCloud.owns(no))
        assertEquals("0123456789abcdefghijklmnopqrstuv", SoundCloud.visitorIn("""x,client_id:"0123456789abcdefghijklmnopqrstuv",env"""))
        assertNull(SoundCloud.visitorIn("""client_id:"short""""))
    }

    @Test fun readsAListOfParts() {
        val from = "https://a.example/x/playlist.m3u8?sig=1".toHttpUrl()
        val list = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4?a=1\"\n#EXTINF:10,\nhttps://b.example/0.m4s?s\n#EXTINF:3,\n1.m4s\n#EXT-X-ENDLIST\n"
        assertEquals(listOf("https://a.example/x/init.mp4?a=1", "https://b.example/0.m4s?s", "https://a.example/x/1.m4s"), SoundCloud.parts(list, from).map { it.toString() })
        assertThrows(IOException::class.java) { SoundCloud.parts("<html>", from) }
        assertThrows("protected", IOException::class.java) { SoundCloud.parts("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\"\n0.m4s", from) }
        assertThrows("not encrypted on the way", IOException::class.java) { SoundCloud.parts("#EXTM3U\nhttp://b.example/0.m4s", from) }
        assertTrue(SoundCloud.isList(from.toString()))
        assertFalse(SoundCloud.isList("https://a.example/x.m4s"))
    }

    /** Anyone can put up anything there under any name. */
    @Test fun theThirdSourceIsOnlyBelievedForTheSameLength() {
        fun c(title: String, seconds: Int, by: String = "someone") = SecondSource.Candidate(title, by, seconds, "$title $seconds")
        fun pick(vararg rows: SecondSource.Candidate, seconds: Int? = 212) = SecondSource.pick(rows.toList(), "王铮亮 - 不凡", "", seconds, exact = true)
        assertEquals("不凡 - 王铮亮 212", pick(c("不凡 - 王铮亮", 230), c("不凡 - 王铮亮", 212)))
        assertNull(pick(c("不凡 - 王铮亮", 220)))
        assertNull("another singer", pick(c("不凡", 212)))
        assertNull("another version", pick(c("不凡 - 王铮亮 (Nightcore)", 212)))
        assertNull("nothing to compare", pick(c("不凡 - 王铮亮", 212), seconds = null))
        fun day(vararg rows: SecondSource.Candidate) = SecondSource.pick(rows.toList(), "IU (아이유) - 'Good Day' Lyrics", "someone", 240, exact = true)
        assertNull("played by another", day(c("IU - Good Day (Sungha Jung)", 240)))
        assertNull(SecondSource.pick(listOf(c("IU (아이유) - 좋은 날 (Good Day) Sungha Jung", 240)), "IU (아이유) - 'Good Day (좋은 날)' Lyrics", "someone", 240, exact = true))
        assertEquals("Good Day - IU 241", day(c("IU - Good Day (Sungha Jung)", 240), c("Good Day - IU", 241)))
        assertNull(day(c("IU - Good Day (reverb)", 240)))
        assertEquals("translated names", "Lưu Vũ Ninh 刘宇宁 - 天问 Ask Heaven 221", SecondSource.pick(listOf(c("Lưu Vũ Ninh 刘宇宁 - 天问 Ask Heaven", 221)), "刘宇宁《天问》", "", 221, exact = true))
        val film = { rows: List<SecondSource.Candidate> -> SecondSource.pick(rows, "ILLIT (아일릿) 'Magnetic' Official MV", "HYBE LABELS", 200, exact = true) }
        assertNull("a film is longer than its song, which only the singer's own page settles", film(listOf(c("ILLIT Magnetic", 160))))
        assertEquals("Magnetic ILLIT 160", film(listOf(c("Magnetic ILLIT", 160, "ILLIT"))))
    }

    /** YouTube puts "- Topic" behind a singer's name where it lists the songs of an album by itself. */
    @Test fun theNameOfATopicChannelIsTheSingers() {
        assertEquals("zidong wang 甲乙丙丁", SecondSource.searches(songNames("甲乙丙丁", "Zidong Wang - Topic"), "甲乙丙丁").first().lowercase())
        assertEquals("周杰伦 晴天", SecondSource.searches(songNames("晴天", "周杰伦 - Topic"), "晴天").first())
    }

    @Test fun aSingerWithTwoNamesIsKnownByEither() {
        fun c(title: String, seconds: Int, by: String = "someone") = SecondSource.Candidate(title, by, seconds, title)
        val title = "陳奕迅 Eason Chan《十年(國) [OT : 明年今日]》[Official MV]"
        assertEquals("陳奕迅 十年", SecondSource.searches(songNames(title, "x"), title).first())
        assertEquals("在录音棚听陈奕迅《十年》【Hi-res】", SecondSource.pick(listOf(c("在录音棚听陈奕迅《十年》【Hi-res】", 206), c("十年 - 韩红", 205)), title, "英皇娛樂 eeg music", 205))
        assertEquals("Ten Years 十年 Eason Chan", SecondSource.pick(listOf(c("Ten Years 十年 Eason Chan", 206)), title, "英皇娛樂 eeg music", 205))
        assertEquals("《仙逆》毛亮-逆心", SecondSource.pick(listOf(c("《仙逆》毛亮-逆心", 256)), "仙逆Renegade immortal BGM 毛亮&丁雪兒 《逆心》 EP119片尾古箏", "EN Someday Animation", 256))
    }

    @Test fun theThirdSourceComesAfterTheSecond() {
        val searcher = SecondSource.searcher; val spare = SecondSource.spare
        val third = "https://soundcloud.com/a/b"
        fun find(id: String, film: Boolean = false) = SecondSource.find("https://www.youtube.com/watch?v=$id", "Singer - Song", "", 200, slowly = false, film = film)
        try {
            SecondSource.spare = { listOf(SecondSource.Candidate("Singer - Song", "", 200, third)) }
            SecondSource.searcher = { listOf(SecondSource.Candidate("Singer - Song", "", 200, "https://www.bilibili.com/video/BV1")) }
            assertEquals("https://www.bilibili.com/video/BV1", find("thirdtest01"))
            SecondSource.searcher = { emptyList() }
            assertEquals(third, find("thirdtest02"))
            assertNull("there are no pictures", find("thirdtest02", film = true))
            SecondSource.searcher = { throw IOException("down") }
            assertEquals("also when the second one is down", third, find("thirdtest03"))
            SecondSource.spare = { throw IOException("down too") }
            assertThrows(IOException::class.java) { find("thirdtest04") }
        } finally {
            SecondSource.searcher = searcher; SecondSource.spare = spare
        }
    }

    @Test fun aRefusalBelongsToOneNetwork() {
        assertNotNull(App.instance)   // sets the finder
        val finder = SecondSource.finder
        SecondSource.finder = null
        var moves = 0
        val before = SecondSource.onMoved
        try {
            SecondSource.onMoved = { moves++ }
            SecondSource.moved("home")
            SecondSource.welcome()
            assertTrue(SecondSource.refused(IOException("Sign in to confirm you're not a bot")))
            assertTrue(SecondSource.refusing())
            assertThrows("not asked again at once", IOException::class.java) { SecondSource.rest("https://www.youtube.com/watch?v=abcdefghijk") }
            SecondSource.rest("https://www.bilibili.com/video/BV1imnd6gEHz")
            assertFalse("nor soon", SecondSource.timeToTry())
            moves = 0
            SecondSource.moved("mobile")
            assertFalse(SecondSource.refusing())
            assertFalse(SecondSource.unsure())
            assertEquals(1, moves)
            SecondSource.rest("https://www.youtube.com/watch?v=abcdefghijk")
            SecondSource.moved("home")
            assertTrue("still known", SecondSource.refusing())
            assertEquals("nothing to gain here", 1, moves)
            assertTrue("but worth a question after coming back", SecondSource.timeToTry())
            SecondSource.welcome()
            assertFalse(SecondSource.refusing())
        } finally {
            SecondSource.welcome()
            SecondSource.onMoved = before
            SecondSource.finder = finder
        }
    }

    @Test fun longDownloadsSlowDown() {
        var now = 1_000_000_000L
        val pace = Pace { now }
        assertEquals(0L, pace.turn())
        assertEquals(3_000L, pace.turn())
        now += 60_000
        assertEquals("after a break the next one goes at once", 0L, pace.turn())
        repeat(300) { now += pace.turn() }
        val began = now
        repeat(100) { now += pace.turn() }
        assertTrue("no more than some 300 an hour", (now - began) / 100 >= 12_000)
        now += 2 * 3_600_000
        pace.turn()
        assertEquals("forgotten after an hour", 3_000L, pace.turn())
    }

    @Test fun allSitesAreAskedAtOnce() {
        val before = Sources.sites
        fun t(site: String, n: Int) = Track("Singer Song $n", site, 200, "https://$site.example/$n")
        fun results(refused: Boolean = false) = runBlocking { Sources.everywhere("Singer Song", refused).toList() }
        try {
            Sources.sites = listOf({ (1..4).map { t("y", it) } }, { (1..12).map { t("b", it) } + Track("Singer Song film", "b", 7_200, "https://b.example/f") }, { Thread.sleep(1_500); listOf(t("s", 1)) })
            val both = results()
            assertEquals(2, both.size)
            assertEquals(listOf("y", "y", "b", "y", "y", "b"), both[0].tracks.take(6).map { it.artist })
            assertEquals("more of what can be heard now", listOf("y", "b", "b", "y"), results(refused = true)[0].tracks.take(4).map { it.artist })
            assertEquals("a few of the others are enough", 8, both[0].tracks.count { it.artist == "b" })
            assertEquals("what comes late goes to the end", both[0].tracks + both[1].tracks.last(), both[1].tracks)
            assertEquals("s", both[1].tracks.last().artist)
            Sources.sites = listOf({ emptyList() }, { listOf(t("b", 1), Track("Something else", "b", 200, "https://b.example/2")) }, { emptyList() })
            assertEquals("a site's own search is not strict", listOf("Singer Song 1"), results().single().tracks.map { it.title })
            Sources.sites = listOf({ throw IOException("no") }, { listOf(t("b", 1)) }, { throw IOException("no") })
            assertEquals(1, results().single().tracks.size)
            Sources.sites = listOf({ throw IOException("no network") }, { throw IOException("x") }, { throw IOException("y") })
            assertEquals("no network", assertThrows(IOException::class.java) { results() }.message)
            Sources.sites = List(3) { { emptyList() } }
            assertTrue(results().single().tracks.isEmpty())
        } finally {
            Sources.sites = before
        }
    }

    /** Songs that YouTube's search shows, looked up on the other two sites. Prints how many of them each has. */
    @Test fun onlineHowMuchTheThirdSourceAdds() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        val words = listOf("张震岳 甲乙丙丁", "李佳薇 甲乙丙丁", "周杰伦 晴天", "林俊杰 江南", "刘宇宁 天问", "王铮亮 不凡 凡人修仙传", "仙逆 逆心", "陈奕迅 十年", "邓紫棋 光年之外", "ILLIT Magnetic", "IU Good Day", "Adele Hello",
            "Daft Punk Get Lucky", "米津玄師 Lemon", "毛不易 消愁", "aespa Supernova", "NewJeans Ditto", "YOASOBI アイドル", "剑来 主题曲", "牧神记 主题曲", "张碧晨 年轮", "周深 大鱼", "Ed Sheeran Perfect", "LE SSERAFIM Antifragile")
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val spare = SecondSource.spare; val searcher = SecondSource.searcher
        val rows = words.map { w -> pool.submit<List<Any?>> {
            val t = Sources.sites[0](w).first { (it.durationSec ?: 0) in 90..500 }
            val b = SecondSource.searches(songNames(t.title, t.artist), t.title).firstNotNullOfOrNull { q -> SecondSource.pick(runCatching { searcher(q) }.getOrDefault(emptyList()), t.title, t.artist, t.durationSec) }
            val s = SecondSource.searches(songNames(t.title, t.artist), t.title).firstNotNullOfOrNull { q -> SecondSource.pick(spare(q), t.title, t.artist, t.durationSec, exact = true) }
            if (b == null) SecondSource.searches(songNames(t.title, t.artist), t.title).forEach { q -> println("ONLINE-B $q ${songNames(t.title, t.artist)} ${t.durationSec}\n" + runCatching { searcher(q) }.getOrElse { listOf(SecondSource.Candidate("$it", "", 0, "")) }.take(8).joinToString("\n") { "ONLINE-B     ${it.seconds} ${it.title} | ${it.uploader} ${versionHint(it.title)}" }) }
            listOf(w, "${t.title} | ${t.artist} ${t.durationSec}", b, s)
        } }.map { it.get() }
        pool.shutdown()
        rows.forEach { println("ONLINE ${it[0]} :: ${it[1]} :: B ${it[2]} :: S ${it[3]}") }
        println("ONLINE Bilibili ${rows.count { it[2] != null }}, SoundCloud ${rows.count { it[3] != null }}, either ${rows.count { it[2] != null || it[3] != null }} of ${rows.size}")
    }

    @Test fun onlineAllSites() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        for (w in listOf("陈奕迅 十年", "ILLIT Magnetic", "凡人修仙传 不凡")) for (round in 1..2) runBlocking {
            val began = System.nanoTime()
            Sources.everywhere(w).collect { r ->
                println("ONLINE $w: ${r.tracks.size} after ${(System.nanoTime() - began) / 1_000_000} ms ${r.tracks.groupingBy { it.site }.eachCount()}")
                if (round == 1) r.tracks.take(12).forEach { println("ONLINE-T ${it.site} ${it.durationSec} ${it.title.take(50)} | ${it.artist.take(20)}") }
            }
        }
    }

    /** One song from there, played for its length and saved as each kind of file. */
    @Test fun onlineASongFromSoundCloud() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        fun <T> timed(what: String, f: () -> T): T { val t = System.nanoTime(); return f().also { println("ONLINE $what ${(System.nanoTime() - t) / 1_000_000} ms") } }
        // By its own composer, under a Creative Commons licence (by-nc-sa).
        val page = "https://soundcloud.com/raphael-novarina/minimal-piano-no-103-quatrieme-lettre"
        timed("first search") { SoundCloud.search("raphael novarina minimal piano", 20) }
        timed("second search") { SoundCloud.search("raphael novarina violin", 20) }
        val address = timed("address") { StreamResolver.resolve(page) }
        assertTrue(SoundCloud.isList(address.url))
        assertTrue("good for more than an hour", address.expiresAt - System.currentTimeMillis() > 3_600_000)
        fun ffmpeg(vararg a: String) = Engine.ffmpeg(listOf("-v", "info", "-nostats", "-y") + a).redirectErrorStream(true).start().run { inputStream.bufferedReader().readText().also { assertEquals(it.takeLast(600), 0, waitFor()) } }
        fun seconds(text: String) = Regex("size=.*?time=(\\d+):(\\d+):([\\d.]+)").findAll(text).last().destructured.let { (h, m, s) -> h.toInt() * 3600 + m.toInt() * 60 + s.toDouble() }
        timed("decode the first ten seconds") { ffmpeg("-i", address.url, "-t", "10", "-f", "null", "-stats", "-") }
        timed("decode from the middle") { ffmpeg("-ss", "40", "-i", address.url, "-t", "5", "-f", "null", "-stats", "-") }
        val dir = File(App.instance.cacheDir, "sc").apply { deleteRecursively(); mkdirs() }
        for (kind in listOf(ORIGINAL, SMALL, "192")) {
            val file = timed("save $kind") { DirectDownload.song(page, kind, false, File(dir, kind).apply { mkdirs() }, { false }, { _, _ -> }) { Engine.ffmpeg(it).redirectErrorStream(true).start().run { inputStream.readBytes(); waitFor() == 0 } } }
            assertNotNull(file)
            val about = ffmpeg("-i", file!!.path, "-map", "0:a", "-f", "null", "-stats", "-")
            assertEquals("whole", 78.0, seconds(about), 1.5)
            println("ONLINE $kind ${file.length() / 1024} KB ${file.name} ${about.lines().filter { "Stream #0" in it || "title" in it || "artist" in it }.map { it.trim() }.distinct()}")
        }
        dir.deleteRecursively()
    }
}
