package com.wshuai.liyue.player

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class LibraryFilterTest {
    private fun matches(input: String, title: String) =
        libraryTerms(input).all { it in localSearchKey(title) }

    @Test fun aliases() {
        assertTrue(matches("周杰伦 晴天", "晴天 Jay Chou"))
        assertTrue(matches("  劉宇寧   讓酒", "让酒 刘宇宁"))
        assertTrue(matches("Yuning Liu", "摩登兄弟劉宇寧"))
        assertTrue(matches("凡人修仙传 OST", "凡人修仙傳 動畫原聲帶"))
        assertTrue(matches("ＡＢＣ", "abc"))
        assertTrue(matches("   ", "任意曲目"))
        assertFalse(matches("周杰伦 晴天", "周杰伦 七里香"))
    }
}
