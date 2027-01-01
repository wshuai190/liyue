package com.wshuai.liyue.media

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.Variant

// MPRIS, which GNOME, KDE and tools such as playerctl use: https://specifications.freedesktop.org/mpris-spec/latest/

@DBusInterfaceName("org.mpris.MediaPlayer2")
@Suppress("FunctionName")
interface MprisApp : DBusInterface {
    fun Raise()
    fun Quit()
}

@DBusInterfaceName("org.mpris.MediaPlayer2.Player")
@Suppress("FunctionName")
interface MprisPlayer : DBusInterface {
    fun Next()
    fun Previous()
    fun Pause()
    fun PlayPause()
    fun Stop()
    fun Play()
    fun Seek(offset: Long)
    fun SetPosition(track: DBusPath, position: Long)
    fun OpenUri(uri: String)
}

internal class LinuxPanel(private val commands: MediaCommands) : SystemPanel {
    private val bus = DBusConnectionBuilder.forSessionBus().withShared(false).build()
    @Volatile private var now: NowPlaying? = null
    @Volatile private var at = 0L
    private val remote = Remote()

    init {
        bus.exportObject(PATH, remote)
        bus.requestBusName("org.mpris.MediaPlayer2.liyue")
    }

    private fun position(): Long = now?.let { it.positionMs + if (it.playing) ((System.nanoTime() / 1_000_000 - at) * it.speed).toLong() else 0 } ?: 0

    private fun metadata(): Variant<*> {
        val song = now
        val map = LinkedHashMap<String, Variant<*>>()
        map["mpris:trackid"] = Variant(DBusPath(if (song == null) "/org/mpris/MediaPlayer2/TrackList/NoTrack" else TRACK))
        if (song != null) {
            map["xesam:title"] = Variant(song.title)
            if (song.artist.isNotBlank()) map["xesam:artist"] = Variant(listOf(song.artist), "as")
            if (song.durationMs > 0) map["mpris:length"] = Variant(song.durationMs * 1000)
            song.cover?.let { map["mpris:artUrl"] = Variant(it.toURI().toString().replace("file:/", "file:///")) }
        }
        return Variant(map, "a{sv}")
    }

    private fun changing(): Map<String, Variant<*>> = mapOf(
        "PlaybackStatus" to Variant(now.let { if (it == null) "Stopped" else if (it.playing) "Playing" else "Paused" }),
        "Metadata" to metadata(), "Rate" to Variant((now?.speed ?: 1f).toDouble()),
        "CanPlay" to Variant(now != null), "CanPause" to Variant(now != null), "CanSeek" to Variant((now?.durationMs ?: 0) > 0),
    )

    private val fixed: Map<String, Map<String, Variant<*>>> = mapOf(
        APP to mapOf("Identity" to Variant("Liyue"), "DesktopEntry" to Variant("liyue-Liyue"), "CanQuit" to Variant(false), "CanRaise" to Variant(true),
            "HasTrackList" to Variant(false), "SupportedUriSchemes" to Variant(emptyList<String>(), "as"), "SupportedMimeTypes" to Variant(emptyList<String>(), "as")),
        PLAYER to mapOf("MinimumRate" to Variant(1.0), "MaximumRate" to Variant(1.0), "Volume" to Variant(1.0),
            "CanGoNext" to Variant(true), "CanGoPrevious" to Variant(true), "CanControl" to Variant(true)),
    )

    private inner class Remote : MprisApp, MprisPlayer, Properties {
        override fun getObjectPath() = PATH
        override fun isRemote() = false
        override fun Raise() = commands.raise()
        override fun Quit() = Unit
        override fun Next() = commands.next()
        override fun Previous() = commands.previous()
        override fun Pause() = commands.pause()
        override fun PlayPause() = commands.toggle()
        override fun Stop() = commands.pause()
        override fun Play() = commands.play()
        override fun Seek(offset: Long) = commands.seekTo((position() + offset / 1000).coerceAtLeast(0))
        override fun SetPosition(track: DBusPath, position: Long) = commands.seekTo(position / 1000)
        override fun OpenUri(uri: String) = Unit

        override fun GetAll(name: String): Map<String, Variant<*>> = fixed[name].orEmpty() +
            if (name == PLAYER) changing() + ("Position" to Variant(position() * 1000)) else emptyMap()
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(name: String, property: String): A = GetAll(name)[property] as A
        override fun <A : Any?> Set(name: String, property: String, value: A) = Unit
    }

    override fun show(now: NowPlaying?) {
        this.now = now
        at = System.nanoTime() / 1_000_000
        bus.sendMessage(Properties.PropertiesChanged(PATH, PLAYER, changing(), emptyList()))
    }

    override fun close() = bus.close()

    private companion object {
        const val PATH = "/org/mpris/MediaPlayer2"
        const val TRACK = "/com/wshuai/liyue/track"
        const val APP = "org.mpris.MediaPlayer2"
        const val PLAYER = "org.mpris.MediaPlayer2.Player"
    }
}
