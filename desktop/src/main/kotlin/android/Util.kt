@file:Suppress("PackageDirectoryMismatch")

package android.util

import android.content.replaceFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException

object Log {
    fun i(tag: String, text: String) { println("I/$tag: $text") }
    fun w(tag: String, text: String, e: Throwable? = null) { System.err.println("W/$tag: $text" + (e?.let { " ($it)" } ?: "")) }
}

object Base64 {
    const val NO_WRAP = 2
    @Suppress("UNUSED_PARAMETER")
    fun encodeToString(data: ByteArray, flags: Int): String = java.util.Base64.getEncoder().encodeToString(data)
    @Suppress("UNUSED_PARAMETER")
    fun decode(text: String, flags: Int): ByteArray = java.util.Base64.getDecoder().decode(text)
}

class LruCache<K : Any, V : Any>(private val max: Int) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>) = size > max
    }
    @Synchronized fun get(key: K): V? = map[key]
    @Synchronized fun put(key: K, value: V) { map[key] = value }
    @Synchronized fun evictAll() = map.clear()
}

/** A file that is only replaced once its new content is complete. */
class AtomicFile(val baseFile: File) {
    class Pending : ByteArrayOutputStream()
    fun readFully(): ByteArray = if (baseFile.exists()) baseFile.readBytes() else throw FileNotFoundException(baseFile.path)
    fun startWrite() = Pending()
    fun finishWrite(out: Pending) = replaceFile(baseFile, out.toByteArray())
    fun failWrite(@Suppress("UNUSED_PARAMETER") out: Pending) = Unit
}
