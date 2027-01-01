@file:Suppress("PackageDirectoryMismatch")

package android.net

import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** An address as text, with the few parts that are asked for. */
class Uri private constructor(private val text: String) {
    private val parsed by lazy { runCatching { URI(text) }.getOrNull() }
    val scheme: String? get() = parsed?.scheme
    val host: String? get() = parsed?.host
    val path: String? get() = parsed?.path
    fun getQueryParameter(key: String): String? = parsed?.rawQuery?.split('&')
        ?.firstOrNull { it.substringBefore('=') == key }?.substringAfter('=', "")?.let { URLDecoder.decode(it, "UTF-8") }

    override fun toString() = text
    override fun equals(other: Any?) = other is Uri && other.text == text
    override fun hashCode() = text.hashCode()

    class Builder {
        private var scheme = ""
        private var authority = ""
        private val query = mutableListOf<String>()
        fun scheme(s: String) = apply { scheme = s }
        fun authority(a: String) = apply { authority = a }
        fun appendQueryParameter(k: String, v: String) = apply { query += "$k=" + URLEncoder.encode(v, "UTF-8") }
        fun build() = Uri("$scheme://$authority" + if (query.isEmpty()) "" else "?" + query.joinToString("&"))
    }

    companion object {
        fun parse(s: String) = Uri(s)
        fun fromFile(f: File) = Uri(f.absoluteFile.toURI().toString())
    }
}
