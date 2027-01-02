// Desktop stand-ins for the handful of Android classes used by the code shared with the Android app
// (see `sharedFiles` in build.gradle.kts). Each has only what that code calls.
@file:Suppress("unused", "UNUSED_PARAMETER", "PackageDirectoryMismatch")

package android.content

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** Where the app keeps its own files. */
open class Context {
    open val filesDir: File get() = error("no files directory")
    open val cacheDir: File get() = error("no cache directory")
    val applicationContext: Context get() = this

    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        stores.getOrPut(name) { SharedPreferences(File(File(filesDir, "settings").apply { mkdirs() }, "$name.json")) }

    private val stores = ConcurrentHashMap<String, SharedPreferences>()

    companion object { const val MODE_PRIVATE = 0 }
}

/** One small JSON file per name, written whole and swapped in, so a crash never leaves half a file. */
class SharedPreferences internal constructor(private val file: File) {
    fun interface OnSharedPreferenceChangeListener {
        fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?)
    }

    private val values = HashMap<String, Any>()
    private val listeners = LinkedHashSet<OnSharedPreferenceChangeListener>()

    init {
        if (file.exists()) try {
            val o = JSONObject(file.readText())
            for (k in o.keys()) values[k] = when (val v = o.get(k)) {
                is JSONArray -> (0 until v.length()).map { v.getString(it) }.toSet()
                else -> v
            }
        } catch (e: org.json.JSONException) {
            // Kept for a look instead of being overwritten by the next change.
            file.renameTo(File(file.path + ".damaged"))
        }
    }

    @Synchronized private fun raw(key: String): Any? = values[key]
    fun contains(key: String) = raw(key) != null
    val all: Map<String, Any> @Synchronized get() = HashMap(values)
    fun getString(key: String, default: String?): String? = raw(key) as? String ?: default
    fun getBoolean(key: String, default: Boolean): Boolean = raw(key) as? Boolean ?: default
    fun getInt(key: String, default: Int): Int = (raw(key) as? Number)?.toInt() ?: default
    fun getLong(key: String, default: Long): Long = (raw(key) as? Number)?.toLong() ?: default
    fun getFloat(key: String, default: Float): Float = (raw(key) as? Number)?.toFloat() ?: default
    fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        (raw(key) as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: default

    fun registerOnSharedPreferenceChangeListener(l: OnSharedPreferenceChangeListener) { synchronized(this) { listeners += l } }
    fun edit() = Editor()

    inner class Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private var clear = false
        fun putString(key: String, v: String?) = put(key, v)
        fun putBoolean(key: String, v: Boolean) = put(key, v)
        fun putInt(key: String, v: Int) = put(key, v)
        fun putLong(key: String, v: Long) = put(key, v)
        fun putFloat(key: String, v: Float) = put(key, v.toDouble())
        fun putStringSet(key: String, v: Set<String>?) = put(key, v?.toSet())
        fun remove(key: String) = put(key, null)
        fun clear(): Editor { clear = true; return this }
        private fun put(key: String, v: Any?): Editor { changes[key] = v; return this }

        fun apply() { change(); writer.execute { write() } }
        fun commit(): Boolean { change(); return write() }

        private fun change() {
            val told = synchronized(this@SharedPreferences) {
                if (clear) values.clear()
                changes.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
                listeners.toList()
            }
            told.forEach { l ->
                if (clear) l.onSharedPreferenceChanged(this@SharedPreferences, null)
                changes.keys.forEach { l.onSharedPreferenceChanged(this@SharedPreferences, it) }
            }
        }
    }

    private val disk = Any()
    private fun write(): Boolean = synchronized(disk) {
        try {
            val text = synchronized(this) { JSONObject(values.mapValues { (_, v) -> if (v is Set<*>) JSONArray(v) else v }).toString() }
            replaceFile(file, text.toByteArray())
            true
        } catch (e: java.io.IOException) {
            android.util.Log.w("Settings", "Could not save ${file.name}", e)
            false
        }
    }

    companion object {
        private val writer = Executors.newSingleThreadExecutor()
        /** Waits for changes that are still being written; called once when the app closes. */
        fun flush() { writer.shutdown(); writer.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS) }
    }
}

internal fun replaceFile(target: File, bytes: ByteArray) {
    val temp = File(target.path + ".new")
    // Not only handed to the system: a computer that loses its power must not be left with an empty file.
    temp.outputStream().use { it.write(bytes); it.fd.sync() }
    java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
}

object ContentUris {
    /** The library id of a music file. */
    fun parseId(uri: android.net.Uri): Long = com.wshuai.liyue.player.LocalLibrary.idOf(File(requireNotNull(uri.path)))
}
