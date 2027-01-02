@file:OptIn(ExperimentalTestApi::class)

package com.wshuai.liyue

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.*
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.PlayStats
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlaylistStore
import com.wshuai.liyue.ui.Notices
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters

/**
 * Operates the real window without a screen or speakers, with tones made here as the music. Data and
 * music folders are temporary (see `tasks.test` in build.gradle.kts). Tests that need the internet
 * only run with `-Ponline`. Pictures of each step are written to build/screens.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class WindowTest {
    private fun window(page: Page = Page.HOME, steps: suspend DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1180, 780) {
        setContent { LiyueWindow(models, page) }
        runBlocking { steps() }
    }

    /** Real time passes while music plays, unlike in the test's own clock. */
    private suspend fun DesktopComposeUiTest.until(what: String, seconds: Int = 20, met: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (!runOnUiThread { met() }) {
            if (System.currentTimeMillis() > end) { shot("failed"); fail("$what; player: ${PlayerConnection.state.value.copy(queue = emptyList())}") }
            delay(50)
            mainClock.advanceTimeByFrame()
        }
        mainClock.advanceTimeBy(500)
    }
    private fun DesktopComposeUiTest.shows(text: String, part: Boolean = true) = onAllNodesWithText(text, part).fetchSemanticsNodes().isNotEmpty()
    /** Clicks the first match; the list may be redrawn just then, so a miss is tried again. */
    private suspend fun DesktopComposeUiTest.click(text: String, part: Boolean = false) {
        until("“$text” is on screen") { shows(text, part) }
        repeat(5) { if (runCatching { onAllNodesWithText(text, part)[0].performClick() }.isSuccess) return; delay(200); mainClock.advanceTimeBy(200) }
        fail("could not click $text")
    }
    /** In the list, not counting the player bar. */
    private fun DesktopComposeUiTest.rows(title: String) =
        onAllNodesWithText(title).fetchSemanticsNodes().size - (if (state.current?.title == title) 1 else 0)
    private fun DesktopComposeUiTest.shot(name: String) {
        val file = File("build/screens/$name.png").apply { parentFile.mkdirs() }
        file.writeBytes(Image.makeFromBitmap(captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }
    private val state get() = PlayerConnection.state.value
    private suspend fun <T> ui(act: () -> T): T = withContext(Dispatchers.Main) { act() }

    @Test fun a_playsTheLibrary() = window(Page.LIBRARY) {
        until("the library is listed") { shows("River Lights") }
        shot("library")
        click("Morning Rain", true)
        until("a song plays") { state.isPlaying && state.positionMs > 400 }
        assertEquals("Morning Rain", state.current?.title)
        assertEquals(6_000.0, state.durationMs.toDouble(), 200.0)
        onNodeWithContentDescription("Pause").performClick()
        until("it pauses") { !state.isPlaying }
        delay(400)   // the piece that was being written
        val at = state.positionMs
        delay(600)
        assertEquals(at, state.positionMs)
        onNodeWithContentDescription("Play").performClick()
        until("it goes on") { state.isPlaying && state.positionMs > at + 200 }
        ui { PlayerConnection.seekTo(4_500) }
        until("it seeks") { state.isPlaying && state.positionMs > 4_400 }
        until("the next song follows by itself") { state.isPlaying && state.current?.title != "Morning Rain" }
        onNodeWithContentDescription("Queue").performClick()
        mainClock.advanceTimeBy(500)
        shot("queue")
        onNodeWithContentDescription("Next").performClick()
        until("next works") { state.isPlaying && state.index == 2 || state.queue.size < 3 }
        ui { PlayerConnection.pause() }
    }

    @Test fun b_soundSettings() = window(Page.LIBRARY) {
        until("the library is listed") { shows("River Lights") }
        click("River Lights", true)
        until("a song plays") { state.isPlaying }
        onNodeWithContentDescription("Sound, speed and sleep timer").performClick()
        mainClock.advanceTimeBy(500)
        click("Rock")
        click("2.0×")
        until("it plays twice as fast") { state.isPlaying && state.speed == 2f }
        // The position itself: what the window shows is up to a quarter of a second old.
        val at = PlayerConnection.positionMs(); val t = System.nanoTime()
        delay(2_000)
        val rate = (PlayerConnection.positionMs() - at) / ((System.nanoTime() - t) / 1e6)
        println("2x speed measured as $rate")
        // Well above normal speed; a busy machine starves the silent output now and then.
        assertTrue("rate $rate", rate in 1.3..2.4)
        click("After this song")
        shot("sound")
        until("it stops after this song") { !state.isPlaying && !state.buffering }
        assertNull(PlayerConnection.sleepAt.value)
        ui { PlayerConnection.setSpeed(1f) }
    }

    @Test fun c_filtersAndPlaylists() = window(Page.LIBRARY) {
        until("the library is listed") { shows("River Lights") }
        onNode(hasSetTextAction()).performTextInput("lantern")
        until("the filter works") { rows("River Lights") == 0 && rows("Paper Lanterns") == 1 }
        val track = LocalLibrary.scan(App.instance).first { it.title == "Paper Lanterns" }
        ui { models.main.play(listOf(track)) }
        click("Playlists")
        mainClock.advanceTimeBy(500)
        click("New playlist", true)
        mainClock.advanceTimeBy(500)
        onNode(hasSetTextAction()).performTextInput("Evening")
        click("Save")
        until("the playlist is there") { shows("Evening") }
        assertEquals("Evening", PlaylistStore.state.value.single().name)
        shot("playlists")
        ui { PlayerConnection.pause() }
    }

    /** The same menu for a right click and for a long press, wherever a song is listed. */
    @Test fun c2_everySongHasAMenu() {
        fun field(name: String) = MainViewModel::class.java.getDeclaredField(name).apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val tasks = DownloadQueue::class.java.getDeclaredField("_items").apply { isAccessible = true }.get(DownloadQueue) as MutableStateFlow<List<DownloadItem>>
        val page = "https://www.youtube.com/watch?v=abcdefghij1"
        val online = Track("Online song", "Singer", 200, page)
        suspend fun DesktopComposeUiTest.menu(song: String, last: Boolean = false, touch: Boolean = false, vararg expected: String) {
            until("$song is listed") { shows(song) }
            val row = onAllNodesWithText(song).let { if (last) it.onLast() else it.onFirst() }
            if (touch) row.performMouseInput { longClick() } else row.performMouseInput { rightClick() }
            until("the menu of $song opens") { shows(expected[0], false) }
            expected.forEach { assertTrue("$it for $song", shows(it, false)) }
        }
        suspend fun DesktopComposeUiTest.leave() {
            onAllNodes(isRoot()).onFirst().performMouseInput { click(androidx.compose.ui.geometry.Offset(900f, 650f)) }
            until("the menu closes") { !shows("Play next", false) }
        }
        val source = Charts.source
        val own = arrayOf("Play next", "Add to queue", "Add to playlist", "Add to favourites", "Show in folder", "Move to trash")
        try {
            window(Page.LIBRARY) {
                until("the library is listed") { shows("River Lights") }
                val all = LocalLibrary.scan(App.instance).sortedBy { it.title }
                ui { models.main.play(all); PlayerConnection.pause() }
                menu("River Lights", expected = own + "Show only “Liyue Demo”" + "Select several")
                shot("menu-library")
                click("Add to favourites")
                until("it is a favourite") { com.wshuai.liyue.player.Favourites.isStarred(App.instance, all.last().uri.toString()) }
                // A long press plays nothing.
                val before = state.current
                menu("River Lights", touch = true, expected = arrayOf("Play next", "Remove from favourites"))
                assertEquals(before, state.current)
                click("Play next")
                until("it is next") { state.queue.size == 4 && state.queue[state.index + 1].title == "River Lights" }
                menu("River Lights", expected = own.copyOf(3).requireNoNulls())
                click("Add to playlist"); shot("menu-playlists"); click("New playlist")
                until("the playlist is made") { PlaylistStore.state.value.any { p -> p.name == "New playlist" && p.entries.single().title == "River Lights" } }
                menu("Morning Rain", expected = arrayOf("Select several"))
                click("Select several"); until("one is selected") { shows("1 selected") }; click("Cancel")

                onNodeWithContentDescription("Queue").performClick()
                mainClock.advanceTimeBy(500)
                menu("Paper Lanterns", last = true, expected = arrayOf("Play next", "Remove from queue", "Show in folder"))
                shot("menu-queue")
                click("Remove from queue")
                until("it left the queue") { state.queue.none { it.title == "Paper Lanterns" } }
            }
            window(Page.LISTS) { click("New playlist"); menu("River Lights", expected = arrayOf("Play next", "Remove from playlist", "Move to trash")) }
            window(Page.STATS) {
                val song = PlayStats.load(App.instance).first { it.heard }.track.title
                menu(song, expected = arrayOf("Play next", "Add to favourites")); shot("menu-stats")
            }
            Charts.latest = parseChart("""{"feed":{"results":[{"name":"Chart song","artistName":"Singer"}]}}""")
            Charts.source = { throw java.io.IOException("no network in this test") }
            window { menu("Chart song", expected = arrayOf("Search for this song", "Search for “Singer”", "Download the best match")); shot("menu-chart") }
            // A page's song goes behind the playing one, also when it is not the last.
            runBlocking { ui { com.wshuai.liyue.ui.playNext(com.wshuai.liyue.player.StreamItem("Streamed", "Singer", page)) } }
            assertEquals("Streamed", state.queue[state.index + 1].title)
            assertEquals("the queue keeps the rest", 4, state.queue.size)

            models.main.query.value = "x"
            field("activeQuery").set(models.main, "x")
            @Suppress("UNCHECKED_CAST") (field("_search").get(models.main) as MutableStateFlow<SearchUi>).value = SearchUi(result = SearchResult("x", listOf(online)))
            window {
                menu("Online song", expected = arrayOf("Play now", "Play next", "Add to queue", "Download", "Download MP4 video", "Search for “Singer”", "Copy link", "Open the page", "Select several"))
                shot("menu-online")
            }
            models.main.editQuery("")
            tasks.value = listOf(DownloadItem(1, online, null, DlState.FAILED, status = "Failed"), DownloadItem(2, online.copy(title = "Saved song"), null, DlState.DONE, uri = LocalLibrary.scan(App.instance).first().uri.toString()))
            window(Page.TASKS) {
                menu("Online song", expected = arrayOf("Retry", "Play now", "Copy link")); assertFalse(shows("Download", false)); leave()
                menu("Saved song", touch = true, expected = arrayOf("Play next", "Move to trash")); assertFalse(shows("Retry", false))
                shot("menu-tasks")
            }
        } finally {
            tasks.value = emptyList()
            Charts.source = source
            Charts.latest = emptyList()
            models.main.editQuery("")
            // The stream must not be asked for when another test plays on.
            runBlocking { ui { models.main.play(LocalLibrary.scan(App.instance).sortedBy { it.title }); PlayerConnection.pause() }
                PlaylistStore.update(App.instance) { l -> l.filterNot { it.name == "New playlist" } } }
        }
    }

    @Test fun d_languageChangesAtOnce() = window(Page.SETTINGS) {
        until("settings are in English") { shows("Music folder") }
        click("中文")
        until("settings are in Chinese") { shows("音乐文件夹") && shows("曲库") }
        shot("settings-zh")
        click("English")
        until("and back") { shows("Music folder") }
        shot("settings")
    }

    @Test fun e_everyPageOpens() = window {
        for (p in Page.entries) {
            onAllNodesWithText(p.label)[0].performClick()
            mainClock.advanceTimeBy(600)
            delay(300)
            shot("page-" + p.name.lowercase())
        }
        assertTrue("plays are counted", PlayStats.load(App.instance).isNotEmpty())
    }

    @Test fun f_keysAreKeptEncrypted() {
        val secret = "test-" + "k".repeat(30)
        runBlocking { assertNull(com.wshuai.liyue.ai.AiEngine.save(App.instance, secret, "https://example.com/v1", "model")) }
        assertTrue(com.wshuai.liyue.ai.AiEngine.configured(App.instance))
        App.instance.filesDir.walk().filter { it.isFile && it.length() < 100_000 }.forEach { assertFalse("${it.name} holds the key", secret in it.readText()) }
        runBlocking { assertNull(com.wshuai.liyue.ai.AiEngine.deleteKey(App.instance)) }
        assertFalse(com.wshuai.liyue.ai.AiEngine.configured(App.instance))
    }

    @Test fun f2_videoShowsItsPicture() {
        val file = File(Storage.root(App.instance), "clip.mp4")
        // A test picture with a tone, 12 seconds, made with FFmpeg's testsrc and sine.
        javaClass.getResourceAsStream("/clip.mp4")!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        window(Page.LIBRARY) {
            onNodeWithContentDescription("Scan again").performClick()
            click("Harbour Walk")
            until("the clip plays") { state.isPlaying && state.positionMs > 300 }
            onNodeWithContentDescription("Video").performClick()
            until("the picture appears") { onAllNodesWithContentDescription("Video").fetchSemanticsNodes().size == 2 }
            delay(1_000); mainClock.advanceTimeBy(200)
            println("VIDEO sound at ${PlayerConnection.positionMs()} ms")
            shot("video")
            ui { PlayerConnection.seekTo(6_000) }
            until("it follows a jump") { state.isPlaying && state.positionMs > 6_300 }
            // On a busy computer the short clip would be over before its picture is taken.
            ui { PlayerConnection.pause() }
            println("VIDEO sound at ${PlayerConnection.positionMs()} ms")
            shot("video-later")
            onNodeWithContentDescription("Close video").performClick()
            until("the library is back") { shows("Shuffle") }
            ui { PlayerConnection.pause() }
        }
    }

    @Test fun g_online() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        window {
            val words = System.getProperty("liyue.query")
            onNode(hasSetTextAction()).performTextInput(words)
            click("Search")
            until("results arrive", 60) { models.main.search.value.let { it.result != null || it.error != null } }
            shot("online-search")
            assertNull(models.main.search.value.error)
            val first = models.main.search.value.result!!.tracks.first()
            onAllNodesWithText(first.title).onLast().performClick()   // the heading can say the same
            until("the song plays from its page", 60) { state.isPlaying && state.positionMs > 3_000 || state.message != null }
            assertNull(state.message)
            onNodeWithContentDescription("Lyrics").performClick()
            until("lyrics arrive", 30) { onAllNodesWithContentDescription("Lyrics earlier").fetchSemanticsNodes().isNotEmpty() || shows("No lyrics") || shows("Could not reach") }
            shot("online-lyrics")
            ui { models.main.download(listOf(first)) }
            until("it is saved", 150) { DownloadQueue.items.value.firstOrNull()?.finished == true }
            val done = DownloadQueue.items.value.first()
            assertEquals(done.status, DlState.DONE, done.state)
            val saved = LocalLibrary.scan(App.instance).first { it.uri.toString() == done.uri }
            println("SAVED ${saved.title} | ${saved.artist} | ${saved.folder} | ${saved.durationMs} ms | ${saved.sizeBytes} bytes | cover ${LocalLibrary.cover(saved.file)?.size}")
            assertTrue(saved.durationMs > 60_000)
            ui { DownloadQueue.enqueue(App.instance, listOf(first), "mp4-480", null) }
            until("the video is saved", 150) { DownloadQueue.items.value.firstOrNull()?.let { it.quality == "mp4-480" && it.finished } == true }
            val video = DownloadQueue.items.value.first()
            assertEquals(video.status, DlState.DONE, video.state)
            val clip = LocalLibrary.scan(App.instance).first { it.uri.toString() == video.uri }
            println("SAVED ${clip.file.name.takeLast(12)} | ${clip.title} | ${clip.artist} | ${clip.durationMs} ms | ${clip.sizeBytes} bytes | cover ${LocalLibrary.cover(clip.file)?.size}")
            assertTrue(clip.isVideo && clip.durationMs > 60_000)
            ui { PlayerConnection.pause() }
        }
    }

    /** The chart and the library's songs arrive in any order, also right after a search was closed; no row may be missing. */
    @Test fun e2_homeIsCompleteHoweverItsPartsArrive() {
        val before = Charts.source
        val file = File(App.instance.cacheDir, "chart_tw.json")
        val chart = """{"feed":{"results":[${(1..25).joinToString(",") { """{"name":"Chart song $it","artistName":"Singer $it"}""" }}]}}"""
        val found = SearchUi(result = SearchResult("x", (11..30).map { Track("Found $it", "by", 200, "https://www.youtube.com/watch?v=abcdefghi$it") }))
        fun field(name: String) = MainViewModel::class.java.getDeclaredField(name).apply { isAccessible = true }
        val rounds = 40
        val wrong = mutableListOf<Int>()
        try {
            repeat(rounds) { round ->
                val searched = round % 2 == 1
                Thread.sleep(80)   // what the window before was still loading
                file.delete()
                Charts.latest = if (searched) parseChart(chart) else emptyList()
                Charts.source = { Thread.sleep(round % 12 * 3L); chart }
                if (searched) {
                    models.main.query.value = "x"
                    field("activeQuery").set(models.main, "x")
                    @Suppress("UNCHECKED_CAST") (field("_search").get(models.main) as MutableStateFlow<SearchUi>).value = found
                }
                window {
                    if (searched) { until("the results are listed") { shows("Found 11") }; onNodeWithContentDescription("Clear").performClick() }
                    val end = System.currentTimeMillis() + 2_000
                    fun complete() = runOnUiThread { listOf("Keep listening", "Paper Lanterns", "Top songs", "Chart song 1").all { shows(it) } }
                    while (!complete() && System.currentTimeMillis() < end) { delay(10); mainClock.advanceTimeByFrame() }
                    if (!complete()) { wrong += round; shot("failed") }
                }
            }
        } finally {
            Charts.source = before
            Charts.latest = emptyList()
            file.delete()
            models.main.editQuery("")
        }
        assertEquals("rounds of $rounds with rows missing", emptyList<Int>(), wrong)
    }

    @Test fun h_onlineRadio() {
        assumeTrue(System.getProperty("liyue.online") == "true")
        window {
            // The search of the test before is still open; the chart is on the empty page.
            ui { models.main.editQuery("") }
            until("the chart is shown", 30) { shows("Top songs") }
            shot("online-chart")
            ui { ListenRadio.setSavesPicks(App.instance, false) }
            click("Start")
            until("the radio plays", 100) { state.isPlaying && state.positionMs > 2_000 && ListenRadio.now.value != null }
            val first = state.current?.title
            println("RADIO $first, ${state.queue.size} queued")
            shot("online-radio")
            ui { ListenRadio.next() }
            until("the next one plays", 60) { state.isPlaying && state.current?.title != first && state.positionMs > 1_000 }
            println("RADIO then ${state.current?.title}")
            click("Stop")
            until("it stops") { !state.isPlaying && !ListenRadio.active.value }
        }
    }

    companion object {
        private val models by lazy { Models() }

        /** The other tests in this process expect the language the app starts with. */
        @AfterClass @JvmStatic fun leave() {
            runBlocking { withContext(Dispatchers.Main) { PlayerConnection.shutdown() } }
            I18n.setMode(App.instance, I18n.CHINESE)
        }

        private fun picture(file: File, colours: List<Int>) {
            val image = java.awt.image.BufferedImage(400, 400, java.awt.image.BufferedImage.TYPE_INT_RGB)
            image.createGraphics().run { paint = java.awt.GradientPaint(0f, 0f, java.awt.Color(colours[0]), 400f, 400f, java.awt.Color(colours[1])); fillRect(0, 0, 400, 400); dispose() }
            javax.imageio.ImageIO.write(image, "png", file)
        }

        @BeforeClass @JvmStatic fun music() {
            val root = Storage.root(App.instance)
            check("liyue-test" in root.path) { "refusing to write test music to $root" }
            root.mkdirs()
            fun make(vararg arguments: String) {
                val p = Engine.ffmpeg(listOf("-v", "error", "-y") + arguments).redirectErrorStream(true).start()
                val text = p.inputStream.bufferedReader().readText()
                check(p.waitFor() == 0) { text }
            }
            val songs = listOf(Triple("Morning Rain", 6, "0x4F378B:0x1D6F8A"), Triple("River Lights", 8, "0xE07A5F:0x3D405B"), Triple("Paper Lanterns", 8, "0xC1440E:0xF2CC8F"))
            songs.forEachIndexed { i, (name, seconds, colours) ->
                val cover = File(App.instance.cacheDir, "cover$i.png")
                picture(cover, colours.split(':').map { it.removePrefix("0x").toInt(16) })
                val sound = File(App.instance.cacheDir, "sound$i.wav")
                tone(sound, 440 + i * 110, seconds)
                make("-i", sound.path, "-i", cover.path, "-map", "0:a", "-map", "1:v", "-c:v", "mjpeg", "-id3v2_version", "3",
                    "-disposition:v", "attached_pic", "-metadata", "title=$name", "-metadata", "artist=Liyue Demo", File(root, "$name.mp3").path)
            }
            I18n.setMode(App.instance, I18n.ENGLISH)
            // By name: files made within the same second have no fixed order by date.
            App.instance.getSharedPreferences("local_music", 0).edit().putString("sort", "TITLE").commit()
            PlaylistStore.load(App.instance)
            runBlocking { withContext(Dispatchers.Main) { PlayerConnection.restore(App.instance); PlayerConnection.setVolume(0f); models; Notices.current.value = null } }
        }
    }
}

/** A sine wave as a WAV file. */
internal fun tone(file: File, hertz: Int, seconds: Int) {
    val rate = 44_100
    val bytes = ByteArray(rate * seconds * 2)
    for (n in 0 until rate * seconds) {
        val v = (kotlin.math.sin(2 * Math.PI * hertz * n / rate) * 4_000).toInt()
        bytes[2 * n] = v.toByte(); bytes[2 * n + 1] = (v shr 8).toByte()
    }
    val format = javax.sound.sampled.AudioFormat(rate.toFloat(), 16, 1, true, false)
    javax.sound.sampled.AudioSystem.write(javax.sound.sampled.AudioInputStream(bytes.inputStream(), format, (rate * seconds).toLong()), javax.sound.sampled.AudioFileFormat.Type.WAVE, file)
}
