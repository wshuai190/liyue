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
        code=="403" -> tr("HTTP 403 · 来源拒绝媒体请求，未保存文件", "HTTP 403 · The source refused the request; nothing was saved")
        code=="429" -> tr("HTTP 429 · 来源限制请求频率，请稍后再试", "HTTP 429 · Too many requests to the source, try again later")
        code=="401" -> tr("HTTP 401 · 来源要求身份验证", "HTTP 401 · The source requires sign-in")
        code=="404" || code=="410" -> tr("HTTP $code · 来源文件已不可用", "HTTP $code · The source file is no longer available")
        code!=null -> tr("HTTP $code · 媒体请求未成功", "HTTP $code · The media request failed")
        "no space left" in s || "enospc" in s -> tr("设备存储空间不足", "Not enough storage space")
        "timed out" in s || "timeout" in s -> tr("连接超时，请检查网络", "Connection timed out, check your network")
        noHost.containsMatchIn(s) -> tr("域名解析失败，请检查网络", "Could not find the server, check your network")
        "certificate verify" in s || "sslhandshake" in s -> tr("安全连接验证失败", "Could not verify the secure connection")
        brokenLink.containsMatchIn(s) -> tr("网络连接被中断", "The connection was interrupted")
        "unable to download video data" in s -> tr("来源未返回媒体数据，未提供状态码", "The source returned no media and gave no status code")
        tooMany.containsMatchIn(s) -> tr("来源限制请求频率，请稍后再试", "Too many requests to the source, try again later")
        "private video" in s -> tr("这是私享视频，无法下载", "This video is private")
        "in your country" in s || "geo restrict" in s || "geo-restrict" in s -> tr("来源在当前地区不可用", "Not available in your region")
        "confirm your age" in s || "age-restricted" in s -> tr("来源有年龄限制，需要登录", "Age-restricted, sign-in required")
        "copyright" in s -> tr("因版权原因已下架", "Removed for copyright reasons")
        "video unavailable" in s || "not available" in s && "format" !in s || "has been removed" in s -> tr("来源内容已不可用", "No longer available at the source")
        "requested format is not available" in s || "no video formats" in s -> tr("来源没有可下载的音频", "The source has no downloadable audio")
        "unsupported url" in s -> tr("不支持这个链接", "This link is not supported")
        "postprocessing" in s || "ffmpeg" in s -> tr("转换 MP3 失败", "Could not convert to MP3")
        "could not create file" in s || "could not write file" in s -> tr("无法写入音乐文件夹", "Could not write to the music folder")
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
        "timed out" in s || "timeout" in s || "音频不完整" in s || "audio is incomplete" in s ||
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
