package com.wshuai.liyue.player
import org.junit.Test
import org.junit.Assert.assertEquals
class MixTest {
    @Test fun affinity() {
        assertEquals(listOf(5L,3L,2L,4L,1L),rankMix(listOf(1,2,3,4,5),
            mapOf(1L to "A",2L to "B",3L to "A",5L to "A"),setOf(5L),listOf(1L)))
    }
    @Test fun cold() {
        assertEquals(listOf(9L,7L,8L),rankMix(listOf(9,7,9,8),
            mapOf(7L to "  ",8L to "X"),emptySet(),emptyList()))
    }
    @Test fun tags() {
        assertEquals("周杰伦",TagText.repair("ÖÜ½ÜÂ×","GBK"))
        assertEquals("Björk",TagText.repair("Björk","GBK"))
        assertEquals("周杰倫",TagText.repair("周杰倫","GBK"))
        assertEquals("Café Müller",TagText.repair("Café Müller","GBK"))
        assertEquals("",TagText.repair("","GBK"))
        assertEquals("abc",TagText.repair("abc","GBK"))
        assertEquals("ÖÜ½ÜÂ×",TagText.repair("ÖÜ½ÜÂ×","NO-SUCH-CHARSET"))
    }
    @Test fun hour(){assertEquals("01:03:05",LakeTime.formatTime(3785000))}
}
