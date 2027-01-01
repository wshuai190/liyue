package com.wshuai.liyue.media

import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import java.awt.Window
import java.util.UUID

/**
 * The media overlay, media keys and headset buttons on Windows 10 and later, through
 * Windows.Media.SystemMediaTransportControls. The numbers are positions in the method tables that
 * the Windows SDK's windows.media.idl defines; the first six belong to every such object.
 */
internal class WindowsPanel(window: Window, private val commands: MediaCommands) : SystemPanel {
    private val combase = NativeLibrary.getInstance("combase")

    private fun id(text: String) = Memory(16).apply {
        val u = UUID.fromString(text)
        setInt(0, (u.mostSignificantBits ushr 32).toInt())
        setShort(4, (u.mostSignificantBits ushr 16).toShort())
        setShort(6, u.mostSignificantBits.toShort())
        for (i in 0..7) setByte(8L + i, (u.leastSignificantBits ushr (56 - 8 * i)).toByte())
    }

    private fun check(result: Int, what: String) { if (result < 0) throw java.io.IOException("$what: 0x%08x".format(result)) }
    private fun Pointer.method(slot: Int, what: String, vararg args: Any?) =
        check(Function.getFunction(getPointer(0).getPointer(slot * Native.POINTER_SIZE.toLong())).invokeInt(arrayOf(this, *args)), what)
    private fun Pointer.child(slot: Int, what: String): Pointer = PointerByReference().also { method(slot, what, it) }.value
    private fun Pointer.release() { Function.getFunction(getPointer(0).getPointer(2L * Native.POINTER_SIZE)).invokeInt(arrayOf(this)) }

    private fun <T> withString(text: String, use: (Pointer?) -> T): T {
        val made = PointerByReference()
        check(combase.getFunction("WindowsCreateString").invokeInt(arrayOf(WString(text), text.length, made)), "string")
        try { return use(made.value) } finally { combase.getFunction("WindowsDeleteString").invokeInt(arrayOf(made.value)) }
    }

    private val controls: Pointer

    // ---- an object with one method that Windows calls when a button is pressed

    private fun interface Query : Callback { fun callback(self: Pointer, id: Pointer, out: Pointer): Int }
    private fun interface Count : Callback { fun callback(self: Pointer): Int }
    private fun interface Pressed : Callback { fun callback(self: Pointer, sender: Pointer?, event: Pointer?): Int }

    private val known = listOf("00000000-0000-0000-C000-000000000046", "94EA2B94-E9CC-49E0-C0FF-EE64CA8F5B90", "0557E996-7B23-5BAE-AA81-EA0D671143A4")
        .map { id(it).getByteArray(0, 16) }
    private val query = Query { self, id, out ->
        val mine = known.any { it.contentEquals(id.getByteArray(0, 16)) }
        out.setPointer(0, if (mine) self else null)
        if (mine) 0 else 0x80004002.toInt()
    }
    // Lives as long as the app, so nothing has to be counted.
    private val count = Count { 1 }
    private val pressed = Pressed { _, _, event ->
        val button = Memory(4)
        runCatching { event!!.method(6, "button", button) }.onSuccess {
            when (button.getInt(0)) {
                0 -> commands.play()
                1, 2 -> commands.pause()
                6 -> commands.next()
                7 -> commands.previous()
            }
        }
        0
    }
    private val table = Memory(4L * Native.POINTER_SIZE).apply {
        listOf(query, count, count, pressed).forEachIndexed { i, c -> setPointer(i * Native.POINTER_SIZE.toLong(), CallbackReference.getFunctionPointer(c)) }
    }
    private val handler = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, table) }

    init {
        // Already set up differently on this thread is fine (RPC_E_CHANGED_MODE), so the answer is not checked.
        combase.getFunction("RoInitialize").invokeInt(arrayOf(1))
        val factory = PointerByReference()
        withString("Windows.Media.SystemMediaTransportControls") {
            check(combase.getFunction("RoGetActivationFactory").invokeInt(arrayOf(it, id("DDB0472D-C911-4A1F-86D9-DC3D71A95F5A"), factory)), "factory")
        }
        val made = PointerByReference()
        factory.value.method(6, "GetForWindow", Native.getComponentPointer(window), id("99FA3FF4-1742-42A6-902E-087D41F965EC"), made)
        factory.value.release()
        controls = made.value
        val on: Byte = 1
        for (slot in listOf(11, 13, 17, 25, 27)) controls.method(slot, "enable $slot", on)   // all, play, pause, previous, next
        controls.method(32, "ButtonPressed", handler, Memory(8))
    }

    private var shown: Pair<String, String>? = null

    override fun show(now: NowPlaying?) {
        controls.method(7, "status", if (now == null) 0 else if (now.playing) 3 else 4)
        val text = now?.let { it.title to it.artist }
        if (text == shown) return
        shown = text
        val display = controls.child(8, "display")
        try {
            if (text == null) display.method(16, "clear") else {
                display.method(7, "type", 1)
                val music = display.child(12, "music")
                withString(text.first) { music.method(7, "title", it) }
                withString(text.second) { music.method(11, "artist", it) }
                music.release()
            }
            display.method(17, "update")
        } finally {
            display.release()
        }
    }

    override fun close() { show(null); controls.method(11, "disable", 0.toByte()) }
}
