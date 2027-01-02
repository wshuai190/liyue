package com.wshuai.liyue

import com.wshuai.liyue.media.NowPlaying
import com.wshuai.liyue.media.needsUpdate
import com.wshuai.liyue.player.EqualizerFilter
import com.wshuai.liyue.player.PlayQueue
import com.wshuai.liyue.player.Sound
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

/** The parts that only the desktop app has. */
class DesktopTest {
    private fun songs(n: Int) = (1..n).map { PlayQueue.Item("$it", "song $it", "") }
    private fun PlayQueue.ids() = order.joinToString("") { it.mediaId }

    @Test fun queueKeepsThePlayingSongWhenItChanges() {
        val q = PlayQueue()
        val s = songs(5)
        q.set(s, 2, false)
        assertEquals("12345", q.ids())
        q.add(listOf(PlayQueue.Item("n", "", "")), next = true)
        assertEquals("123n45", q.ids())
        assertFalse(q.remove(s[2]))
        assertTrue(q.remove(s[0]))
        q.move(s[4], -1)
        assertEquals("2354n".length, q.ids().length)
        assertEquals("23n54", q.ids())
        assertEquals("3", q.current?.mediaId)
        assertEquals(1, q.position)
    }

    @Test fun shuffleStartsWithThePlayingSongAndCanBeUndone() {
        val q = PlayQueue()
        val s = songs(30)
        q.set(s, 7, true)
        assertEquals("8", q.order.first().mediaId)
        assertEquals(s.toSet(), q.order.toSet())
        q.setShuffle(false)
        assertEquals(s, q.order)
        assertEquals(7, q.position)
    }

    @Test fun neighboursEndOrWrap() {
        val q = PlayQueue()
        assertNull(q.neighbour(1, true))
        q.set(songs(3), 2, false)
        assertNull(q.neighbour(1, false))
        assertEquals("1", q.neighbour(1, true)?.mediaId)
        assertEquals("2", q.neighbour(-1, false)?.mediaId)
    }

    private fun tone(hz: Int, peak: Int = 8000) = ByteArray(44_100 * 4).also { pcm ->
        for (i in 0 until 44_100) {
            val v = (sin(2 * PI * hz * i / 44_100) * peak).toInt()
            for (c in 0..1) { pcm[i * 4 + c * 2] = v.toByte(); pcm[i * 4 + c * 2 + 1] = (v shr 8).toByte() }
        }
    }
    // The second half, after the filters have settled.
    private fun loudness(pcm: ByteArray) = (88_200 until pcm.size step 2).maxOf { abs((pcm[it].toInt() and 0xff) or (pcm[it + 1].toInt() shl 8)) }

    @Test fun equalizerChangesOnlyItsBand() {
        val cut = List(10) { if (it == 5) -12f else 0f }   // 1 kHz
        val at1k = tone(1000).also { EqualizerFilter().process(it, it.size, cut, 1f) }
        val at8k = tone(8000).also { EqualizerFilter().process(it, it.size, cut, 1f) }
        assertEquals(8000 * 0.251, loudness(at1k).toDouble(), 150.0)
        assertTrue(loudness(at8k) > 7700)
    }

    @Test fun boostNeverClipsAndVolumeScales() {
        val loud = tone(1000, 32_000).also { EqualizerFilter().process(it, it.size, List(10) { i -> if (i == 5) 12f else 0f }, 1f) }
        assertTrue(loudness(loud) <= 32_100)
        assertEquals(4000.0, loudness(tone(500).also { EqualizerFilter().process(it, it.size, List(10) { 0f }, 0.5f) }).toDouble(), 20.0)
    }

    @Test fun neighbouringBoostsDoNotClipEither() {
        val bass = listOf(12f, 12f, 12f, 12f, 0f, 0f, 0f, 0f, 0f, 0f)
        for (hz in listOf(45, 62, 90, 125, 180)) {
            val loud = tone(hz, 32_000).also { EqualizerFilter().process(it, it.size, bass, 1f) }
            assertTrue("$hz Hz: ${loudness(loud)}", loudness(loud) <= 32_500)
        }
    }

    @Test fun readsLengthFromFfmpeg() {
        assertEquals(269_850L, Sound.parseDuration("  Duration: 00:04:29.85, start: 0.000000, bitrate: 129 kb/s"))
        assertNull(Sound.parseDuration("  Duration: N/A, start: 0"))
    }

    @Test fun videoChoices() {
        assertEquals(720, videoHeight("mp4-720"))
        assertNull(videoHeight("192"))
        assertTrue(videoFormat(720).startsWith("bv*[vcodec^=avc1][height<=720]+ba[ext=m4a]/"))
        assertEquals(1280 to 720, com.wshuai.liyue.ui.fitVideo(1920, 1080))
        assertEquals(640 to 360, com.wshuai.liyue.ui.fitVideo(640, 360))
        assertEquals(606 to 1080, com.wshuai.liyue.ui.fitVideo(1080, 1920))
    }

    @Test fun anUnusualTitleNeedsItsWordsAndTheSameLength() {
        val page = "https://www.bilibili.com/video/BV1"
        fun pick(title: String, seconds: Int, found: String, length: Int) = SecondSource.pick(listOf(SecondSource.Candidate(found, "someone", length, page)), title, "Some Channel", seconds)
        val title = "Scheming Weasel Faster (Kevin Macleod) - Background Music (HD)"
        assertEquals(page, pick(title, 90, "Kevin MacLeod《Scheming Weasel (faster version)》", 90))
        assertNull("another length", pick(title, 90, "Kevin MacLeod《Scheming Weasel (faster version)》", 97))
        assertNull("another song", pick(title, 90, "Kevin MacLeod《Sneaky Snitch》", 90))
        assertNull("a cover version", pick(title, 90, "Kevin MacLeod Scheming Weasel faster 翻唱", 90))
    }

    @Test fun theLargestPictureThatFits() {
        fun row(w: Int, h: Int, codec: String) = """{"width":$w,"height":$h,"bandwidth":${w * h},"codecs":"$codec","baseUrl":"https://a.example/$codec-$h"}"""
        val json = """{"data":{"dash":{"video":[${row(1920, 1080, "avc1.64")},${row(852, 480, "avc1.64")},${row(852, 480, "hev1.1")},${row(480, 852, "av01.0")}]}}}"""
        assertEquals(listOf("https://a.example/avc1.64-1080"), SecondSource.parseVideo(json, 1080))
        assertEquals(listOf("https://a.example/avc1.64-480"), SecondSource.parseVideo(json, 720))
        assertEquals(emptyList<String>(), SecondSource.parseVideo(json, 360))
    }

    @Test fun theBestSoundComesFromARegularServer() {
        fun row(rate: Int, url: String, spare: String = "", codec: String = "mp4a.40.2") = """{"bandwidth":$rate,"codecs":"$codec","baseUrl":"$url","backupUrl":[$spare]}"""
        fun answer(vararg rows: String) = """{"code":0,"data":{"dash":{"audio":[${rows.joinToString(",")}]}}}"""
        val good = "https://upos-sz-mirror.bilivideo.com/b.m4s"
        val odd = "https://x.mcdn.bilivideo.cn:4483/b.m4s"
        val abroad = "https://upos-hz-mirrorakam.akamaized.net/b.m4s"
        assertEquals(listOf(good, abroad, odd), SecondSource.parseSounds(answer(row(67, "https://upos-sz-mirror.bilivideo.com/a.m4s"), row(255, odd, "\"$abroad\",\"$good\""), row(900, "https://a/c.m4s", codec = "fLaC"))))
        val three = answer(row(66_000, "https://a.example/66"), row(222_000, "https://a.example/222"), row(114_000, "https://a.example/114"))
        assertEquals(listOf("https://a.example/222"), SecondSource.parseSounds(three))
        assertEquals("the best up to a limit", listOf("https://a.example/114"), SecondSource.parseSounds(three, 135))
        assertEquals("or the smallest", listOf("https://a.example/66"), SecondSource.parseSounds(three, 50))
        assertEquals(emptyList<String>(), SecondSource.parseSounds("""{"code":-404,"message":"gone"}"""))
        assertEquals(emptyList<String>(), SecondSource.parseSounds(answer(row(1, "http://plain.example/a.m4s"))))
        assertEquals("other sites are left to yt-dlp", emptyList<String>(), SecondSource.sounds("https://www.youtube.com/watch?v=abcdefghijk"))
    }

    @Test fun namesInTitlesOfAnyLanguage() {
        fun names(title: String, artist: String = "") = songNames(title, artist)
        names("ILLIT (아일릿) '체포하겠어 (You’re Under Arrest)’ Official MV", "HYBE LABELS and ILLIT").let {
            assertEquals(listOf("ILLIT", "아일릿"), it.singers)
            assertEquals(listOf("체포하겠어", "You’re Under Arrest"), it.songs)
            assertEquals("ILLIT You’re Under Arrest", SecondSource.searches(it, "").first())
        }
        assertEquals(listOf("You’re Under Arrest"), names("ILLIT 'You’re Under Arrest' | PRESS START").songs)
        assertEquals(SongNames(listOf("Alan Walker"), listOf("Faded")), names("Alan Walker - Faded (Official Video)", "Alan Walker"))
        assertEquals(SongNames(listOf("YOASOBI"), listOf("アイドル")), names("YOASOBI「アイドル」 Official Music Video"))
        assertEquals(SongNames(listOf("米津玄師"), listOf("Lemon")), names("米津玄師 - Lemon"))
        assertEquals("晴天", names("周杰倫 Jay Chou【晴天 Sunny Day】-Official Music Video", "周杰倫 Jay Chou").songs.first())
        assertEquals(listOf("Despacito"), names("Luis Fonsi - Despacito ft. Daddy Yankee").songs)
        assertEquals(SongNames(listOf("Kevin Macleod", "Kevin MacLeod Archive"), listOf("Carefree")), names("Kevin Macleod: Carefree", "Kevin MacLeod Archive"))
        assertEquals(SongNames(listOf("Kevin MacLeod", "EricArchive"), listOf("Scheming Weasel")), names("Kevin MacLeod ~ Scheming Weasel (faster version)", "EricArchive").let { it.copy(songs = it.songs.take(1)) })
    }

    @Test fun secondSourceMustBeTheSameSong() {
        fun c(title: String, seconds: Int, id: String, by: String = "") = SecondSource.Candidate(title, by, seconds, id)
        val rows = listOf(c("周杰伦《晴天》翻唱 小明", 269, "cover"), c("周杰伦 - 稻香", 269, "other"), c("周杰伦《晴天》一小时循环", 3600, "loop"),
            c("周杰伦《晴天》演唱会现场", 270, "live"), c("周杰伦 - 晴天 完整版", 268, "right"), c("周杰伦《晴天》吉他教学", 270, "lesson"), c("别人 - 晴天", 270, "namesake"))
        assertEquals("right", SecondSource.pick(rows, "晴天 周杰伦 (歌词版)", "", 270))
        assertNull(SecondSource.pick(rows, "晴天 周杰伦", "", 120))
        assertNull("sheet music for drums is no song", SecondSource.pick(listOf(c("Pink Floyd Wish You Were Here 动态鼓谱", 346, "drums"), c("Pink Floyd - Wish You Were Here 架子鼓演奏", 334, "drums2")), "Pink Floyd - Wish You Were Here (Lyrics)", "", null))
        val korean = listOf(c("ILLIT - You're Under Arrest 翻跳", 190, "dance"), c("IVE - You're Under Arrest 挑战", 190, "challenge"), c("ILLIT 'You're Under Arrest' Official MV", 190, "own", "ILLIT"))
        assertEquals("own", SecondSource.pick(korean, "ILLIT (아일릿) '체포하겠어 (You’re Under Arrest)’ Official MV", "HYBE LABELS", 190))
        assertEquals("a long film of a short song", "song", SecondSource.pick(listOf(c("NewJeans - Ditto 无损", 186, "song")), "NewJeans (뉴진스) 'Ditto' Official MV (side A)", "HYBE LABELS", 331))
        assertTrue(SecondSource.refused(java.io.IOException("x", Exception("Sign in to confirm you’re not a bot"))))
        assertFalse(SecondSource.refused(java.io.IOException("HTTP Error 403: Forbidden")))
    }

    @Test fun aSongThatIsNotThereIsLookedUpOnce() {
        val before = SecondSource.searcher
        val spare = SecondSource.spare
        SecondSource.spare = { emptyList() }
        var asked = 0
        try {
            SecondSource.searcher = { asked++; emptyList() }
            assertNull(SecondSource.find("https://www.youtube.com/watch?v=notthere001", "Singer - Song", "", 200))
            val first = asked
            assertTrue(first > 0)
            assertNull(SecondSource.find("https://www.youtube.com/watch?v=notthere001", "Singer - Song", "", 200))
            assertEquals(first, asked)
            SecondSource.searcher = { listOf(SecondSource.Candidate("Singer - Song", "", 200, "https://www.bilibili.com/video/BV1")) }
            assertEquals("another song is", "https://www.bilibili.com/video/BV1", SecondSource.find("https://www.youtube.com/watch?v=isthere0001", "Singer - Song", "", 200))
        } finally {
            SecondSource.searcher = before
            SecondSource.spare = spare
        }
    }

    @Test fun readsTheOtherSitesSearch() {
        val json = """{"code":0,"data":{"result":[{"type":"video","bvid":"BV1imnd6gEHz","author":"ILLIT","duration":"3:10","title":"<em class=\"keyword\">ILLIT</em> &#x27;You&#39;re&#x27; &amp; co"},{"type":"ketang","duration":"1:00","title":"a course"}]}}"""
        val row = SecondSource.parseSearch(json).single()
        assertEquals("ILLIT 'You're' & co", row.title)
        assertEquals(190, row.seconds)
        assertEquals("https://www.bilibili.com/video/BV1imnd6gEHz", row.page)
        assertThrows(java.io.IOException::class.java) { SecondSource.parseSearch("""{"code":-412}""") }
        assertThrows(java.io.IOException::class.java) { SecondSource.parseSearch("<html>") }
    }

    /** The first song after installing must not wait for YouTube's first answer, and the answer must be kept. */
    @Test fun theOtherSourceIsAskedUntilYouTubeHasAnswered() {
        val notes = App.instance.getSharedPreferences("second_source", 0)
        SecondSource.welcome()
        notes.edit().clear().apply()
        try {
            assertTrue(SecondSource.unsure())
            assertFalse(SecondSource.refusing())
            SecondSource.welcome()
            assertFalse("YouTube works here", SecondSource.unsure())
            assertFalse(SecondSource.refusing())
            notes.edit().clear().apply()
            assertFalse("no network is not an answer", SecondSource.refused(java.io.IOException("Unable to resolve host")))
            assertTrue(SecondSource.unsure())
            assertTrue(SecondSource.refused(java.io.IOException("Sign in to confirm you're not a bot")))
            assertFalse(SecondSource.unsure())
            assertTrue(SecondSource.refusing())
            assertTrue("kept for the next start", notes.getBoolean(SecondSource.key(), false))
        } finally {
            SecondSource.welcome()
        }
    }

    /** While YouTube refuses, the radio must not queue songs that cannot be heard. */
    @Test fun theRadioQueuesWhatCanBeHeard() {
        fun page(n: Int) = mediaPage("歌手$n《歌曲$n》MV", "https://www.youtube.com/watch?v=radiosong%02d".format(n))!!
        val picks = (1..8).map(::page) + mediaPage("歌手9《歌曲9》MV", "https://www.bilibili.com/video/BV1xx411c7mD")!!
        fun links(list: List<MusicPage>) = list.map { it.title.filter(Char::isDigit).take(1).toInt() }
        fun playable(picks: List<MusicPage>) = kotlinx.coroutines.runBlocking { links(playable(picks, 4)) }
        val before = SecondSource.searcher
        val spare = SecondSource.spare
        SecondSource.spare = { emptyList() }
        var asked = 0
        SecondSource.searcher = { words ->
            synchronized(this) { asked++ }
            val n = words.filter(Char::isDigit).take(1)
            if (n.toInt() % 2 == 1) listOf(SecondSource.Candidate("歌手$n 歌曲$n 官方MV", "x", 200, "https://www.bilibili.com/video/BV1xx411c7m$n")) else emptyList()
        }
        try {
            SecondSource.welcome()
            assertEquals("YouTube works: nothing is looked up", listOf(1, 2, 3, 4), playable(picks))
            assertEquals(0, asked)
            assertTrue("youtube" in radioSites())
            assertTrue(SecondSource.refused(java.io.IOException("Sign in to confirm you're not a bot")))
            assertEquals("site:bilibili.com", radioSites())
            assertEquals("in their order, without those found nowhere", listOf(1, 3, 5, 7), playable(picks))
            assertEquals("the last four were asked for as well, each once", 8, asked)
            assertEquals("a page of the other source itself needs no look-up", listOf(9), playable(picks.takeLast(1)))
            assertEquals("nothing found: left to YouTube", listOf(2, 4), playable(listOf(picks[1], picks[3])))
            SecondSource.searcher = { throw java.io.IOException("connection lost") }
            assertEquals("no answer is no reason to wait", listOf(6), playable(listOf(page(6))))
        } finally {
            SecondSource.searcher = before
            SecondSource.spare = spare
            SecondSource.welcome()
        }
    }

    @Test fun showsAreReadFromTitles() {
        assertEquals("甲剧", com.wshuai.liyue.player.workOf("《歌名》 歌手 电视剧《甲剧》 插曲"))
        assertEquals("甲剧", com.wshuai.liyue.player.workOf("《歌名》（《甲剧》 的主题曲）"))
        assertEquals("the first one that names a show", "甲剧", com.wshuai.liyue.player.workOf("《甲剧》主题曲 游戏《乙剧》"))
        assertEquals("the same name twice", "甲剧", com.wshuai.liyue.player.workOf("《甲剧》好听 《甲剧》片尾曲"))
        assertNull(com.wshuai.liyue.player.workOf("《歌名》 歌手"))
        assertNull(com.wshuai.liyue.player.workOf("电视剧 歌手《歌名》"))
        assertNull(com.wshuai.liyue.player.workOf("没有书名号"))
    }

    @Test fun workOnTheLibraryIsDoneOnce() = kotlinx.coroutines.runBlocking {
        val one = emptyList<com.wshuai.liyue.player.LocalTrack>().toMutableList()
        val other = emptyList<com.wshuai.liyue.player.LocalTrack>().toMutableList()
        var ran = 0
        val work = com.wshuai.liyue.player.LibraryWork
        assertNull(work.ready<String>(one, "a"))
        repeat(2) { assertEquals("a", work.get(one, "a") { ran++; "a" }) }
        assertEquals("a", work.ready<String>(one, "a"))
        assertEquals(1, ran)
        assertNull("another library, even one that is equal", work.ready<String>(other, "a"))
        assertEquals("b", work.get(other, "a") { ran++; "b" })
        assertEquals(2, ran)
        assertEquals("a", work.get(one, "a") { ran++; "a" })
    }

    @Test fun theChartIsAskedForAgainAfterALostConnection() {
        val before = Charts.source
        val file = File(App.instance.cacheDir, "chart_tw.json").apply { delete() }
        var asked = 0
        Charts.latest = emptyList()
        try {
            Charts.source = {
                if (++asked < 3) throw java.io.IOException("connection lost")
                """{"feed":{"results":[{"name":"Song","artistName":"Singer"}]}}"""
            }
            var shown = emptyList<ChartSong>()
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(10_000) { Charts.load(App.instance, 5) { shown = it } } }
            assertEquals("Song", shown.single().name)
            assertEquals(3, asked)
            kotlinx.coroutines.runBlocking { Charts.load(App.instance, 5) { shown = it } }
            assertEquals("a fresh chart is not asked for again", 3, asked)
        } finally {
            Charts.source = before
            Charts.latest = emptyList()
            file.delete()
        }
    }

    @Test fun linksToOneYouTubeVideo() {
        for (link in listOf("https://www.youtube.com/watch?v=abcdefghij-&t=5", "https://youtu.be/abcdefghij-?si=x", "https://music.youtube.com/watch?v=abcdefghij-", "http://m.youtube.com/shorts/abcdefghij-"))
            assertEquals(link, "abcdefghij-", Sources.videoId(link))
        for (link in listOf("https://www.youtube.com/watch?v=abcdefghij-&list=PL1", "https://www.youtube.com/playlist?list=PL1", "https://www.youtube.com/@someone", "https://youtu.be/",
            "https://www.youtube.com/", "https://youtube.com.example/watch?v=abcdefghij-", "https://www.bilibili.com/video/BV1imnd6gEHz", "not a link"))
            assertNull(link, Sources.videoId(link))
    }

    @Test fun linksToTheOtherSite() {
        fun view(vararg parts: String) = """{"code":0,"data":{"bvid":"BV1imnd6gEHz","title":"Title","pic":"http://i0.hdslb.com/a.jpg","owner":{"name":"Someone"},"pages":[${parts.joinToString(",")}]}}"""
        fun part(n: Int, name: String) = """{"page":$n,"part":"$name","duration":${n * 100}}"""
        val one = SecondSource.parseListing(view(part(1, "file name")), null)!!
        assertNull(one.collection)
        one.tracks.single().let {
            assertEquals(listOf("Title", "Someone", 100, "https://www.bilibili.com/video/BV1imnd6gEHz"), listOf(it.title, it.artist, it.durationSec, it.url))
            assertEquals("https://i0.hdslb.com/a.jpg@480w_270h_1c.jpg", it.thumbnail)
        }
        val several = view(part(1, "First"), part(2, "Second"))
        SecondSource.parseListing(several, null)!!.let {
            assertEquals("Title", it.collection)
            assertEquals(listOf("First", "Second"), it.tracks.map { t -> t.title })
            assertEquals("https://www.bilibili.com/video/BV1imnd6gEHz?p=2", it.tracks[1].url)
        }
        assertEquals("Second", SecondSource.parseListing(several, 2)!!.tracks.single().title)
        assertNull(SecondSource.parseListing(several, 3))
        assertNull(SecondSource.parseListing("""{"code":-404}""", null))
    }

    @Test fun resultsNameTheSiteTheyComeFrom() {
        fun site(url: String?, source: Source = Source.YOUTUBE) = Track("x", url = url, source = source).site
        assertEquals("YouTube", site(null))
        assertEquals("YouTube", site("https://music.youtube.com/watch?v=abcdefghijk"))
        assertEquals("YouTube", site("https://youtu.be/abcdefghijk"))
        assertEquals(tr("哔哩哔哩", "Bilibili"), site("https://www.bilibili.com/video/BV1imnd6gEHz"))
        assertEquals("commons.wikimedia.org", site("https://commons.wikimedia.org/wiki/File:A.ogg"))
        assertEquals("youtube.com.example", site("https://youtube.com.example/watch"))
        assertEquals("Internet Archive", site("https://archive.org/a.mp3", Source.ARCHIVE))
        assertEquals("Spotify", site(null, Source.SPOTIFY))
    }

    @Test fun systemPanelIsOnlyToldWhatItCannotKnow() {
        val a = NowPlaying("Song", "Singer", true, 200_000, 10_000)
        assertTrue(needsUpdate(null, 0, a, 0))
        assertFalse(needsUpdate(null, 0, null, 0))
        assertTrue(needsUpdate(a, 0, null, 0))
        assertFalse("played on for five seconds", needsUpdate(a, 1_000, a.copy(positionMs = 15_100), 6_000))
        assertTrue("jumped", needsUpdate(a, 1_000, a.copy(positionMs = 60_000), 6_000))
        assertTrue(needsUpdate(a, 1_000, a.copy(playing = false), 1_100))
        assertFalse("paused stays where it is", needsUpdate(a.copy(playing = false), 0, a.copy(playing = false), 60_000))
        assertFalse("twice as fast", needsUpdate(a.copy(speed = 2f), 0, a.copy(speed = 2f, positionMs = 20_000), 5_000))
    }

    @Test fun readsChecksums() {
        val sums = "aa  yt-dlp\nbb  yt-dlp_macos.zip\ncc  yt-dlp_macos\n"
        assertEquals("bb", EngineRelease.checksum(sums, "yt-dlp_macos.zip"))
        assertNull(EngineRelease.checksum(sums, "yt-dlp.exe"))
    }

    /** What engine/box.gradle.kts writes, read as both apps do on their first start. */
    @Test fun theEngineFileIsUnpacked() {
        fun box(vararg files: Triple<String, String, ByteArray?>): ByteArray = java.io.ByteArrayOutputStream().also { bytes ->
            java.io.DataOutputStream(org.tukaani.xz.XZOutputStream(bytes, org.tukaani.xz.LZMA2Options(1))).use { out ->
                files.forEach { (path, link, content) -> out.writeUTF(path); out.writeUTF(link); content?.let { out.writeInt(it.size); out.write(it) } }
                out.writeUTF("")
            }
        }.toByteArray()
        val dir = Files.createTempDirectory("box").toFile()
        try {
            val large = ByteArray(200_000) { (it * 31 % 251).toByte() }
            val packed = box(Triple("a/b.txt", "", "hello".toByteArray()), Triple("a/empty", "", ByteArray(0)), Triple("large", "", large))
            EngineBox.unpack(packed.inputStream(), File(dir, "one"))
            File(dir, "one").settle()
            assertEquals("hello", File(dir, "one/a/b.txt").readText())
            assertEquals(0, File(dir, "one/a/empty").length())
            assertArrayEquals(large, File(dir, "one/large").readBytes())
            if (Engine.os != Engine.Os.WINDOWS) {
                EngineBox.unpack(box(Triple("lib.so.1", "", "x".toByteArray()), Triple("lib.so", "lib.so.1", null)).inputStream(), File(dir, "two"))
                assertEquals("x", File(dir, "two/lib.so").readText())
                assertTrue(Files.isSymbolicLink(File(dir, "two/lib.so").toPath()))
            }
            assertThrows("cut off", java.io.IOException::class.java) { EngineBox.unpack(packed.copyOf(packed.size / 2).inputStream(), File(dir, "three")) }
            val damaged = packed.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
            assertThrows("damaged", java.io.IOException::class.java) { EngineBox.unpack(damaged.inputStream(), File(dir, "four")) }
            assertThrows("outside", java.io.IOException::class.java) { EngineBox.unpack(box(Triple("../x", "", ByteArray(1))).inputStream(), File(dir, "five")) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun unzipRefusesToLeaveItsFolder() {
        val dir = Files.createTempDirectory("unzip").toFile()
        val zip = File(dir, "a.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("../out.txt")); it.write(1) }
        assertThrows(java.io.IOException::class.java) { Engine.unzip(zip, File(dir, "in")) }
        assertFalse(File(dir, "out.txt").exists())
        dir.deleteRecursively()
    }
}
