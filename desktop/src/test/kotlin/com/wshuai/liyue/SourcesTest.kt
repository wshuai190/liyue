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

    /** A router that was restarted, or the button: YouTube is asked once, and what had failed goes on by itself. */
    @Test fun aNewConnectionIsWorthOneQuestion() {
        assertNotNull(App.instance)
        val finder = SecondSource.finder; val ask = SecondSource.askYouTube; val before = SecondSource.onMoved
        fun settled() { val end = System.currentTimeMillis() + 5_000; while (SecondSource.checking.value && System.currentTimeMillis() < end) Thread.sleep(5) }
        val asked = java.util.concurrent.atomic.AtomicInteger(); val again = java.util.concurrent.atomic.AtomicInteger()
        try {
            SecondSource.finder = null; SecondSource.moved("router"); SecondSource.welcome()
            SecondSource.onMoved = { again.incrementAndGet() }
            SecondSource.askYouTube = { asked.incrementAndGet(); SecondSource.refused(IOException("Sign in to confirm you're not a bot")) }
            SecondSource.reconnected(); settled()
            assertEquals("nothing to find out while it works", 0, asked.get())
            SecondSource.refused(IOException("Sign in to confirm you're not a bot"))
            assertTrue(SecondSource.blocked.value)
            SecondSource.reconnected(); settled()
            assertEquals(1, asked.get()); assertTrue(SecondSource.blocked.value)
            SecondSource.reconnected(); settled()
            assertEquals("a shaky connection does not ask each time", 1, asked.get())
            SecondSource.askYouTube = { asked.incrementAndGet(); throw IOException("timed out") }
            var still: Boolean? = null
            SecondSource.check { still = it }; settled(); Thread.sleep(50)
            assertEquals("no answer changes nothing", true, still); assertEquals(0, again.get())
            SecondSource.askYouTube = { asked.incrementAndGet(); SecondSource.welcome() }
            SecondSource.check { still = it }; settled(); Thread.sleep(50)
            assertEquals(3, asked.get()); assertEquals(false, still); assertFalse(SecondSource.blocked.value)
            assertEquals("the failed downloads go on", 1, again.get())
        } finally {
            SecondSource.onMoved = {}; SecondSource.askYouTube = ask; SecondSource.welcome(); SecondSource.onMoved = before; SecondSource.finder = finder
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

/** The music services' lists: names only, except with `-Ponline`. */
class CataloguesTest {
    @Test fun knowsTheirSongPages() {
        for (yes in listOf("https://music.163.com/song?id=186016", "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV", "https://www.kugou.com/song/#hash=33CF606474990BF9EE93CAA41157C912", "https://www.kuwo.cn/play_detail/228908",
            "https://music.migu.cn/v3/music/song/69088700034", "https://music.douyin.com/qishui/share/track?track_id=7079108541549643812", "https://music.apple.com/us/album/get-lucky/617154241?i=617154366", "https://www.deezer.com/track/3135556", "https://open.spotify.com/track/2Foc5Q5nqNiosCNqttzHof"))
            assertTrue(yes, isNamed(yes))
        for (no in listOf("https://www.youtube.com/watch?v=abcdefghijk", "https://music.163.com/playlist?id=1", "https://evil.example/music.163.com/song?id=1", "https://www.bilibili.com/video/BV1imnd6gEHz", "https://music.apple.com/us/album/x/1")) assertFalse(no, isNamed(no))
        assertEquals(tr("QQ 音乐", "QQ Music"), Track("x", url = "https://y.qq.com/n/ryqq/songDetail/abcde").site)
        assertEquals(tr("酷狗音乐", "Kugou"), Track("x", url = "https://www.kugou.com/song/#hash=33CF606474990BF9EE93CAA41157C912").site)
        assertNull("other links are left alone", Catalogues.listed("https://example.org/playlist?id=5"))
    }

    @Test fun onlyWholeSongsOfNetEaseAreSearchResults() {
        fun song(id: Int, may: Int, state: Int) = """{"id":$id,"name":"Song $id","dt":200000,"ar":[{"name":"A"},{"name":"B"}],"al":{"name":"Album","picUrl":"http://p1.music.126.net/x/1.jpg"},"privilege":{"pl":$may,"st":$state}}"""
        val found = NetEase.found(org.json.JSONObject("""{"result":{"songs":[${song(1, 320000, 0)},${song(2, 0, 0)},${song(3, 128000, -200)}]}}"""))
        found.single().let {
            assertEquals("https://music.163.com/song?id=1", it.url)
            assertEquals("A, B - Song 1", it.fileName)
            assertEquals("https://p1.music.126.net/x/1.jpg?param=300y300", it.thumbnail)
            assertEquals(CleanTags("Song 1", "A, B", "Album", null), tagsFor(it))
        }
    }

    /** One song as each service writes it. */
    @Test fun readsEveryServicesSongs() {
        fun o(json: String) = org.json.JSONObject(json)
        fun same(t: Track?, title: String, artist: String, seconds: Int?, page: String, picture: String?) {
            assertEquals(listOf(title, artist, seconds, page, picture), t!!.let { listOf(it.title, it.artist, it.durationSec, it.url, it.thumbnail) })
            assertTrue(page, isNamed(page)); assertEquals(Source.NAMED, t.source)
        }
        val hash = "33CF606474990BF9EE93CAA41157C912"
        same(Catalogues.kugou(o("""{"name":"程响、别人 - 可能 - Live","timelen":"217000","hash":"${hash.lowercase()}","cover":"http://imge.kugou.com/a/{size}/b.jpg"}""")), "可能 - Live", "程响, 别人", 217, "https://www.kugou.com/song/#hash=$hash", "https://imge.kugou.com/a/240/b.jpg")
        same(Catalogues.kugou(o("""{"FileName":"张太保 - 借漫天的雪","timeLen":237.5,"Hash":"$hash"}""")), "借漫天的雪", "张太保", 237, "https://www.kugou.com/song/#hash=$hash", null)
        same(Catalogues.kuwo(o("""{"id":"228908","name":"晴天&nbsp;(Live)","artist":"周杰伦&别人","duration":"49","song_duration":"269","album":"叶惠美"}""")), "晴天 (Live)", "周杰伦, 别人", 269, "https://www.kuwo.cn/play_detail/228908", null)
        same(Catalogues.migu(o("""{"copyrightId":"69088700034","songName":"同桌的你","singer":"刘若英|别人","length":"00:03:39","albumImgs":[{"img":"https://d.musicapp.migu.cn/a.webp"}]}""")), "同桌的你", "刘若英, 别人", 219, "https://music.migu.cn/v3/music/song/69088700034", "https://d.musicapp.migu.cn/a.webp")
        same(Catalogues.qishui(o("""{"id":"70791","name":"小半","duration":297000,"artists":[{"name":"陈粒"}],"album":{"name":"x","url_cover":{"uri":"tos/a","urls":["https://p3-luna.douyinpic.com/img/"]}}}""")), "小半", "陈粒", 297, "https://music.douyin.com/qishui/share/track?track_id=70791", "https://p3-luna.douyinpic.com/img/tos/a~c5_300x300.jpg")
        same(Catalogues.apple(o("""{"title":"Carefree","artistName":"Kevin MacLeod","duration":206000,"contentDescriptor":{"url":"https://music.apple.com/us/album/carefree/1?i=2"}}"""), "https://is1-ssl.mzstatic.com/x/300x300bb.jpg"), "Carefree", "Kevin MacLeod", 206, "https://music.apple.com/us/album/carefree/1?i=2", "https://is1-ssl.mzstatic.com/x/300x300bb.jpg")
        same(Catalogues.deezer(o("""{"id":3135556,"title":"One","duration":226,"artist":{"name":"Two"},"album":{"title":"Three","cover_medium":"https://cdn-images.dzcdn.net/c.jpg"}}"""), null), "One", "Two", 226, "https://www.deezer.com/track/3135556", "https://cdn-images.dzcdn.net/c.jpg")
        same(Catalogues.kkbox(o("""{"song_name":"甲乙丙丁Strangers - 你我怎麼兩清","artist_name":"李佳薇 (Jess Lee)","song_url":"https://www.kkbox.com/tw/tc/song/GptIJ2y--IKc1ewMvC","cover_image":{"normal":"https://i.kfs.io/a.jpg"}}""")), "甲乙丙丁Strangers - 你我怎麼兩清", "李佳薇 (Jess Lee)", null, "https://www.kkbox.com/tw/tc/song/GptIJ2y--IKc1ewMvC", "https://i.kfs.io/a.jpg")
        same(Catalogues.melon("""<tr class="lst50" data-song-no="602290711"><img src="https://cdnimg.melon.co.kr/a_500.jpg?x/melon/resize/120"/><div class="ellipsis rank01"><span><a href="x" title="재생">Rock &amp; Roll</a></span></div><div class="ellipsis rank02"><a href="y">머무르</a><span style="display:none"><a href="y">머무르</a></span></div><div class="ellipsis rank03"><a href="z">Album</a></div></tr>""").single(), "Rock & Roll", "머무르", null, "https://www.melon.com/song/detail.htm?songId=602290711", "https://cdnimg.melon.co.kr/a_500.jpg")
        same(Catalogues.tidal("""<h1 class="media-album" title="Album: Discovery"><a href="https://tidal.com/artist/8847" target="_blank">Daft Punk</a></h1><img src="https://resources.tidal.com/images/7d3b9810/5634/80x80.jpg"><list-item tabindex="1" product-id="1550546" product-type="track" > <span slot="index">1</span> <span slot="title">One More Time</span> <span slot="artist"></span> <time slot="duration">5:20</time> </list-item><list-item product-id="2" product-type="track" ><span slot="title">Duet</span> <span slot="artist"><a href="https://tidal.com/artist/1">KAROL G</a><a href="https://tidal.com/artist/2">Judeline</a></span> <time slot="duration">1:00</time> </list-item>""").also { assertEquals("KAROL G, Judeline", it[1].artist) }.first(), "One More Time", "Daft Punk", 320, "https://tidal.com/track/1550546", "https://resources.tidal.com/images/7d3b9810/5634/320x320.jpg")
        for (broken in listOf("{}", """{"name":"x","hash":"short"}""")) assertNull(Catalogues.kugou(o(broken)))
        assertEquals(5, Catalogues.inside("<script>window.\$output = {\"a\":{\"b\":5}};</script>", "window.\$output")!!.getJSONObject("a").getInt("b"))
        assertNull(Catalogues.inside("<html>", "window.\$output"))
    }

    /** A song that is only named is looked for on YouTube first, and elsewhere while that refuses. */
    @Test fun namedSongsAreFoundWhereTheyPlay() {
        assertNotNull(App.instance)
        val finder = SecondSource.finder; val searcher = SecondSource.searcher; val spare = SecondSource.spare; val tube = SecondSource.onYouTube
        fun c(title: String, by: String, seconds: Int, page: String) = SecondSource.Candidate(title, by, seconds, page)
        fun place(n: Int, title: String = "光年之外 - 电影《太空旅客》主题曲", singer: String = "G.E.M.邓紫棋, 别人", film: Boolean = false) = SecondSource.place("https://y.qq.com/n/ryqq/songDetail/test$n", title, singer, 235, film)
        val asked = mutableListOf<String>()
        try {
            SecondSource.finder = null; SecondSource.welcome(); SecondSource.spare = { emptyList() }
            SecondSource.onYouTube = { asked += it; listOf(c("G.E.M.【光年之外】cover", "x", 236, "https://www.youtube.com/watch?v=coverversion"), c("G.E.M.【光年之外 LIGHT YEARS AWAY】MV 鄧紫棋", "GEM", 236, "https://www.youtube.com/watch?v=therightone")) }
            SecondSource.searcher = { asked += it; listOf(c("邓紫棋《光年之外》无损", "x", 235, "https://www.bilibili.com/video/BV1")) }
            assertEquals("https://www.youtube.com/watch?v=therightone", place(1))
            assertEquals("G.E.M.邓紫棋 光年之外 - 电影《太空旅客》主题曲", asked.single())
            assertTrue(SecondSource.refused(IOException("Sign in to confirm you're not a bot")))
            assertEquals("the known place is of no use now", "https://www.bilibili.com/video/BV1", place(1))
            assertEquals("https://www.bilibili.com/video/BV1", place(2))
            SecondSource.searcher = { emptyList() }
            assertTrue("tried again on another network", SecondSource.refused(assertThrows(IOException::class.java) { place(3) }))
            SecondSource.welcome(); SecondSource.onYouTube = { emptyList() }
            assertFalse("the song is simply not there", SecondSource.refused(assertThrows(IOException::class.java) { place(4) }))
        } finally {
            SecondSource.welcome(); SecondSource.finder = finder; SecondSource.searcher = searcher; SecondSource.spare = spare; SecondSource.onYouTube = tube
        }
    }

    @Test fun onlineListsOfEveryService() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        val links = listOf("https://music.163.com/#/playlist?id=3778678", "https://music.163.com/album?id=32311", "分享单曲 https://music.163.com/song?id=30352891&userid=1 (来自@网易云音乐)", "https://y.qq.com/n/ryqq/playlist/7256912512", "https://y.qq.com/n/ryqq/toplist/26",
            "https://y.qq.com/n/ryqq/albumDetail/000MkMni19ClKG", "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV", "https://i2.y.qq.com/n3/other/pages/details/playlist.html?id=9475333126", "https://t1.kugou.com/311Fhf2G1V2", "https://www.kugou.com/songlist/gcid_3z15kquw3z15z03e/", "https://www.kugou.com/yy/rank/home/1-8888.html",
            "https://www.kugou.com/song/#hash=33CF606474990BF9EE93CAA41157C912", "https://www.kuwo.cn/playlist_detail/1082685104", "https://www.kuwo.cn/rankList/16", "https://www.kuwo.cn/play_detail/228908", "https://music.migu.cn/v3/music/playlist/159248239",
            "https://qishui.douyin.com/s/ixhJKBKw/", "https://music.douyin.com/qishui/share/playlist?playlist_id=7096700219496368135", "https://music.douyin.com/qishui/share/track?track_id=7079108541549643812", "https://music.apple.com/tw/playlist/top-100-taiwan/pl.741ff34016704547853b953ec5181d83",
            "https://music.apple.com/us/album/random-access-memories/617154241", "https://music.apple.com/us/album/get-lucky/617154241?i=617154366", "https://www.deezer.com/playlist/3155776842", "https://www.deezer.com/en/album/302127", "https://www.deezer.com/track/3135556", "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa", "https://open.spotify.com/intl-zh/artist/2elBjNSdBE2Y3f0j1mjrql", "https://open.spotify.com/playlist/37i9dQZF1DX4UtSsGT1Sbe",
            "https://tidal.com/browse/playlist/36ea71a8-445e-41a4-82ab-6628c581535d", "https://tidal.com/browse/album/1550545", "https://tidal.com/browse/track/1550546", "https://kma.kkbox.com/charts/daily/song?lang=tc&terr=tw&cate=297", "https://www.melon.com/chart/index.htm",
            "https://www.youtube.com/playlist?list=PL4fGSI1pDJn6jXS_Tv_N9B8Z0HTRVJE0m", "https://music.youtube.com/playlist?list=PL4fGSI1pDJn6jXS_Tv_N9B8Z0HTRVJE0m")
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        links.map { l -> l to pool.submit<String> {
            val began = System.nanoTime()
            runCatching { Sources.resolve(l) }.fold({ r ->
                val t = r.tracks.first()
                "${if (r.tracks.all { isNamed(it.url.orEmpty()) }) "ok " else "NOT NAMED "}${r.tracks.size} in ${(System.nanoTime() - began) / 1_000_000} ms | ${r.title} | ${t.title} / ${t.artist} ${t.durationSec} ${t.album} ${t.thumbnail?.take(50)} ${t.url?.take(70)}"
            }, { "FAILED $it" })
        } }.forEach { (l, f) -> println("ONLINE ${l.take(66)} -> ${f.get()}") }
        pool.shutdown()
    }

    @Test fun onlineNamedSongsPlay() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        val songs = listOf("https://music.163.com/playlist?id=3778678", "https://y.qq.com/n/ryqq/toplist/26", "https://kma.kkbox.com/charts/daily/song?lang=tc&terr=tw&cate=297", "https://www.melon.com/chart/index.htm", "https://open.spotify.com/playlist/37i9dQZEVXbMDoHDwVN2tF",
            "https://tidal.com/browse/playlist/36ea71a8-445e-41a4-82ab-6628c581535d").flatMap { Sources.resolve(it).tracks.take(10) }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val found = songs.map { t -> pool.submit<String?> { SecondSource.note(t); runCatching { if (NetEase.sound(t.url!!) != null) "NetEase" else SecondSource.place(t.url!!) }.getOrNull() } }.map { it.get() }
        songs.zip(found).forEach { (t, p) -> println("ONLINE ${t.artist} - ${t.title} ${t.durationSec} -> $p") }
        println("ONLINE found ${found.count { it != null }} of ${found.size}: ${found.filterNotNull().groupingBy { if (it == "NetEase") it else Track("", url = it).site }.eachCount()}")
        pool.shutdown()
    }

    /** A song that NetEase plays for everybody, by Chris Zabriskie under a Creative Commons licence (CC BY). */
    @Test fun onlineASongFromNetEase() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        val track = Sources.resolve("https://music.163.com/song?id=29404696").tracks.single()
        println("ONLINE $track")
        val address = StreamResolver.resolveAnywhere(track.url!!)
        fun ffmpeg(vararg a: String) = Engine.ffmpeg(listOf("-v", "info", "-nostats", "-y") + a).redirectErrorStream(true).start().run { inputStream.bufferedReader().readText().also { assertEquals(it.takeLast(600), 0, waitFor()) } }
        ffmpeg("-ss", "60", "-i", address.url, "-map", "0:a", "-t", "5", "-f", "null", "-")
        for (kind in listOf(ORIGINAL, SMALL, "128")) {
            val saved = Downloader.download(App.instance, track, kind, "NetEase test $kind", 77L) { _, _ -> }
            val file = File(java.net.URI(saved.uri.toString()))
            val about = ffmpeg("-i", file.path, "-map", "0:a", "-f", "null", "-").lines()
            println("ONLINE $kind ${file.name} ${file.length() / 1024} KB ${about.filter { "Stream #0" in it && "->" !in it || "Duration" in it || Regex("^ +(title|artist|album|comment) ").containsMatchIn(it) }.map { it.trim() }.distinct()}")
            file.parentFile.deleteRecursively()
        }
    }
}
