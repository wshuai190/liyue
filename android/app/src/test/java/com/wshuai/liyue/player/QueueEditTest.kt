package com.wshuai.liyue.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueEditTest {

    @Test fun anythingButThePlayingItemCanBeRemoved() {
        assertTrue(canRemoveFromQueue(index = 0, current = 1, count = 3))
        assertTrue(canRemoveFromQueue(index = 2, current = 1, count = 3))
        assertFalse(canRemoveFromQueue(index = 1, current = 1, count = 3))
    }

    @Test fun staleIndicesAreNotRemoved() {
        assertFalse(canRemoveFromQueue(index = 3, current = 1, count = 3))
        assertFalse(canRemoveFromQueue(index = -1, current = 1, count = 3))
        assertFalse(canRemoveFromQueue(index = 0, current = 0, count = 0))
    }

    @Test fun movesStopAtBothEnds() {
        assertEquals(0, queueMoveTarget(from = 1, delta = -1, count = 3))
        assertEquals(2, queueMoveTarget(from = 1, delta = 1, count = 3))
        assertNull(queueMoveTarget(from = 0, delta = -1, count = 3))
        assertNull(queueMoveTarget(from = 2, delta = 1, count = 3))
    }

    @Test fun pointlessOrStaleMovesAreRejected() {
        assertNull(queueMoveTarget(from = 1, delta = 0, count = 3))
        assertNull(queueMoveTarget(from = 3, delta = -1, count = 3))
        assertNull(queueMoveTarget(from = -1, delta = 1, count = 3))
    }

    @Test fun shuffledOrderSplitsAroundTheCurrentItem() {
        assertEquals(listOf(3, 0) to listOf(1, 4), splitAroundCurrent(listOf(3, 0, 2, 1, 4), current = 2))
        assertEquals(emptyList<Int>() to listOf(0), splitAroundCurrent(listOf(1, 0), current = 1))
        assertEquals(listOf(1) to emptyList<Int>(), splitAroundCurrent(listOf(1, 0), current = 0))
    }
}
