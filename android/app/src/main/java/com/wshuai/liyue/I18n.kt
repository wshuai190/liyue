package com.wshuai.liyue

import android.content.Context
import java.util.Locale

/**
 * The app's two languages. Text is written in place as `tr("中文", "English")`; which one is shown
 * follows the system language unless the user picked one in settings.
 */
object I18n {
    const val SYSTEM = "system"
    const val CHINESE = "zh"
    const val ENGLISH = "en"

    /** True when the interface is in English. Chinese until [init] runs, which also suits unit tests. */
    @Volatile var english = false
        private set

    fun init(ctx: Context) { english = resolve(mode(ctx), Locale.getDefault().language) }

    fun mode(ctx: Context): String =
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("language", SYSTEM) ?: SYSTEM

    /** Saves the choice and applies it; the caller recreates the screen so every text is rebuilt. */
    fun setMode(ctx: Context, mode: String) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("language", mode).apply()
        init(ctx)
    }

    /** English for an explicit choice, or for any system language other than Chinese. */
    internal fun resolve(mode: String, systemLanguage: String): Boolean = when (mode) {
        ENGLISH -> true
        CHINESE -> false
        else -> !systemLanguage.startsWith("zh", ignoreCase = true)
    }
}

/** [zh] or [en], by the current interface language. */
fun tr(zh: String, en: String): String = if (I18n.english) en else zh

/**
 * How a name that the app uses internally (a category, a version kind, a group) is shown. These stay
 * Chinese in the code and in saved data, so matching never depends on the interface language.
 */
fun label(key: String): String {
    if (!I18n.english) return key
    KEY_PREFIXES.forEach { (zh, en) -> if (key.startsWith(zh)) return en + key.removePrefix(zh) }
    return KEY_NAMES[key] ?: key
}

private val KEY_PREFIXES = listOf("作品 · " to "Work · ", "歌手 · " to "Artist · ")

private val KEY_NAMES = mapOf(
    "影视原声" to "Soundtracks", "古风国乐" to "Traditional", "戏曲" to "Opera", "现场" to "Live",
    "翻唱" to "Cover", "纯音乐" to "Instrumental", "自然白噪" to "Nature sounds", "其他" to "Other",
    "开放音频" to "Open audio", "伴奏" to "Karaoke", "合集" to "Compilation", "改编" to "Remix",
    "歌词" to "Lyrics", "许可存疑" to "Licence unverified", "公有领域" to "Public domain", "未知歌手" to "Unknown artist",
    "未知专辑" to "Unknown album", "根目录" to "Root folder", "新歌单" to "New playlist",
)
