package com.wshuai.liyue.media

import com.sun.jna.Callback
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.util.concurrent.ConcurrentLinkedQueue

/** The few Objective-C calls needed, made through the language's own runtime functions. */
internal object ObjC {
    private val lib = NativeLibrary.getInstance("objc")
    private val send = lib.getFunction("objc_msgSend")
    fun cls(name: String): Pointer = lib.getFunction("objc_getClass").invokePointer(arrayOf(name)) ?: error("no class $name")
    fun sel(name: String): Pointer = lib.getFunction("sel_registerName").invokePointer(arrayOf(name))

    fun get(target: Pointer?, selector: String, vararg args: Any?): Pointer? = send.invokePointer(arrayOf(target, sel(selector), *args))
    fun call(target: Pointer?, selector: String, vararg args: Any?) = send.invokeVoid(arrayOf(target, sel(selector), *args))
    fun number(target: Pointer?, selector: String): Double = send.invokeDouble(arrayOf(target, sel(selector)))
    fun long(target: Pointer?, selector: String): Long = send.invokeLong(arrayOf(target, sel(selector)))

    fun string(text: String): Pointer? {
        val bytes = text.toByteArray()
        val memory = Memory(bytes.size + 1L).apply { write(0, bytes, 0, bytes.size); setByte(bytes.size.toLong(), 0) }
        return get(cls("NSString"), "stringWithUTF8String:", memory)
    }
    fun text(string: Pointer?): String? = string?.let { get(it, "UTF8String")?.getString(0, "UTF-8") }

    /** A class with one method for each of [methods], each taking one object. */
    fun define(name: String, methods: Map<String, Method>): Pointer {
        val made = lib.getFunction("objc_allocateClassPair").invokePointer(arrayOf(cls("NSObject"), name, 0L)) ?: error("class $name exists")
        methods.forEach { (selector, act) -> lib.getFunction("class_addMethod").invokeInt(arrayOf(made, sel(selector), act, "q@:@")) }
        lib.getFunction("objc_registerClassPair").invokeVoid(arrayOf(made))
        return made
    }
    fun interface Method : Callback { fun callback(self: Pointer?, selector: Pointer?, argument: Pointer?): Long }
}

/** Control Centre, the lock screen, media keys and headset buttons on macOS. */
internal class MacPanel(private val commands: MediaCommands) : SystemPanel {
    private val player = NativeLibrary.getInstance("/System/Library/Frameworks/MediaPlayer.framework/MediaPlayer")
    private val process = NativeLibrary.getProcess()

    private fun interface Work : Callback { fun callback(context: Pointer?) }
    private val waiting = ConcurrentLinkedQueue<() -> Unit>()
    private val run = Work { waiting.poll()?.let { work -> runCatching(work).onFailure { android.util.Log.w("MacPanel", "Call failed", it) } } }

    /** These classes belong to the main thread, which the window system keeps running. */
    private fun onMain(work: () -> Unit) {
        waiting += work
        process.getFunction("dispatch_async_f").invokeVoid(arrayOf(process.getGlobalVariableAddress("_dispatch_main_q"), null, run))
    }

    // Kept as fields: the system holds on to these, and the garbage collector must not take them.
    private val methods = mapOf(
        "play:" to ObjC.Method { _, _, _ -> commands.play(); 0 },
        "pause:" to ObjC.Method { _, _, _ -> commands.pause(); 0 },
        "toggle:" to ObjC.Method { _, _, _ -> commands.toggle(); 0 },
        "next:" to ObjC.Method { _, _, _ -> commands.next(); 0 },
        "previous:" to ObjC.Method { _, _, _ -> commands.previous(); 0 },
        "position:" to ObjC.Method { _, _, event -> commands.seekTo((ObjC.number(event, "positionTime") * 1000).toLong()); 0 },
    )
    internal val target: Pointer? = ObjC.get(ObjC.get(type(), "alloc"), "init")
    private fun type() = Companion.type ?: ObjC.define("LiyueMediaTarget", methods).also { Companion.type = it }

    private val center get() = ObjC.get(ObjC.cls("MPNowPlayingInfoCenter"), "defaultCenter")
    private fun constant(name: String): Pointer? = player.getGlobalVariableAddress(name).getPointer(0)

    init {
        onMain {
            val remote = ObjC.get(ObjC.cls("MPRemoteCommandCenter"), "sharedCommandCenter")
            mapOf("playCommand" to "play:", "pauseCommand" to "pause:", "togglePlayPauseCommand" to "toggle:", "nextTrackCommand" to "next:",
                "previousTrackCommand" to "previous:", "changePlaybackPositionCommand" to "position:").forEach { (command, method) ->
                ObjC.call(ObjC.get(remote, command), "addTarget:action:", target, ObjC.sel(method))
            }
        }
    }

    override fun show(now: NowPlaying?) = onMain {
        if (now == null) {
            ObjC.call(center, "setNowPlayingInfo:", null)
            ObjC.call(center, "setPlaybackState:", STOPPED)
            return@onMain
        }
        val info = ObjC.get(ObjC.cls("NSMutableDictionary"), "dictionary")
        fun put(key: String, value: Pointer?) = value?.let { ObjC.call(info, "setObject:forKey:", it, constant(key)) }
        fun number(v: Double) = ObjC.get(ObjC.cls("NSNumber"), "numberWithDouble:", v)
        put("MPMediaItemPropertyTitle", ObjC.string(now.title))
        if (now.artist.isNotBlank()) put("MPMediaItemPropertyArtist", ObjC.string(now.artist))
        if (now.durationMs > 0) put("MPMediaItemPropertyPlaybackDuration", number(now.durationMs / 1000.0))
        put("MPNowPlayingInfoPropertyElapsedPlaybackTime", number(now.positionMs / 1000.0))
        put("MPNowPlayingInfoPropertyPlaybackRate", number(if (now.playing) now.speed.toDouble() else 0.0))
        now.cover?.let { put("MPMediaItemPropertyArtwork", artwork(it.path)) }
        ObjC.call(center, "setNowPlayingInfo:", info)
        ObjC.call(center, "setPlaybackState:", if (now.playing) PLAYING else PAUSED)
    }

    override fun close() = show(null)

    // ---- cover

    private fun interface Picture : Callback { fun callback(block: Pointer?, width: Double, height: Double): Pointer? }
    /** The picture last made and what the system calls to get it; the one before may still be in use. */
    private val pictures = ArrayDeque<Triple<String, Pointer?, List<Any>>>()

    private fun artwork(path: String): Pointer? {
        pictures.firstOrNull { it.first == path }?.let { return it.second }
        val image = ObjC.get(ObjC.get(ObjC.cls("NSImage"), "alloc"), "initWithContentsOfFile:", ObjC.string(path)) ?: return null
        val give = Picture { _, _, _ -> image }
        // An Objective-C block, laid out by hand: class, flags (global), reserved, function, descriptor (reserved, size).
        val descriptor = Memory(16).apply { setLong(0, 0); setLong(8, 32) }
        val block = Memory(32).apply {
            setPointer(0, process.getGlobalVariableAddress("_NSConcreteGlobalBlock"))
            setInt(8, 1 shl 28)
            setInt(12, 0)
            setPointer(16, com.sun.jna.CallbackReference.getFunctionPointer(give))
            setPointer(24, descriptor)
        }
        val made = ObjC.get(ObjC.get(ObjC.cls("MPMediaItemArtwork"), "alloc"), "initWithBoundsSize:requestHandler:", 480.0, 480.0, block)
        pictures.addFirst(Triple(path, made, listOf(give, descriptor, block)))
        while (pictures.size > 4) pictures.removeLast().second?.let { ObjC.call(it, "release") }
        return made
    }

    /** For tests: what the system was told, read back from it. */
    internal fun told(): Pair<String?, Long> {
        val info = ObjC.get(center, "nowPlayingInfo")
        return ObjC.text(ObjC.get(info, "objectForKey:", constant("MPMediaItemPropertyTitle"))) to ObjC.long(center, "playbackState")
    }

    companion object {
        const val PLAYING = 1L
        const val PAUSED = 2L
        const val STOPPED = 3L
        private var type: Pointer? = null
    }
}
