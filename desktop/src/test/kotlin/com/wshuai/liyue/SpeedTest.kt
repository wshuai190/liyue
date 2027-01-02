@file:OptIn(ExperimentalTestApi::class)

package com.wshuai.liyue

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.*
import com.wshuai.liyue.player.LocalLibrary
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.PlaylistStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * How long the window takes to answer a click with [SONGS] songs in the library: from the click until the changed
 * picture is drawn. Only with `-Pspeed`, on a computer that is not busy with other things.
 */
class SpeedTest {
    private val times = LinkedHashMap<String, MutableList<Double>>()

    /** Runs [act] and the frame that answers it. */
    private fun DesktopComposeUiTest.timed(what: String, act: () -> Unit) {
        mainClock.advanceTimeBy(600)
        val began = System.nanoTime()
        act()
        mainClock.advanceTimeByFrame()
        times.getOrPut(what) { mutableListOf() } += (System.nanoTime() - began) / 1e6
    }

    /** Longest time until [met] after [act], counting work done in the background. */
    private suspend fun DesktopComposeUiTest.complete(what: String, act: () -> Unit, met: () -> Boolean) {
        mainClock.advanceTimeBy(600)
        val began = System.nanoTime()
        act()
        while (!runOnUiThread { met() }) { if (System.nanoTime() - began > 10e9) { shot("slow"); fail("$what never came") }; delay(1); mainClock.advanceTimeByFrame() }
        times.getOrPut("$what, complete") { mutableListOf() } += (System.nanoTime() - began) / 1e6
    }
    private fun DesktopComposeUiTest.shot(name: String) = File("build/screens/$name.png").apply { parentFile.mkdirs() }
        .writeBytes(Image.makeFromBitmap(captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    private fun DesktopComposeUiTest.shows(text: String) = onAllNodesWithText(text, true).fetchSemanticsNodes().isNotEmpty()

    @Test fun everyClickIsAnsweredAtOnce() {
        assumeTrue(System.getProperty("liyue.speed") == "true")
        makeLibrary()
        I18n.setMode(App.instance, I18n.ENGLISH)
        PlaylistStore.load(App.instance)
        val models = runBlocking { withContext(Dispatchers.Main) { PlayerConnection.restore(App.instance); PlayerConnection.setVolume(0f); Models() } }
        runDesktopComposeUiTest(1180, 780) {
            setContent { LiyueWindow(models, Page.LIBRARY) }
            runBlocking {
                val end = System.currentTimeMillis() + 60_000
                while (!shows("Song 0000")) { check(System.currentTimeMillis() < end); delay(50); mainClock.advanceTimeByFrame() }
                repeat(6) { round ->
                    if (round == 1) times.clear()   // the first round also loads the code
                    for (p in Page.entries) timed("page ${p.name.lowercase()}") { onAllNodesWithText(p.label)[0].performClick() }
                    onAllNodesWithText(Page.HOME.label)[0].performClick()
                    complete("library", { onAllNodesWithText(Page.LIBRARY.label)[0].performClick() }) { shows("Song 0000") }
                    timed("favourites chip") { onNodeWithText("Favourites").performClick() }
                    onNodeWithText("All").performClick()
                    complete("filter", { onNode(hasSetTextAction()).performTextInput("song 07$round") }) { shows("Song 07${round}1") && !shows("Song 0000") }
                    complete("filter cleared", { onNodeWithContentDescription("Clear").performClick() }) { shows("Song 0000") }
                    onAllNodesWithText(Page.HOME.label)[0].performClick(); mainClock.advanceTimeBy(300)
                    complete("library again", { onAllNodesWithText(Page.LIBRARY.label)[0].performClick() }) { shows("Song 0000") }
                    complete("play", { onAllNodesWithText("Song 00", true)[round].performClick() }) { PlayerConnection.state.value.isPlaying }
                    timed("pause") { onNodeWithContentDescription("Pause").performClick() }
                    timed("play again") { onNodeWithContentDescription("Play").performClick() }
                    timed("next") { onNodeWithContentDescription("Next").performClick() }
                    timed("queue") { onNodeWithContentDescription("Queue").performClick() }
                    timed("queue closed") { onNodeWithContentDescription("Queue").performClick() }
                    timed("sound") { onNodeWithContentDescription("Sound, speed and sleep timer").performClick() }
                    timed("sound closed") { onNodeWithContentDescription("Sound, speed and sleep timer").performClick() }
                    onNodeWithContentDescription("Pause").performClick()
                }
            }
        }
        runBlocking { withContext(Dispatchers.Main) { PlayerConnection.shutdown() } }
        // The tests after this one have a library of their own.
        Storage.root(App.instance).listFiles().orEmpty().filter { it.name.matches(Regex("song\\d{4}\\.mp3")) }.forEach { it.delete() }
        LocalLibrary.scan(App.instance)
        I18n.setMode(App.instance, I18n.CHINESE)
        times.forEach { (what, t) -> println("SPEED %-26s median %6.1f ms, worst %6.1f ms".format(what, t.sorted()[t.size / 2], t.max())) }
    }

    /** Copies of one short tone, each with its own title and singer. */
    private fun makeLibrary() {
        val root = Storage.root(App.instance)
        check("liyue-test" in root.path) { "refusing to write test music to $root" }
        root.mkdirs()
        val wave = File(App.instance.cacheDir, "one.wav").also { tone(it, 440, 30) }
        val one = File(App.instance.cacheDir, "one.mp3")
        val p = Engine.ffmpeg(listOf("-v", "error", "-y", "-i", wave.path, "-b:a", "32k", "-id3v2_version", "3",
            "-metadata", "title=Song 0000", "-metadata", "artist=Singer 00", one.path)).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { text }
        val bytes = String(one.readBytes(), Charsets.ISO_8859_1)
        repeat(SONGS) { i ->
            File(root, "song%04d.mp3".format(i)).writeBytes(bytes.replace("Song 0000", "Song %04d".format(i)).replace("Singer 00", "Singer %02d".format(i % 40)).toByteArray(Charsets.ISO_8859_1))
        }
        App.instance.getSharedPreferences("local_music", 0).edit().putString("sort", "TITLE").commit()
        assertTrue(LocalLibrary.scan(App.instance).size >= SONGS)
    }
    private companion object { const val SONGS = 1_500 }
}
