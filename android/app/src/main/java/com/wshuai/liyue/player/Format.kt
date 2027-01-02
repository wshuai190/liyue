package com.wshuai.liyue.player

import java.util.Locale
import kotlin.math.roundToInt

/** "48.2 MB" for a library total. Pure, so it can be unit-tested. */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = bytes / 1024.0
    if (kb < 1024) return "${kb.roundToInt()} KB"
    val mb = kb / 1024
    if (mb < 1024) return if (mb < 10) String.format(Locale.US, "%.1f MB", mb) else "${mb.roundToInt()} MB"
    return String.format(Locale.US, "%.1f GB", mb / 1024)
}

/**
 * A loose filename key used to tell whether a search result is already on the phone.
 * "Daft Punk - Get Lucky.mp3" -> "daft punk get lucky".
 */
fun libraryKey(text: String): String =
    localSearchKey(text.replace(audioExtension, ""))
        .replace(otherSigns, " ")
        .trim()

// Letters and digits of every script count: with ASCII only, every Chinese title had the same
// empty key and all of them looked "already downloaded".
private val otherSigns = Regex("[^\\p{L}\\p{N}]+")
private val audioExtension = Regex("(?i)\\.(mp3|m4a|flac|ogg|opus|wav|aac)$")

/**
 * Every key a library file can be found by: its title tag, and "Artist - Title"
 * for Spotify downloads (which are saved with that name).
 */
fun libraryKeys(title: String, artist: String): Set<String> = buildSet {
    libraryKey(title).takeIf { it.isNotEmpty() }?.let(::add)
    if (artist.isNotBlank()) add(libraryKey("$artist - $title"))
}
