package com.wshuai.liyue

import com.wshuai.liyue.player.PlayEvent
import com.wshuai.liyue.player.Playlist
import com.wshuai.liyue.player.TrackRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    private val a = TrackRef("晴天", "周杰伦", 269_000, 11)
    private val b = TrackRef("江南", "林俊杰", 267_000, 12)

    @Test fun roundTrip() {
        val data = BackupData(listOf(a), listOf(Playlist("p", "古风", listOf(a, b))),
            listOf(PlayEvent(b, 1_700_000_000_000, 60_000, true)), listOf("刘宇宁"))
        assertEquals(data, decodeBackup(encodeBackup(data, 1)))
        assertEquals(BackupData(), decodeBackup(encodeBackup(BackupData(), 1)))
    }

    @Test fun otherFilesAreRefused() {
        for (raw in listOf("", "hello", "[]", "{}", """{"format":"musicdownloader-backup","version":99}"""))
            assertThrows(Exception::class.java) { decodeBackup(raw) }
    }

    @Test fun favouritesFindTheirNewFiles() {
        val library = listOf(b.copy(mediaId = 5), a.copy(mediaId = 6))
        assertEquals(listOf(1), matchFavourites(listOf(a, a, TrackRef("没有", "谁", 1_000)), library))
    }

    @Test fun historyKeepsThisPhoneFirst() {
        assertEquals(listOf("晴天", "江南", "让酒"), mergeHistory(listOf("晴天", "江南"), listOf("江南 ", "让酒")))
        assertEquals(MAX_HISTORY, mergeHistory(emptyList(), (1..50).map { "歌$it" }).size)
    }
}
