package com.wshuai.liyue.player

import com.wshuai.liyue.ui.dropIndex
import com.wshuai.liyue.ui.edgeScroll
import com.wshuai.liyue.ui.indexAfterMove
import com.wshuai.liyue.ui.moveRow
import com.wshuai.liyue.ui.nextSpeed
import com.wshuai.liyue.ui.queueKeys
import com.wshuai.liyue.ui.realMove
import com.wshuai.liyue.ui.remainingLabel
import com.wshuai.liyue.ui.remainingMs
import com.wshuai.liyue.ui.rowShift
import com.wshuai.liyue.ui.playbackSpeedLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueReorderTest {

    private fun rows(vararg ids: String) = ids.mapIndexed { i, id -> QueueEntry(i, id, "t$id", "") }

    @Test fun aRowTakesAPlaceOnceItCoversHalfOfIt() {
        val h = { _: Int -> 100 }
        assertEquals(1, dropIndex(1, 0f, 5, h))
        assertEquals(1, dropIndex(1, 50f, 5, h))
        assertEquals(2, dropIndex(1, 51f, 5, h))
        assertEquals(3, dropIndex(1, 151f, 5, h))
        assertEquals(1, dropIndex(1, -50f, 5, h))
        assertEquals(0, dropIndex(1, -51f, 5, h))
    }

    @Test fun dropsStayInsideTheQueue() {
        val h = { _: Int -> 100 }
        assertEquals(4, dropIndex(1, 9_999f, 5, h))
        assertEquals(0, dropIndex(3, -9_999f, 5, h))
        assertEquals(7, dropIndex(7, 100f, 5, h))
    }

    @Test fun rowsOfDifferentHeightsCount() {
        val heights = listOf(100, 40, 200)
        assertEquals(1, dropIndex(0, 139f, 3) { heights[it] })
        assertEquals(2, dropIndex(0, 141f, 3) { heights[it] })
    }

    @Test fun onlyRowsOnTheWayStepAside() {
        assertEquals(listOf(0, 0, -10, -10, 0), (0..4).map { rowShift(it, from = 1, to = 3, height = 10) })
        assertEquals(listOf(0, 10, 10, 0, 0), (0..4).map { rowShift(it, from = 3, to = 1, height = 10) })
        assertEquals(listOf(0, 0, 0), (0..2).map { rowShift(it, from = 1, to = 1, height = 10) })
    }

    @Test fun displayPositionsBecomePlayerIndices() {
        val shown = listOf(QueueEntry(4, "a", "", ""), QueueEntry(0, "b", "", ""), QueueEntry(2, "c", "", ""))
        assertEquals(4 to 2, realMove(shown, 0, 2))
        assertNull(realMove(shown, 1, 1))
        assertNull(realMove(shown, 0, 3))
    }

    @Test fun movedRowsAreRenumbered() {
        val moved = moveRow(rows("a", "b", "c", "d"), 0, 2)
        assertEquals(listOf("b", "c", "a", "d"), moved.map { it.mediaId })
        assertEquals(listOf(0, 1, 2, 3), moved.map { it.index })
        assertEquals(rows("a", "b"), moveRow(rows("a", "b"), 0, 5))
    }

    @Test fun theCurrentSongIsFollowed() {
        val before = rows("a", "b", "c", "d", "e")
        for (from in before.indices) for (to in before.indices) for (current in before.indices)
            assertEquals(before[current].mediaId, moveRow(before, from, to)[indexAfterMove(current, from, to)].mediaId)
    }

    @Test fun keysAreUniqueAndFollowTheSong() {
        val keys = queueKeys(listOf("1", "2", "1", "1"))
        assertEquals(4, keys.toSet().size)
        assertEquals(queueKeys(listOf("1", "2", "3")).toSet(), queueKeys(listOf("3", "1", "2")).toSet())
    }

    @Test fun theListScrollsOnlyWhenTheRowSticksOut() {
        assertEquals(0f, edgeScroll(0f, 50f, 0f, 500f, 20f), 0f)
        assertEquals(-2f, edgeScroll(-10f, 40f, 0f, 500f, 20f), 0.001f)
        assertEquals(20f, edgeScroll(900f, 950f, 0f, 500f, 20f), 0f)
        assertTrue(edgeScroll(-900f, -850f, 0f, 500f, 20f) == -20f)
    }

    @Test fun remainingTimeNeedsEveryDuration() {
        assertEquals(360_000L, remainingMs(60_000, listOf(100_000L, 200_000L)))
        assertEquals(180_000L, remainingMs(60_000, listOf(100_000L, 200_000L), speed = 2f))
        assertNull(remainingMs(60_000, listOf(100_000L, null)))
        assertNull(remainingMs(60_000, listOf(0L)))
        assertNull(remainingMs(null, emptyList()))
    }

    @Test fun remainingLabels() {
        assertEquals("还剩 3 首", remainingLabel(3, null))
        assertEquals("还剩 3 首 · 约 12 分钟", remainingLabel(3, 12 * 60_000L))
        assertEquals("还剩 30 首 · 约 2 小时", remainingLabel(30, 120 * 60_000L))
        assertEquals("还剩 30 首 · 约 2 小时 5 分钟", remainingLabel(30, 125 * 60_000L))
        assertEquals("后面没有歌了 · 约 1 分钟", remainingLabel(0, 5_000L))
    }

    @Test fun speedsCycle() {
        assertEquals(listOf(1.25f, 1.5f, 2f, 0.75f, 1f), generateSequence(nextSpeed(1f)) { nextSpeed(it) }.take(5).toList())
        assertEquals(1f, nextSpeed(0.6f), 0f)
        assertEquals("1.25x", playbackSpeedLabel(1.25f))
        assertEquals("1.5x", playbackSpeedLabel(1.5f))
        assertEquals("2x", playbackSpeedLabel(2f))
    }
}
