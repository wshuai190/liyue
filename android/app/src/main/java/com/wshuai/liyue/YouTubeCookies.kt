package com.wshuai.liyue

object YouTubeCookies {
    private val BOT_CHECK = listOf("confirm you", "not a bot", "--cookies", "sign in to confirm")

    fun isBotCheck(message: String?): Boolean =
        message != null && BOT_CHECK.any { message.contains(it, ignoreCase = true) }

    /** Turns a yt-dlp failure into one short line for the UI. */
    fun friendlyError(e: Throwable): String {
        val raw = e.message ?: e.javaClass.simpleName
        mediaError(raw)?.let { return it }
        if (isBotCheck(raw)) return tr("服务要求登录，个人版不保存账号凭据。", "The service asks for sign-in, which this app does not support.")
        return raw.lineSequence().firstOrNull { it.contains("ERROR") }?.removePrefix("ERROR: ")
            ?: raw
    }
}
