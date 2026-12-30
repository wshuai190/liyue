package com.wshuai.liyue

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ChartsTest {
    // Cut down from the real answer of /api/v2/tw/music/most-played/25/songs.json.
    private val sample = """
        {"feed":{"title":"熱門歌曲","country":"tw","updated":"Wed, 30 Dec 2026 07:35:27 +0000","results":[
          {"artistName":"周杰倫","id":"1","name":"晴天","releaseDate":"2003-07-31","kind":"songs",
           "artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/Music/v4/a/b.jpg/100x100bb.jpg",
           "genres":[{"genreId":"34","name":"音樂"}],"url":"https://music.apple.com/tw/album/1?i=1"},
          {"artistName":"","id":"2","name":"沒有歌手"},
          {"artistName":"ILLIT","id":"3","name":"You’re Under Arrest","releaseDate":"2026-10-26",
           "artworkUrl100":"https://example.com/100x100bb.jpg"},
          {"artistName":"米津玄師","id":"4","name":"Lemon","releaseDate":null}
        ]}}
    """.trimIndent()

    @Test fun readsNamesPicturesAndDates() {
        val first = parseChart(sample).first()
        assertEquals(ChartSong(1, "晴天", "周杰倫",
            "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/a/b.jpg/200x200bb.jpg", LocalDate.of(2003, 7, 31)), first)
        assertEquals("周杰倫 晴天", first.query)
    }

    @Test fun skipsUnusableRowsButKeepsTheRanks() {
        assertEquals(listOf(1, 3, 4), parseChart(sample).map { it.rank })
    }

    @Test fun dropsPicturesFromOtherHostsAndMissingDates() {
        val songs = parseChart(sample)
        assertEquals("", songs[1].artwork)
        assertEquals("", songs[2].artwork)
        assertNull(songs[2].released)
    }

    @Test fun marksOnlyRecentReleasesAsNew() {
        val today = LocalDate.of(2026, 12, 30)
        assertEquals(listOf(false, true, false), parseChart(sample).map { it.isNew(today) })
    }

    @Test fun anythingElseIsAnEmptyChart() {
        for (raw in listOf("", "<html>", "[]", "{}", """{"feed":{}}""", """{"feed":{"results":[1,null]}}"""))
            assertEquals(raw, emptyList<ChartSong>(), parseChart(raw))
    }
}
