package com.wshuai.liyue

private val httpStatus=Regex("""\bhttp(?: error| status(?: code)?|/\d(?:\.\d)?)?[: ]+(\d{3})\b""")
private fun httpCode(lower:String):String?=httpStatus.find(lower)?.groupValues?.get(1)
private val noHost=Regex("unknownhost|name resolution|failed to resolve|unable to resolve host|no address associated")
private val brokenLink=Regex("connection (?:was )?(?:reset|aborted|refused|closed)|connection abort|broken pipe|network is unreachable|" +
    "no route to host|failed to connect|remote end closed|unexpected end of stream|incomplete ?read|unexpected_eof")
private val tooMany=Regex("too many requests|rate-limited")

internal fun mediaError(raw:String):String?{
    val s=raw.lowercase()
    val code=httpCode(s)
    return when {
        code=="403" -> "HTTP 403 · 来源拒绝媒体请求，未保存文件"
        code=="429" -> "HTTP 429 · 来源限制请求频率，请稍后再试"
        code=="401" -> "HTTP 401 · 来源要求身份验证"
        code=="404" || code=="410" -> "HTTP $code · 来源文件已不可用"
        code!=null -> "HTTP $code · 媒体请求未成功"
        "no space left" in s || "enospc" in s -> "设备存储空间不足"
        "timed out" in s || "timeout" in s -> "连接超时，请检查网络"
        noHost.containsMatchIn(s) -> "域名解析失败，请检查网络"
        "certificate verify" in s || "sslhandshake" in s -> "安全连接验证失败"
        brokenLink.containsMatchIn(s) -> "网络连接被中断"
        "unable to download video data" in s -> "来源未返回媒体数据，未提供状态码"
        tooMany.containsMatchIn(s) -> "来源限制请求频率，请稍后再试"
        "private video" in s -> "这是私享视频，无法下载"
        "in your country" in s || "geo restrict" in s || "geo-restrict" in s -> "来源在当前地区不可用"
        "confirm your age" in s || "age-restricted" in s -> "来源有年龄限制，需要登录"
        "copyright" in s -> "因版权原因已下架"
        "video unavailable" in s || "not available" in s && "format" !in s || "has been removed" in s -> "来源内容已不可用"
        "requested format is not available" in s || "no video formats" in s -> "来源没有可下载的音频"
        "unsupported url" in s -> "不支持这个链接"
        "postprocessing" in s || "ffmpeg" in s -> "转换 MP3 失败"
        "could not create file" in s || "could not write file" in s -> "无法写入音乐文件夹"
        else -> null
    }
}

internal enum class FailureKind { TRANSIENT, FORBIDDEN, RATE_LIMITED, PERMANENT }

/** What sort of failure an exception text (yt-dlp output or a Java exception) describes. */
internal fun failureKind(raw:String):FailureKind{
    val s=raw.lowercase()
    val code=httpCode(s)
    return when {
        code=="429" -> FailureKind.RATE_LIMITED
        YouTubeCookies.isBotCheck(raw) -> FailureKind.PERMANENT
        code=="403" -> FailureKind.FORBIDDEN
        code=="408" || code?.startsWith("5")==true -> FailureKind.TRANSIENT
        code!=null -> FailureKind.PERMANENT
        "no space left" in s || "enospc" in s -> FailureKind.PERMANENT
        tooMany.containsMatchIn(s) -> FailureKind.RATE_LIMITED
        "timed out" in s || "timeout" in s || "音频不完整" in s ||
            noHost.containsMatchIn(s) || brokenLink.containsMatchIn(s) -> FailureKind.TRANSIENT
        else -> FailureKind.PERMANENT
    }
}

/** Wait [waitMs] and try again; with [pauseQueue] nothing else may start meanwhile either. */
internal data class RetryStep(val waitMs:Long,val pauseQueue:Boolean=false)

private val transientWaits=listOf(5_000L,20_000L,60_000L)
private const val FORBIDDEN_WAIT=8_000L
private const val RATE_LIMIT_WAIT=5*60_000L
private const val RATE_LIMIT_RETRIES=3

/** What to do after a failure of [kind], given the [earlier] failures of the same download; null = give up. */
internal fun retryStep(kind:FailureKind,earlier:List<FailureKind>):RetryStep?{
    val before=earlier.count{it==kind}
    return when(kind){
        FailureKind.TRANSIENT -> transientWaits.getOrNull(before)?.let{RetryStep(it)}
        FailureKind.FORBIDDEN -> if(before==0) RetryStep(FORBIDDEN_WAIT) else null
        FailureKind.RATE_LIMITED -> if(before<RATE_LIMIT_RETRIES) RetryStep(RATE_LIMIT_WAIT,pauseQueue=true) else null
        FailureKind.PERMANENT -> null
    }
}
