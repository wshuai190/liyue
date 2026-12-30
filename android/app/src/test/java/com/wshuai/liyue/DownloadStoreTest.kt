package com.wshuai.liyue

import org.json.JSONException
import org.junit.Assert.*
import org.junit.Test

class DownloadStoreTest {
    private val now = 1_800_000_000_000L
    private val hour = 3600_000L
    private val song = Track("王铮亮《不凡》", "某频道", 212, "https://www.youtube.com/watch?v=a", "https://i/x.jpg", "凡人修仙传")

    private fun roundTrip(vararg items: DownloadItem) = decodeDownloads(encodeDownloads(items.toList()), now)

    @Test fun unfinishedComesBackInterruptedWithEverythingNeededToRestart() {
        val back = roundTrip(
            DownloadItem(7, song, "凡人修仙传", DlState.RUNNING, 40f, "下载中 40%", quality = "192", batch = true, attempts = 2),
            DownloadItem(8, Track("Get Lucky", "Daft Punk", source = Source.SPOTIFY), null, quality = "128"),
            DownloadItem(9, Track("古琴", url = "https://archive.org/download/a/b.mp3", source = Source.ARCHIVE,
                expectedBytes = 5_000_000_000L, license = "CC0"), "Open"),
        )
        assertEquals(3, back.size)
        assertTrue(back.all { it.interrupted && it.finished && !it.succeeded && it.status == INTERRUPTED_STATUS })
        val a = back[0]
        assertEquals(song.copy(id = a.track.id), a.track)
        assertEquals(listOf("凡人修仙传", "192", true, 2), listOf(a.subfolder, a.quality, a.batch, a.attempts))
        assertNull(back[1].subfolder)
        assertNull(back[1].track.url)
        assertNull(back[1].track.durationSec)
        assertEquals(Source.SPOTIFY, back[1].track.source)
        assertEquals(5_000_000_000L, back[2].track.expectedBytes)
        assertEquals("CC0", back[2].track.license)
    }

    @Test fun finishedItemsAreDroppedAfterADayButInterruptedOnesStay() {
        val back = roundTrip(
            DownloadItem(1, song, null, DlState.DONE, 100f, "已保存", "content://media/1", finishedAt = now - hour),
            DownloadItem(2, song, null, DlState.FAILED, status = "失败", finishedAt = now - 25 * hour),
            DownloadItem(3, song, null, DlState.INTERRUPTED, status = "x", finishedAt = now - 100 * hour),
        )
        assertEquals(listOf(DlState.DONE, DlState.INTERRUPTED), back.map { it.state })
        assertEquals("content://media/1", back[0].uri)
        assertEquals("已保存", back[0].status)
        assertEquals(now - hour, back[0].finishedAt)
    }

    @Test fun damagedEntriesAreSkippedAndDamagedFilesReported() {
        val good = encodeDownloads(listOf(DownloadItem(1, song, null)))
        val mixed = good.replace("\"items\":[", "\"items\":[null,5,{},{\"track\":{\"title\":\"x\",\"source\":\"NEW\"},\"state\":\"DONE\"},")
        assertEquals(listOf(song.title), decodeDownloads(mixed, now).map { it.track.title })
        for (bad in listOf("", "{", "[]", "{}", good.dropLast(5))) {
            assertThrows(JSONException::class.java) { decodeDownloads(bad, now) }
        }
    }

    @Test fun progressAloneIsNotWritten() {
        val a = DownloadItem(1, song, null, DlState.RUNNING, 10f, "下载中 10%")
        assertTrue(sameOnDisk(listOf(a), listOf(a.copy(progress = 20f, status = "下载中 20%"))))
        assertFalse(sameOnDisk(listOf(a), listOf(a.copy(state = DlState.DONE))))
        assertFalse(sameOnDisk(listOf(a), emptyList()))
    }

    @Test fun summaryCountsOnlyWhatEndedSince() {
        fun item(id: Long, state: DlState, at: Long) = DownloadItem(id, song, null, state, finishedAt = at)
        val list = listOf(item(1, DlState.DONE, 100), item(2, DlState.EXISTED, 201), item(3, DlState.FAILED, 300),
            item(4, DlState.CANCELLED, 300), item(5, DlState.FAILED, 200), item(6, DlState.QUEUED, 0))
        assertEquals(1 to 1, finishedSince(list, 200))
        assertEquals(0 to 0, finishedSince(list, 300))
    }
}
