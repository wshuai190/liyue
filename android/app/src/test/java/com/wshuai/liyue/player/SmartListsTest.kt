package com.wshuai.liyue.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartListsTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1000 * day
    private val library = listOf("a", "b", "c", "d").map { TrackRef(it, "x", 200_000) }
    private val added = listOf(10L, 40L, 20L, 30L)
    private fun play(title: String, daysAgo: Long, ms: Long = 60_000) =
        PlayEvent(TrackRef(title, "x", 201_000), now - daysAgo * day, ms, false)

    @Test fun listsFollowTheHistory() {
        val lists = smartLists(library, added, listOf(
            play("a", 50), play("a", 45), play("a", 40), play("b", 2), play("b", 1), play("c", 3), play("d", 1, ms = 4_000),
        ), now)
        assertEquals(listOf(1, 3, 2, 0), lists[SmartKind.ADDED])
        assertEquals(listOf(0, 1, 2), lists[SmartKind.MOST])
        assertEquals(listOf(1, 2, 0), lists[SmartKind.RECENT])
        assertEquals(listOf(0), lists[SmartKind.FORGOTTEN])
        assertEquals("a short skip is not a listen", listOf(3), lists[SmartKind.NEVER])
    }

    @Test fun secondCopyIsHeardButListedOnce() {
        val lists = smartLists(listOf(library[0], library[0]), listOf(1, 2), listOf(play("a", 1)), now)
        assertEquals(1, lists.getValue(SmartKind.MOST).size)
        assertTrue(lists.getValue(SmartKind.NEVER).isEmpty())
    }

    @Test fun removedSongsAndEmptyLibraryAreFine() {
        assertTrue(smartLists(emptyList(), emptyList(), listOf(play("a", 1)), now).values.all { it.isEmpty() })
        assertEquals(listOf(1, 3, 2, 0), smartLists(library, added, listOf(play("gone", 1)), now)[SmartKind.NEVER])
    }
}
