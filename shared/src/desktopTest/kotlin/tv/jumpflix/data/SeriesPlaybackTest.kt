// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import kotlin.test.*
import org.json.JSONObject

class SeriesPlaybackTest {
    private val source = PlaybackSource("vimeo", "https://vimeo.com/123456")
    private val series = CatalogItem.fromJson(JSONObject("""{
        "id":"series:4","type":"series","title":"Test","slug":"test","url":"https://www.jumpflix.tv/series/test"
    }""")).copy(seasons = listOf(
        Season(1, "First", listOf(Episode("a", "One", 2, source), Episode("hidden", "Unavailable", 3, null))),
        Season(2, "Second", listOf(Episode("b", "Two", 5, source), Episode("c", "Three", 8, source)))
    ))
    private fun progress(key: String, time: Long, position: Long = 43600) =
        Progress("series:4:$key", "series:4", "Episode", position, 100000, time)

    @Test fun orderedPlaybackSkipsUnavailableEpisodesAcrossSeasons() {
        assertEquals("Play  ·  S1 E2", series.seriesPlayback(emptyList(), emptySet())?.label)
        val choice = assertNotNull(series.seriesPlayback(emptyList(), setOf("series:4:ep:a")))
        assertEquals("Next episode  ·  S2 E5", choice.label)
        assertEquals(0L, choice.startSeconds)
    }

    @Test fun resumesLatestPlayableUnwatchedPositionAcrossKeyFormats() {
        val history = listOf(progress("ep:a", 1), progress("season:2:ep:b", 2),
            progress("ep:hidden", 5), progress("ep:c", 3), progress("ep:deleted", 4))
        val seen = completedEpisodes(series.id, history, setOf("series:4:ep:yt:c", "series:5:ep:b"))
        val choice = assertNotNull(series.seriesPlayback(history, seen))
        assertEquals("Resume  ·  S2 E5", choice.label)
        assertEquals(43L, choice.startSeconds)
    }

    @Test fun guestCompletionAndRewatchNeverResumeStalePositions() {
        val history = listOf(progress("season:1:ep:a", 1, 96000), progress("ep:c", 2))
        val completed = completedEpisodes(series.id, history, setOf("series:4:ep:c"))
        assertEquals("Play  ·  S2 E5", series.seriesPlayback(history, completed)?.label)
        val choice = assertNotNull(series.seriesPlayback(history, completed + "series:4:ep:b"))
        assertEquals("Rewatch  ·  S1 E2", choice.label)
        assertEquals(0L, choice.startSeconds)
    }

    @Test fun noShortcutForPaidUnavailableOrEmptyTitles() {
        for (item in listOf(series.copy(paid = true), series.copy(available = false),
            series.copy(type = "movie"), series.copy(seasons = emptyList()))) {
            assertNull(item.seriesPlayback(emptyList(), emptySet()))
        }
    }
}
