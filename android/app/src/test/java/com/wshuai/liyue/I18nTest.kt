package com.wshuai.liyue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nTest {
    @Test fun explicitChoiceWins() {
        assertTrue(I18n.resolve(I18n.ENGLISH, "zh"))
        assertFalse(I18n.resolve(I18n.CHINESE, "en"))
    }

    @Test fun systemLanguageDecidesOtherwise() {
        assertFalse(I18n.resolve(I18n.SYSTEM, "zh"))
        assertFalse(I18n.resolve(I18n.SYSTEM, "ZH"))
        assertTrue(I18n.resolve(I18n.SYSTEM, "en"))
        assertTrue(I18n.resolve(I18n.SYSTEM, "fr"))
        assertTrue(I18n.resolve("unknown", "en"))
    }

    @Test fun chineseUntilInitialised() {
        assertEquals("搜索", tr("搜索", "Search"))
    }
}
