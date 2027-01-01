package com.wshuai.liyue.media

import com.wshuai.liyue.Engine
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.JFrame
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The system's side of the media controls: what it shows is read back from the system, and buttons are
 * pressed there. Needs a desktop session, so it has its own task: `./gradlew panelTest`.
 */
class PanelTest {
    private class Pressed : MediaCommands {
        val all = LinkedBlockingQueue<String>()
        override fun play() { all += "play" }
        override fun pause() { all += "pause" }
        override fun toggle() { all += "toggle" }
        override fun next() { all += "next" }
        override fun previous() { all += "previous" }
        override fun seekTo(ms: Long) { all += "seek $ms" }
        fun take(seconds: Long = 10): String? = all.poll(seconds, TimeUnit.SECONDS)
    }

    private val cover = File.createTempFile("cover", ".img").apply { deleteOnExit(); ImageIO.write(BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB), "png", this) }
    private val song = NowPlaying("Paper Lanterns 纸灯笼", "Liyue Demo", true, 200_000, 5_000, cover = cover)

    private fun run(vararg command: String): String {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText().trim()
        if (!p.waitFor(60, TimeUnit.SECONDS)) p.destroyForcibly()
        return text
    }
    private fun until(what: String, met: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!met()) { if (System.currentTimeMillis() > end) fail(what); Thread.sleep(50) }
    }

    @Test fun mac() {
        assumeTrue(Engine.os == Engine.Os.MAC)
        val window = JFrame("Liyue").apply { setSize(200, 100); addNotify() }   // starts the system's event loop
        val pressed = Pressed()
        val panel = MacPanel(pressed)
        panel.show(song)
        until("the system has the song") { panel.told() == song.title to MacPanel.PLAYING }
        panel.show(song.copy(playing = false))
        until("and that it is paused") { panel.told().second == MacPanel.PAUSED }
        for ((method, command) in listOf("play:" to "play", "pause:" to "pause", "toggle:" to "toggle", "next:" to "next", "previous:" to "previous")) {
            ObjC.call(panel.target, method, null)
            assertEquals(command, pressed.take())
        }
        panel.close()
        until("nothing is left behind") { panel.told() == null to MacPanel.STOPPED }
        window.dispose()
    }

    @Test fun windows() {
        assumeTrue(Engine.os == Engine.Os.WINDOWS)
        val window = JFrame("Liyue").apply { setSize(300, 200); isVisible = true }
        val pressed = Pressed()
        val panel = WindowsPanel(window, pressed)
        panel.show(song)
        Thread.sleep(1_500)
        val script = File.createTempFile("session", ".ps1").apply { deleteOnExit(); writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + SESSION.toByteArray()) }
        val told = run("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.path)
        println("WINDOWS SAYS\n$told")
        assertTrue(told, "title=Paper Lanterns" in told && "artist=Liyue Demo" in told && "status=Playing" in told)
        assertEquals("pause", pressed.take())
        assertEquals("next", pressed.take())
        panel.close()
        window.dispose()
    }

    @Test fun linux() {
        assumeTrue(Engine.os == Engine.Os.LINUX)
        val pressed = Pressed()
        val panel = LinuxPanel(pressed)
        panel.show(song)
        fun ctl(vararg words: String) = run("playerctl", "-p", "liyue", *words)
        assertEquals(song.title, ctl("metadata", "title"))
        assertEquals(song.artist, ctl("metadata", "artist"))
        assertEquals("200000000", ctl("metadata", "mpris:length"))
        assertEquals("Playing", ctl("status"))
        assertTrue(ctl("metadata", "mpris:artUrl").startsWith("file:///"))
        assertTrue(ctl("position"), ctl("position").toDouble() in 5.0..12.0)
        for ((word, command) in listOf("pause" to "pause", "play" to "play", "play-pause" to "toggle", "next" to "next", "previous" to "previous")) {
            assertEquals("", ctl(word))
            assertEquals(command, pressed.take())
        }
        ctl("position", "42")
        assertEquals("seek 42000", pressed.take())
        panel.show(song.copy(playing = false))
        assertEquals("Paused", ctl("status"))
        panel.close()
    }

    private companion object {
        /** Asks Windows for its current media session, then presses pause and next there. */
        val SESSION = """
            Add-Type -AssemblyName System.Runtime.WindowsRuntime
            ${'$'}asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { ${'$'}_.Name -eq 'AsTask' -and ${'$'}_.GetParameters().Count -eq 1 -and ${'$'}_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
            function Wait-For(${'$'}op, ${'$'}type) { ${'$'}t = ${'$'}asTask.MakeGenericMethod(${'$'}type).Invoke(${'$'}null, @(${'$'}op)); ${'$'}t.Wait(15000) | Out-Null; ${'$'}t.Result }
            ${'$'}type = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
            ${'$'}props = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties, Windows.Media.Control, ContentType = WindowsRuntime]
            ${'$'}manager = Wait-For (${'$'}type::RequestAsync()) ${'$'}type
            ${'$'}session = ${'$'}manager.GetCurrentSession()
            if (-not ${'$'}session) { "no session"; exit }
            ${'$'}media = Wait-For (${'$'}session.TryGetMediaPropertiesAsync()) ${'$'}props
            "app=" + ${'$'}session.SourceAppUserModelId
            "title=" + ${'$'}media.Title
            "artist=" + ${'$'}media.Artist
            "status=" + ${'$'}session.GetPlaybackInfo().PlaybackStatus
            "pause=" + (Wait-For (${'$'}session.TryPauseAsync()) ([bool]))
            "next=" + (Wait-For (${'$'}session.TrySkipNextAsync()) ([bool]))
        """.trimIndent()
    }
}
