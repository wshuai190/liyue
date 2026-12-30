package com.wshuai.liyue.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEffectsTest {

    @Test fun curvePointsAreExact() =
        assertEquals(listOf(600, 0), EqMath.levelsFor(listOf(100 to 6f, 1000 to 0f), listOf(100, 1000)))

    @Test fun interpolatesOverLogFrequency() =
        // 1000 Hz is the geometric middle of 100 and 10000.
        assertEquals(listOf(300), EqMath.levelsFor(listOf(100 to 6f, 10000 to 0f), listOf(1000)))

    @Test fun holdsTheEndsOutsideTheCurve() =
        assertEquals(listOf(600, -200), EqMath.levelsFor(listOf(100 to 6f, 1000 to -2f), listOf(20, 16000)))

    @Test fun emptyCurveIsFlat() = assertEquals(listOf(0, 0), EqMath.levelsFor(emptyList(), listOf(60, 1000)))

    @Test fun flatPresetIsZeroEverywhere() =
        assertEquals(List(5) { 0 }, EqMath.levelsFor(EqMath.curves.getValue("平直"), listOf(60, 230, 910, 3600, 14000)))

    @Test fun curvesAreSortedByFrequency() = EqMath.curves.forEach { (name, curve) ->
        assertTrue(name, curve.zipWithNext().all { (a, b) -> a.first < b.first })
    }

    @Test fun clampsToTheDeviceRange() {
        assertEquals(1500, EqMath.clamp(2000, -1500, 1500))
        assertEquals(-1500, EqMath.clamp(-2000, -1500, 1500))
        assertEquals(250, EqMath.clamp(250, -1500, 1500))
    }

    @Test fun levelsSurviveSaving() {
        val levels = listOf(300, 0, -150, 50, 1500)
        assertEquals(levels, EqMath.decodeLevels(EqMath.encodeLevels(levels), 5))
    }

    @Test fun badSavedLevelsAreRejected() {
        assertNull(EqMath.decodeLevels(null, 5))
        assertNull(EqMath.decodeLevels("", 5))
        assertNull(EqMath.decodeLevels("1,2,3", 5))
        assertNull(EqMath.decodeLevels("1,x,3", 3))
        assertNull(EqMath.decodeLevels("1,x,3", 2))
    }

    @Test fun frequencyLabels() {
        assertEquals("60 Hz", EqMath.frequencyLabel(60))
        assertEquals("910 Hz", EqMath.frequencyLabel(910))
        assertEquals("1 kHz", EqMath.frequencyLabel(1000))
        assertEquals("3.6 kHz", EqMath.frequencyLabel(3600))
        assertEquals("14 kHz", EqMath.frequencyLabel(14000))
    }

    @Test fun decibelLabels() {
        assertEquals("0 dB", EqMath.decibelLabel(0))
        assertEquals("+3 dB", EqMath.decibelLabel(300))
        assertEquals("-1.5 dB", EqMath.decibelLabel(-150))
        assertEquals("-0.5 dB", EqMath.decibelLabel(-50))
    }

    @Test fun devicePresetsNamedLikeOursAreMarked() {
        assertEquals("摇滚（系统）", EqMath.deviceName("Rock"))
        assertEquals("爵士", EqMath.deviceName("Jazz"))
        assertEquals("Dolby", EqMath.deviceName("Dolby"))
    }
}
