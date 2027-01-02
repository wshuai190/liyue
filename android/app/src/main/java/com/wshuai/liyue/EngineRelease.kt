package com.wshuai.liyue

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.Request
import org.json.JSONObject

/** The official releases of yt-dlp. */
internal object EngineRelease {
    private const val LATEST = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
    private val http by lazy { Http.base.newBuilder().callTimeout(10, TimeUnit.MINUTES).build() }
    private val version = Regex("""\d{4}\.\d{2}\.\d{2}(\.\d+)?""")

    private fun <T> get(url: String, read: (InputStream) -> T): T =
        http.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
            read(it.body!!.byteStream())
        }

    /** The latest version if it is newer than [current], else null. Blocking. */
    fun newer(current: String): String? =
        JSONObject(get(LATEST) { it.reader().readText() }).getString("tag_name").takeIf { version.matches(it) && it > current }

    /** Downloads [name] of release [tag] to [file], and only leaves it there if it is what the release says it is. Blocking. */
    fun fetch(tag: String, name: String, file: File) {
        val base = "https://github.com/yt-dlp/yt-dlp/releases/download/$tag"
        val expected = checksum(get("$base/SHA2-256SUMS") { it.reader().readText() }, name) ?: throw IOException("no checksum for $name")
        var right = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            get("$base/$name") { input -> java.security.DigestOutputStream(file.outputStream(), digest).use { input.copyTo(it) } }
            right = digest.digest().joinToString("") { "%02x".format(it) } == expected
            if (!right) throw IOException("checksum mismatch")
        } finally {
            if (!right) file.delete()
        }
    }

    /** The hash of [name] in a `SHA2-256SUMS` file. */
    internal fun checksum(sums: String, name: String): String? =
        sums.lineSequence().map { it.trim().split(com.wshuai.liyue.player.SPACES) }.firstOrNull { it.size == 2 && it[1] == name }?.get(0)
}
