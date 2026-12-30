package com.wshuai.liyue.player

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Repairs tag text that was stored in a legacy Chinese encoding but read as Latin-1, which
 * turns "周杰伦" into "ÖÜ½ÜÂ×". Text that is already readable is returned unchanged.
 */
internal object TagText {

    private val han = Regex("\\p{IsHan}")

    /**
     * Returns [text] re-read as [charsetName] (for example "GBK" or "BIG5") when that is clearly
     * what it was: every character fits in one byte, at least two of them are in the upper half
     * (a single accented letter such as the ö in "Björk" is left alone), the bytes form a valid
     * sequence in that charset, and the result contains Chinese characters.
     */
    fun repair(text: String, charsetName: String): String {
        if (text.isEmpty() || text.any { it.code > 0xFF }) return text
        if (text.count { it.code >= 0x80 } < 2) return text
        val bytes = ByteArray(text.length) { text[it].code.toByte() }
        val decoded = try {
            Charset.forName(charsetName).newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: Exception) {
            return text
        }
        return if (han.containsMatchIn(decoded)) decoded else text
    }
}
