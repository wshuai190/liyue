package com.wshuai.liyue

import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException

internal const val MAX_OPEN_BYTES=80_000_000L

internal fun copyOpenAudio(
    input: InputStream, output: OutputStream,
    catalogSize: Long?, headerSize: Long?,
    cancelled: () -> Boolean, progress: (Float, String) -> Unit
) {
    val expected = catalogSize ?: headerSize
    if (expected != null) require(expected in 1..MAX_OPEN_BYTES) { "文件大小超出范围" }
    if (catalogSize != null && headerSize != null) {
        check(catalogSize == headerSize) { "来源文件大小已变，重新搜索后再试" }
    }
    var written = 0L
    var last = -2
    val buffer = ByteArray(65536)
    while (true) {
        if (cancelled()) throw CancellationException()
        val count = input.read(buffer)
        if (count < 0) break
        written += count
        check(written <= (expected ?: MAX_OPEN_BYTES)) { "音频超出预计大小" }
        output.write(buffer, 0, count)
        val percent = expected?.let { (written * 100 / it).coerceAtMost(99).toInt() } ?: -1
        if (last != percent) {
            progress(percent.toFloat(), if (percent < 0) "保存中…" else "保存中 $percent%")
            last = percent
        }
    }
    check(written > 0 && (expected == null || written == expected)) { "音频不完整，未保存" }
}
