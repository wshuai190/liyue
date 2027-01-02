package com.wshuai.liyue.player

import java.text.Normalizer
import java.util.Locale

internal fun localSearchKey(text: String): String =
    toSimplified(Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT))
        .replace("周杰倫", "周杰伦").replace("劉宇寧", "刘宇宁")
        .replace("讓酒", "让酒").replace("凡人修仙傳", "凡人修仙传")
        .replace("動畫", "动画").replace("王錚亮", "王铮亮")
        .replace("jay chou", "周杰伦").replace("yuning liu", "刘宇宁")
        .replace("原声带", "ost").replace("原聲帶", "ost")

// Compiling a pattern takes longer on a phone than using it, above all one with \\p classes: a pattern that is
// needed for every song of a library must be compiled once, outside the function that uses it.
internal val SPACES = Regex("\\s+")
/** Everything between the words of a name. */
internal val SEPARATORS = Regex("[\\s\\p{P}\\p{S}]+")

internal fun libraryTerms(query: String) = localSearchKey(query).split(SPACES).filter(String::isNotBlank)
