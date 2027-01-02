package com.wshuai.liyue

import android.Manifest
import android.content.ContentValues
import android.media.AudioManager
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.wshuai.liyue.player.PlayerConnection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses the app the way a person does: taps, swipes and text on a real screen, with tones made here as
 * the music. Nothing needs the internet. Run with `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(*buildList {
        if (Build.VERSION.SDK_INT >= 33) { add(Manifest.permission.READ_MEDIA_AUDIO); add(Manifest.permission.POST_NOTIFICATIONS) }
        else add(Manifest.permission.READ_EXTERNAL_STORAGE)
    }.toTypedArray())
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private val state get() = PlayerConnection.state.value
    private fun until(what: String, seconds: Int = 15, met: () -> Boolean) = try {
        ui.waitUntil(seconds * 1000L) { met() }
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("$what; player: ${state.copy(queue = emptyList())}, playing “${state.current?.title}”")
    }
    private fun shows(text: String, part: Boolean = false) = ui.onAllNodesWithText(text, part).fetchSemanticsNodes().isNotEmpty()
    private fun tab(name: String) = ui.onNode(hasText(name) and isSelectable())
    private fun click(text: String) { until("“$text” is on screen") { shows(text) }; ui.onAllNodesWithText(text).onFirst().performClick() }
    private fun press(description: String) { until("button “$description”") { ui.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }; ui.onAllNodesWithContentDescription(description).onFirst().performClick() }

    private fun playFirst() {
        tab("Library").performClick()
        click("Tone Alpha")
        until("a song plays") { state.isPlaying && state.positionMs > 200 }
    }

    @After fun quiet() { ui.runOnUiThread { PlayerConnection.pause() } }

    @Test fun swipingMovesBetweenTheTabs() {
        val names = listOf("Search", "Discover", "Tasks", "Library")
        tab("Search").performClick()
        for (next in names.drop(1)) {
            ui.onRoot().performTouchInput { swipeLeft(startX = right * 0.9f, endX = right * 0.1f) }
            until("$next after a swipe") { runCatching { tab(next).assertIsSelected() }.isSuccess }
        }
        tab("Search").performClick()
        tab("Search").assertIsSelected()
    }

    @Test fun playsPausesAndGoesOnByItself() {
        playFirst()
        assertEquals("Tone Alpha", state.current?.title)
        press("Pause")
        until("it pauses") { !state.isPlaying }
        press("Play")
        until("it plays again") { state.isPlaying }
        until("the next song follows by itself", 20) { state.isPlaying && state.current?.title == "Tone Bravo" }
        press("Next")
        until("next works") { state.current?.title == "Tone Charlie" }
    }

    @Test fun musicGoesOnWhenTheAppIsLeft() {
        playFirst()
        val audio = ui.activity.getSystemService(AudioManager::class.java)
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(2_500)
        assertTrue("music in the background", audio.isMusicActive)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        until("the screen shows it again") { state.isPlaying }
    }

    @Test fun thePlayerPageOpens() {
        playFirst()
        ui.runOnUiThread { PlayerConnection.pause() }
        ui.onAllNodesWithText("Tone Alpha").onLast().performClick()
        until("the player") { shows("Now playing") }
        press("Lyrics")
        until("the lyrics page") { shows("Lyrics") }
        press("Close player")
        until("it closes") { !shows("Now playing") && !shows("Lyrics") }
    }

    @Test fun filtersTheLibrary() {
        tab("Library").performClick()
        until("all songs") { shows("Tone Alpha") && shows("Tone Charlie") }
        press("Search your library")
        ui.onNode(hasSetTextAction() and hasText("Song, artist or album")).performTextInput("charlie")
        until("only the match is left") { !shows("Tone Bravo") && shows("Tone Charlie") }
    }

    @Test fun makesAPlaylist() {
        tab("Library").performClick()
        click("Playlists")
        press("New playlist")
        ui.onAllNodes(hasSetTextAction()).onLast().performTextInput("Evening")
        click("Create")
        until("the playlist is listed") { shows("Evening", part = true) }
    }

    @Test fun opensSettingsStatisticsAndEqualizer() {
        playFirst()
        ui.runOnUiThread { PlayerConnection.pause() }
        click("Stats")
        until("statistics") { shows("Listening stats") }
        press("Back")
        press("Settings")
        click("480p")
        assertEquals(480, videoHeight(videoQuality(ui.activity)))
        ui.onNodeWithText("Equalizer and playback speed").performScrollTo().performClick()
        until("the equalizer") { shows("Equalizer") }
    }

    private fun hold(text: String) {
        until("“$text” is on screen") { shows(text) }
        ui.onAllNodesWithText(text).onFirst().performTouchInput { longClick() }
    }

    @Test fun aLongPressOpensTheSongsMenu() {
        tab("Library").performClick()
        hold("Tone Bravo")
        until("the menu") { shows("Play next") && shows("Delete") && shows("Select several") }
        click("Favourite")
        until("its heart shows") { ui.onAllNodesWithContentDescription("Favourite").fetchSemanticsNodes().isNotEmpty() }
        hold("Tone Bravo")
        click("Unfavourite")
        until("it is gone") { ui.onAllNodesWithContentDescription("Favourite").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun severalSongsAreSelectedFromTheMenu() {
        tab("Library").performClick()
        hold("Tone Alpha")
        click("Select several")
        until("one is selected") { shows("1 selected") }
        click("Tone Charlie")
        until("a tap adds another") { shows("2 selected") }
        press("Exit selection")
        until("it ends") { !shows("2 selected") }
    }

    @Test fun theSmallPlayerMovesAsideAndBack() {
        playFirst()
        ui.runOnUiThread { PlayerConnection.pause() }
        fun bubble() = ui.onAllNodesWithContentDescription("Paused Tone Alpha").fetchSemanticsNodes().firstOrNull()
        for (left in listOf(true, false)) {
            ui.onAllNodesWithText("On this device").onLast().performTouchInput { if (left) swipeLeft(right, right - 900f) else swipeRight(0f, 900f) }
            until("the bubble") { bubble()?.let { it.boundsInRoot.width < 300 } == true }
            ui.waitForIdle()
            val middle = ui.onRoot().fetchSemanticsNode().boundsInRoot.center.x
            assertEquals("on the left", left, bubble()!!.boundsInRoot.center.x < middle)
            ui.onNodeWithContentDescription("Paused Tone Alpha").performClick()
            until("the bar") { bubble() == null && ui.onAllNodesWithContentDescription("Next").fetchSemanticsNodes().isNotEmpty() }
            ui.waitForIdle()
        }
    }

    @Test fun theCoverIsSwipedToTheNextSong() {
        playFirst()
        ui.runOnUiThread { PlayerConnection.pause() }
        ui.onAllNodesWithText("Tone Alpha").onLast().performClick()
        until("the player") { shows("Now playing") }
        fun swipe(left: Boolean) = ui.onAllNodes(SemanticsMatcher("cover") { n -> n.config.getOrNull(SemanticsActions.CustomActions).orEmpty().any { it.label == "Previous" } && n.boundsInRoot.height > 500 })
            .onLast().performTouchInput { if (left) swipeLeft() else swipeRight() }
        swipe(left = true)
        until("the next song") { state.current?.title == "Tone Bravo" }
        ui.waitForIdle()
        swipe(left = false)
        until("the former one") { state.current?.title == "Tone Alpha" }
        press("Close player")
    }

    @Test fun changesTheLanguageAtOnce() {
        press("Settings")
        click("中文")
        until("Chinese") { I18n.mode(App.instance) == I18n.CHINESE && shows("曲库") }
        ui.runOnUiThread { I18n.setMode(App.instance, I18n.ENGLISH); ui.activity.recreate() }
        until("and back") { shows("Library") }
    }

    companion object {
        /** A quiet tone as a WAV file. */
        private fun tone(hz: Int, seconds: Int): ByteArray {
            val rate = 22_050
            val size = rate * seconds * 2
            val b = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
            for (i in 0 until rate * seconds) b.putShort((sin(2 * PI * hz * i / rate) * 800).toInt().toShort())
            return b.array()
        }

        @BeforeClass @JvmStatic fun music() {
            val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
            val songs = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            // The newest comes first in the library, so the last one made is the first one played.
            listOf("Tone Charlie" to 660, "Tone Bravo" to 550, "Tone Alpha" to 440).forEach { (name, hz) ->
                app.contentResolver.delete(songs, "${MediaStore.Audio.Media.DISPLAY_NAME}=?", arrayOf("$name.wav"))
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.wav")
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/x-wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/${Storage.ROOT}/")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = checkNotNull(app.contentResolver.insert(songs, values))
                app.contentResolver.openOutputStream(uri)!!.use { it.write(tone(hz, 8)) }
                app.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                Thread.sleep(1_100)   // dates in the library count whole seconds
            }
            I18n.setMode(app, I18n.ENGLISH)
        }
    }
}
