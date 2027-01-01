package com.wshuai.liyue

object YouTubeCookies {
    private val BOT_CHECK = listOf("confirm you", "not a bot", "--cookies", "sign in to confirm")

    fun isBotCheck(message: String?): Boolean =
        message != null && BOT_CHECK.any { message.contains(it, ignoreCase = true) }

    /** Turns a yt-dlp failure into one short line for the UI. */
    fun friendlyError(e: Throwable): String {
        val raw = e.message ?: e.javaClass.simpleName
        mediaError(raw)?.let { return it }
        if (isBotCheck(raw)) return tr("YouTube 暂时不让当前网络播放，别处也没找到同一首。换个网络（比如手机流量）或换一条结果试试。",
            "YouTube is refusing this network for now, and the song was not found elsewhere. Try another network, such as mobile data, or another result.")
        return raw.lineSequence().firstOrNull { it.contains("ERROR") }?.removePrefix("ERROR: ")
            ?: raw
    }
}
