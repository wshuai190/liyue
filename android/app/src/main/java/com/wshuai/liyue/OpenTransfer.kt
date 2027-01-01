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
    if (expected != null) require(expected in 1..MAX_OPEN_BYTES) { tr("文件大小超出范围", "File size out of range") }
    if (catalogSize != null && headerSize != null) {
        check(catalogSize == headerSize) { tr("来源文件大小已变，重新搜索后再试", "The source file changed, search again") }
    }
    var written = 0L
    var last = -2
    val buffer = ByteArray(65536)
    while (true) {
        if (cancelled()) throw CancellationException()
        val count = input.read(buffer)
        if (count < 0) break
        written += count
        check(written <= (expected ?: MAX_OPEN_BYTES)) { tr("音频超出预计大小", "Audio is larger than expected") }
        output.write(buffer, 0, count)
        val percent = expected?.let { (written * 100 / it).coerceAtMost(99).toInt() } ?: -1
        if (last != percent) {
            progress(percent.toFloat(), if (percent < 0) tr("保存中…", "Saving…") else tr("保存中 $percent%", "Saving $percent%"))
            last = percent
        }
    }
    check(written > 0 && (expected == null || written == expected)) { tr("音频不完整，未保存", "Audio is incomplete, not saved") }
}
