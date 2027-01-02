package com.wshuai.liyue.ui

import com.wshuai.liyue.DlState
import com.wshuai.liyue.ui.SongAction.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongMenuTest {
    @Test fun aFileOnThePhone() = assertEquals(
        setOf(NEXT, QUEUE, PLAYLIST, FAVOURITE, TAGS, SHARE_FILE, DELETE, ARTIST, SELECT),
        actionsFor(local = true, page = false, streams = false, artist = true, selects = true, video = false))

    @Test fun anOnlineSong() = assertEquals(
        setOf(PLAY, NEXT, QUEUE, DOWNLOAD, VIDEO, ARTIST, COPY_LINK, SHARE_LINK, PAGE, SELECT),
        actionsFor(local = false, page = true, streams = true, artist = true, selects = true))

    @Test fun aNameFromAChartCanOnlyBeLookedForOrFetched() = assertEquals(
        setOf(DOWNLOAD, VIDEO, SONG, ARTIST), actionsFor(local = false, page = false, streams = false, artist = true))

    @Test fun anOpenFileIsNotStreamed() {
        val a = actionsFor(local = false, page = true, streams = false, artist = false, plays = true, video = false)
        assertTrue(PLAY in a && DOWNLOAD in a)
        assertFalse(NEXT in a || QUEUE in a || VIDEO in a)
    }

    @Test fun whatPlaysIsNotQueuedAgain() {
        for (place in listOf(Place.QUEUE, Place.PLAYING)) for (local in listOf(true, false)) {
            val a = actionsFor(local, page = !local, streams = !local, artist = true, place = place)
            assertFalse("$place $local", PLAY in a || NEXT in a || QUEUE in a)
        }
    }

    @Test fun tasks() {
        fun task(state: DlState, local: Boolean = false, plays: Boolean = false) = actionsFor(local, page = true, streams = true, artist = true, task = state, plays = plays)
        for (s in listOf(DlState.QUEUED, DlState.RUNNING)) task(s).let { assertTrue(CANCEL in it && PLAY in it); assertFalse(RETRY in it || REMOVE in it || DOWNLOAD in it || VIDEO in it) }
        for (s in listOf(DlState.FAILED, DlState.CANCELLED, DlState.INTERRUPTED)) task(s).let { assertTrue(RETRY in it && REMOVE in it && VIDEO in it); assertFalse(CANCEL in it || DOWNLOAD in it) }
        task(DlState.DONE, local = true, plays = true).let { assertTrue(PLAY in it && DELETE in it && REMOVE in it && COPY_LINK in it); assertFalse(RETRY in it || DOWNLOAD in it) }
        // A saved video is no song of the library.
        task(DlState.DONE, plays = true).let { assertTrue(PLAY in it); assertFalse(DELETE in it || TAGS in it || DOWNLOAD in it) }
    }

    @Test fun placeOfTheSmallPlayerIsRemembered() {
        for (r in listOf(MiniRest(), MiniRest(true, false, 0.25f), MiniRest(false, true, 1f))) assertEquals(r, MiniRest.read(r.write()))
        for (bad in listOf(null, "", "bubble", "bubble:left:x", "bubble:left:7")) assertEquals(1f, MiniRest.read(bad).height)
    }
}
