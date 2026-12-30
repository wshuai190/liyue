package com.wshuai.liyue.player

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The favourite songs, shared by every screen: a set of track URI strings in the same
 * preference the library and the backup use. Loaded on first use.
 */
object Favourites {
    private const val FILE = "local_music"
    private const val KEY = "stars"

    private val _stars = MutableStateFlow<Set<String>>(emptySet())
    private var prefs: SharedPreferences? = null

    // Preferences only keep a weak reference to their listeners, so this must stay a field.
    // The key is null when the whole file was cleared.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key == null || key == KEY) _stars.value = read(p)
    }

    /** The favourites as a live value; also follows changes written straight to the preference. */
    fun stars(ctx: Context): StateFlow<Set<String>> {
        open(ctx)
        return _stars.asStateFlow()
    }

    fun isStarred(ctx: Context, uri: String): Boolean = uri in stars(ctx).value

    /** Adds or removes [uri]; returns whether it is a favourite now. */
    @Synchronized
    fun toggle(ctx: Context, uri: String): Boolean {
        val p = open(ctx)
        val now = read(p)
        val next = if (uri in now) now - uri else now + uri
        p.edit().putStringSet(KEY, next).apply()
        _stars.value = next
        return uri in next
    }

    @Synchronized
    private fun open(ctx: Context): SharedPreferences = prefs
        ?: ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).also {
            prefs = it
            it.registerOnSharedPreferenceChangeListener(listener)
            _stars.value = read(it)
        }

    // Copied, because the set that preferences return must not be kept or changed.
    private fun read(p: SharedPreferences): Set<String> = p.getStringSet(KEY, null).orEmpty().toSet()
}
