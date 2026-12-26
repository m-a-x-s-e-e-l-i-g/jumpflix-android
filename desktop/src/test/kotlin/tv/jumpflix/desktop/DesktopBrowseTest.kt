// SPDX-License-Identifier: GPL-3.0-only
@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package tv.jumpflix.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.rules.TemporaryFolder
import kotlin.test.*
import tv.jumpflix.data.*

class DesktopBrowseTest {
    @get:Rule val ui = createComposeRule()
    @get:Rule val cache = TemporaryFolder()

    private fun title() = fixture().visibleItems.first { !it.paid && it.type == "movie" && it.playback?.kind == "youtube" }
        .copy(id = "movie:314", title = "Fixture movie", description = "Fixture", creators = listOf("André West"), starring = emptyList())

    private fun twoEpisodes(): CatalogItem {
        val source = title().playback
        return title().copy(id = "series:27", type = "series", playback = null,
            seasons = listOf(Season(1, "Season 1", listOf(Episode("first", "First", 1, source),
                Episode("second", "Second", 2, source)))))
    }

    @Test fun `a saved five second delay controls the actual countdown`() {
        assertTrue(DesktopAutoplay(cache.root).save(Autoplay.Short))
        val show = twoEpisodes()
        lateinit var clock: PlaybackTimeline
        ui.setContent { DesktopBrowse(Catalog(listOf(show), "fixture"), false, null, {}, { show }, false, {}, {},
            player = { clock = this; androidx.compose.material3.Text("Playing ${it.mediaId}") },
            autoplayStore = androidx.compose.runtime.remember { DesktopAutoplay(cache.root) }) }
        ui.onNodeWithText("Search").performClick()
        ui.onNodeWithTag("poster-series:27").performClick()
        ui.onNodeWithText("Play  ·  S1 E1").performClick()
        ui.runOnIdle { clock.status("ended") }
        ui.onNodeWithText("Playing in 5s", substring = true).assertExists()
        ui.mainClock.advanceTimeBy(4000)
        ui.onNodeWithText("Playing series:27:ep:first").assertExists()
        ui.mainClock.advanceTimeBy(1500)
        ui.onNodeWithText("Playing series:27:ep:second").assertExists()
    }

    @Test fun `settings survive restart and off leaves episode selection manual`() {
        val store = DesktopAutoplay(cache.root)
        assertEquals(Autoplay.Default, store.read())
        assertEquals(Autoplay.Default, Autoplay.fromSeconds(-1))
        val show = twoEpisodes()
        lateinit var clock: PlaybackTimeline
        ui.setContent { DesktopBrowse(Catalog(listOf(show), "fixture"), false, null, {}, { show }, false, {}, {},
            player = { clock = this; androidx.compose.material3.Text("Playing ${it.mediaId}") }, autoplayStore = store) }
        ui.onNodeWithText("Settings").performClick()
        ui.onNodeWithText("8s").assertIsSelected()
        ui.onNodeWithText("15s").performClick().assertIsSelected()
        assertEquals(Autoplay.Long, DesktopAutoplay(cache.root).read())
        screenshot("desktop-settings")
        ui.onNodeWithText("Off").performClick().assertIsSelected()
        assertEquals(Autoplay.Off, DesktopAutoplay(cache.root).read())
        ui.onNodeWithText("Search").performClick()
        ui.onNodeWithTag("poster-series:27").performClick()
        ui.onNodeWithText("Play  ·  S1 E1").performClick()
        ui.runOnIdle { clock.status("ended") }
        ui.onNodeWithText("Play now").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(16_000)
        ui.onNodeWithText("Playing series:27:ep:first").assertExists()
    }

    @Test fun `autoplay waits for the real end supports escape and crosses seasons once`() {
        val source = title().playback
        val show = title().copy(id = "series:27", type = "series", playback = null,
            seasons = listOf(Season(1, "Season 1", listOf(Episode("first", "First", 1, source))),
                Season(2, "Season 2", listOf(Episode("second", "Second", 3, source),
                    Episode("last", "Last", 4, source)))))
        val catalog = Catalog(listOf(show), "fixture")
        lateinit var clock: PlaybackTimeline
        val focused = androidx.compose.runtime.mutableStateOf(true)
        ui.setContent { DesktopBrowse(catalog, false, null, {}, { show }, false, {}, {},
            player = { clock = this; androidx.compose.material3.Text("Playing ${it.mediaId}") },
            windowFocused = focused.value) }
        ui.onNodeWithText("Search").performClick()
        ui.onNodeWithTag("poster-series:27").performClick()
        ui.onNodeWithText("Play  ·  S1 E1").performClick()
        ui.runOnIdle { clock.update(99_000, 100_000); clock.status("pause") }
        ui.onNodeWithText("Cancel").assertDoesNotExist()
        ui.runOnIdle { clock.status("ended") }
        ui.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        ui.mainClock.advanceTimeBy(9000)
        ui.onNodeWithText("Playing series:27:ep:first").assertExists()
        ui.onNodeWithText("Cancel").assertDoesNotExist()
        ui.runOnIdle { clock.status("playing") }
        ui.runOnIdle { clock.status("ended") }
        ui.onNodeWithText("Play now").performClick()
        ui.onNodeWithText("Playing series:27:ep:second").assertExists()
        ui.runOnIdle { clock.status("ended") }
        ui.onNodeWithText("Cancel").assertExists()
        ui.runOnIdle { focused.value = false }
        ui.onNodeWithText("Cancel").assertDoesNotExist()
        ui.runOnIdle { focused.value = true }
        ui.mainClock.advanceTimeBy(9000)
        ui.onNodeWithText("Playing series:27:ep:second").assertExists()
        ui.runOnIdle { clock.status("playing") }
        ui.runOnIdle { clock.status("ended") }
        ui.mainClock.advanceTimeBy(9000)
        ui.onNodeWithText("Playing series:27:ep:last").assertExists()
        ui.runOnIdle { clock.status("ended") }
        ui.onNodeWithText("Play now").assertDoesNotExist()
    }

    @Test fun `fullscreen toolbar hides during playback and escape exits fullscreen before leaving the player`() {
        val catalog = Catalog(listOf(title()), "fixture")
        val full = androidx.compose.runtime.mutableStateOf(false)
        lateinit var clock: PlaybackTimeline
        ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Unexpected") }, full.value, { full.value = !full.value },
            {}, player = { clock = this; androidx.compose.material3.Text("Video") }) }
        ui.onNodeWithText("Search").performClick()
        ui.onNodeWithTag("poster-movie:314").performClick()
        ui.onNodeWithText("Watch film").performClick()
        ui.onNodeWithText("Fullscreen").performClick()
        ui.runOnIdle { clock.status("playing") }
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(2100)
        ui.waitUntilDoesNotExist(hasText("Windowed"), 3000)
        ui.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        ui.onNodeWithText("Windowed").assertIsDisplayed()
        ui.runOnIdle { clock.status("pause") }
        ui.mainClock.advanceTimeBy(2100)
        ui.onNodeWithText("Windowed").assertIsDisplayed()
        ui.onRoot().performKeyInput { pressKey(Key.Escape) }
        ui.onNodeWithText("Fullscreen").assertIsDisplayed()
        ui.onNodeWithText("Video").assertExists()
        ui.onRoot().performKeyInput { pressKey(Key.Escape) }
        ui.onNodeWithText("Watch film").assertIsDisplayed()
    }

    @Test fun `player keeps episode on screen and Escape closes credits first`() {
        MockWebServer().use { server ->
            val base = server.url("/").toString().trimEnd('/')
            val account = DesktopAccount(base, "public", cache.root, base)
            val episode = Episode("video", "First", 1, title().playback)
            val show = title().copy(id = "series:27", type = "series", playback = null,
                seasons = listOf(Season(1, "Season 1", listOf(episode))))
            server.enqueue(MockResponse().setBody("""{"chapters":[{"spotId":"spot_1234","playbackKey":"series:27:ep:video","startSeconds":3,"endSeconds":7,"spot":{"name":"Walls"}}]}"""))
            val catalog = Catalog(listOf(show), "fixture")
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { show }, false, {}, {},
                player = { androidx.compose.material3.Text("Playing episode") }, account = account) }
            ui.onNodeWithText("Search").performClick()
            ui.onNodeWithTag("poster-series:27").performClick()
            ui.onNodeWithText("Play  ·  S1 E1").performClick()
            ui.onNodeWithText("Spots").performClick()
            ui.waitUntil(10000) { server.requestCount == 1 }
            ui.waitUntilExactlyOneExists(hasText("Walls"), 10000)
            ui.onNodeWithText("Playing episode").assertIsDisplayed()
            ui.onNodeWithText("Close").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
            ui.onNodeWithText("Walls").assertDoesNotExist()
            ui.onNodeWithText("Spots").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
            ui.onNodeWithText("Play  ·  S1 E1").assertExists()
            assertEquals("series:27:ep:video", server.takeRequest().requestUrl?.queryParameter("playbackKey"))
        }
    }

    @Test fun `movie credits highlight current spot and song and skip ambiguous timestamps`() {
        MockWebServer().use { site ->
            MockWebServer().use { data ->
                val account = DesktopAccount(data.url("/").toString().trimEnd('/'), "public", cache.root,
                    site.url("/").toString().trimEnd('/'))
                site.enqueue(MockResponse().setBody("""{"chapters":[{"spotId":"spot_1234","startSeconds":5,"endSeconds":10,"spot":{"name":"Walls"}}]}"""))
                data.enqueue(MockResponse().setBody("""[
                    {"id":1,"start_offset_seconds":0,"song":{"title":"First"}},
                    {"id":2,"start_offset_seconds":0,"song":{"title":"Second"}},
                    {"id":3,"start_offset_seconds":12,"song":{"title":"Third","artist":"Artist","spotify_track_id":"1234567890123456789012"}}
                ]"""))
                val clock = PlaybackTimeline()
                var seek = -1L
                var opened = ""
                clock.seekTo = { seek = it }
                clock.update(6000, 90000)
                ui.setContent { DesktopCredits(CreditReference("movie", 314), account.credits, clock, { opened = it }, {}) }
                ui.waitUntil(10000) { data.requestCount == 1 && site.requestCount == 1 }
                ui.waitUntilExactlyOneExists(hasText("Walls"), 10000)
                ui.onNodeWithText("Now playing").assertExists()
                ui.onNodeWithText("00:05").performClick()
                assertEquals(5L, seek)
                ui.onNodeWithText("Songs (3)").performClick()
                ui.onNodeWithText("Now playing").assertDoesNotExist()
                ui.onNodeWithText("00:00").assertDoesNotExist()
                ui.runOnIdle { clock.update(12000, 90000) }
                ui.onNodeWithText("Now playing").assertExists()
                screenshot("desktop-credits")
                ui.onNodeWithText("00:12").performClick()
                assertEquals(12L, seek)
                ui.onNodeWithText("Spotify").performClick()
                assertEquals("https://open.spotify.com/track/1234567890123456789012", opened)
                assertNull(data.takeRequest().getHeader("Authorization"))
                assertNull(site.takeRequest().getHeader("apikey"))
            }
        }
    }

    @Test fun `account stats retry and open rated films in the desktop app`() {
        MockWebServer().use { server ->
            val account = DesktopAccount(server.url("/").toString(), "public", cache.root)
            server.loginResponses()
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody("""{"found":true,"watched_items":2,"watched_movies":2,"ratings_count":1,"average_rating":9,"total_position_seconds":7200,"catalog_movies":10}"""))
            server.enqueue(MockResponse().setBody("""[{"rating":9,"count":1}]"""))
            server.enqueue(MockResponse().setBody("""[{"media_id":314,"title":"Fixture movie","type":"movie","rating":9},{"media_id":315,"title":"Unavailable","type":"movie","rating":6}]"""))
            repeat(2) { server.enqueue(MockResponse().setBody("[]")) }
            val catalog = Catalog(listOf(title()), "fixture")
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Unexpected") }, false, {}, {}, account = account) }
            ui.onNodeWithText("Account").performClick()
            ui.onNodeWithText("Email").performTextInput("a@example.test")
            ui.onNodeWithText("Password").performTextInput("secret")
            ui.onNodeWithText("Sign in").performClick()
            ui.waitUntil(10000) { account.summary != null && !account.busy }
            ui.onNodeWithText("Your stats").performClick()
            ui.waitUntilExactlyOneExists(hasText("Retry stats"), 10000)
            ui.onNodeWithText("Retry stats").performClick()
            ui.waitUntil(10000) { server.requestCount == 11 }
            ui.waitUntilExactlyOneExists(hasText("2h 0m"), 10000)
            ui.onNodeWithText("25 XPOP").assertExists()
            ui.onNodeWithText("2 / 10").assertExists()
            ui.onNodeWithText("Rating distribution").assertExists()
            screenshot("desktop-stats")
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Fixture movie  ·  9/10"))
            ui.onNodeWithText("Unavailable", substring = true).assertDoesNotExist()
            ui.onNodeWithText("Fixture movie  ·  9/10").performClick()
            ui.onNodeWithText("Watch film").assertIsDisplayed()
        }
    }

    @Test fun `soundtrack search and credits lead to profile and back to the same search`() {
        MockWebServer().use { server ->
            val film = title()
            val other = film.copy(id = "movie:315", title = "Other film", creators = emptyList(), starring = listOf("Andre West"))
            val account = DesktopAccount(server.url("/").toString().trimEnd('/'), "public", cache.root)
            server.enqueue(MockResponse().setBody("""[{"id":1,"video_id":314,"song":{"title":"O Mar Apaga","artist":"Example"}}]"""))
            server.enqueue(MockResponse().setBody("""[{"instagram_handles":["@example"]}]"""))
            val catalog = Catalog(listOf(film, other), "fixture")
            var link = ""
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Unexpected") }, false, {}, { link = it },
                account = account, musicRepository = account.music) }
            ui.onNodeWithText("Search").performClick()
            ui.onNodeWithTag("desktop-search").performTextInput("mar apaga example")
            ui.waitUntilExactlyOneExists(hasTestTag("poster-movie:314"), 10000)
            ui.onNodeWithTag("poster-movie:315").assertDoesNotExist()
            ui.onNodeWithTag("poster-movie:314").performClick()
            ui.onNodeWithText("André West").performScrollTo().performClick()
            ui.onNodeWithText("Creator & athlete", substring = true).assertExists()
            ui.waitUntil(10000) { server.requestCount == 2 }
            ui.waitUntilExactlyOneExists(hasText("@example"), 10000)
            ui.onNodeWithText("@example").performClick()
            assertEquals("https://www.instagram.com/example/", link)
            ui.onNodeWithText("Creator & athlete", substring = true).assertExists()
            ui.onNodeWithTag("poster-movie:314").performClick()
            ui.onNodeWithText("Back").performKeyInput { pressKey(Key.Escape) }
            ui.waitUntilExactlyOneExists(hasText("@example"), 10000)
            ui.onNodeWithText("Back").performKeyInput { pressKey(Key.Escape) }
            ui.onNodeWithText("Watch film").assertExists()
            ui.onNodeWithText("Back").performClick()
            ui.onNodeWithTag("desktop-search").assertTextContains("mar apaga example")
            ui.onNodeWithText("People").performClick()
            ui.onNodeWithTag("desktop-search").performTextReplacement("andre")
            ui.onNodeWithText("André West").performClick()
            ui.onNodeWithText("Created by").assertExists()
            ui.onNodeWithText("Back").performClick()
            ui.onNodeWithTag("desktop-search").assertTextContains("andre")
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `guest reviews retry and paginate without account credentials`() {
        MockWebServer().use { server ->
            val account = DesktopAccount(server.url("/").toString().trimEnd('/'), "public", cache.root)
            fun page(ids: IntProgression) = ids.joinToString(",", "[", "]") { id ->
                """{"id":$id,"media_id":314,"body":"Review $id","author_name":"Author","updated_at":"2026-01-01T10:00:00Z"}"""
            }
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody(page(11 downTo 1)))
            server.enqueue(MockResponse().setBody(page(1..1)))
            val catalog = Catalog(listOf(title()), "fixture")
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Unexpected") }, false, {}, {}, account = account) }
            ui.onNodeWithText("Search").performClick()
            ui.onNodeWithTag("poster-movie:314").performClick()
            ui.onNodeWithText("Reviews").performClick()
            ui.waitUntilExactlyOneExists(hasText("Retry reviews"), 10000)
            ui.onNodeWithText("Retry reviews").performClick()
            ui.waitUntilExactlyOneExists(hasText("Review 11"), 10000)
            ui.onNodeWithText("Sign in to rate or review").assertIsDisplayed()
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("More reviews"))
            ui.onNodeWithText("More reviews").performClick()
            ui.waitUntil(10000) { server.requestCount == 3 }
            ui.waitUntilDoesNotExist(hasText("More reviews"), 10000)
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Review 1"))
            repeat(3) { index ->
                val request = server.takeRequest()
                assertNull(request.getHeader("Authorization"))
                assertEquals("eq.314", request.requestUrl?.queryParameter("media_id"))
                if (index == 2) assertContains(request.requestUrl?.queryParameter("or").orEmpty(), "id.lt.2")
            }
        }
    }

    @Test fun `viewer can rate and review with retry and no duplicate points for edits`() {
        MockWebServer().use { server ->
            val account = DesktopAccount(server.url("/").toString().trimEnd('/'), "public", cache.root)
            server.loginResponses()
            kotlinx.coroutines.runBlocking { account.signIn("a@example.test", "password") }
            repeat(3) { server.enqueue(MockResponse().setBody("[]")) }
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setBody("""[{"id":5,"media_id":314,"body":"Public text","updated_at":"2026-01-01T10:00:00Z"}]"""))
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setBody("""[{"id":5,"media_id":314,"body":"Edited text","updated_at":"2026-01-02T10:00:00Z"}]"""))
            val catalog = Catalog(listOf(title()), "fixture")
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Unexpected") }, false, {}, {}, account = account) }
            ui.onNodeWithText("Search").performClick()
            ui.onNodeWithTag("poster-movie:314").performClick()
            ui.onNodeWithText("Reviews").performClick()
            ui.onNodeWithText("Rate & review").assertIsDisplayed()
            ui.waitUntil(10000) { server.requestCount >= 6 }
            ui.waitUntilExactlyOneExists(hasText("No reviews yet.", substring = true), 10000)
            ui.onNodeWithText("Rate & review").performClick()
            ui.waitUntilExactlyOneExists(hasText("Save rating"), 10000)
            screenshot("desktop-review-editor")
            ui.onNodeWithText("9").performClick()
            ui.onNodeWithText("Save rating").performClick()
            ui.waitUntil(10000) { account.summary?.total == 40L }
            ui.onNodeWithText("Your review").performTextInput("Public text")
            ui.onNodeWithText("Post review").performScrollTo().performClick()
            ui.waitUntilExactlyOneExists(hasText("Could not save", substring = true), 10000)
            ui.onNodeWithText("Your review").assertTextContains("Public text")
            ui.onNodeWithText("Post review").performClick()
            ui.waitUntil(10000) { account.summary?.total == 65L && server.requestCount == 12 }
            ui.onNodeWithText("Your review").performTextReplacement("Edited text")
            ui.onNodeWithText("Save review").performScrollTo().performClick()
            ui.waitUntil(10000) { server.requestCount == 14 && !account.busy }
            ui.onNodeWithText("Hide rating & review").performScrollTo().performClick()
            ui.waitUntilExactlyOneExists(hasText("Edited text"), 10000)
            ui.onNodeWithText("Edited text").assertIsDisplayed()
            assertEquals(65L, account.summary?.total)
            repeat(12) { server.takeRequest() }
            val edit = server.takeRequest()
            assertEquals("Bearer access", edit.getHeader("Authorization"))
            assertEquals("user_id,media_id", edit.requestUrl?.queryParameter("on_conflict"))
            assertContains(edit.body.readUtf8(), "Edited text")
        }
    }

    @Test fun `TV keyboard navigation searches opens a title and goes back`() {
        val catalog = fixture()
        val film = catalog.visibleItems.first { it.title == "KEVIN FRANZÉN" }
        var fullscreenChanges = 0
        ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Not a series") }, false, { fullscreenChanges++ },
            { error("Unexpected browser handoff") }, { androidx.compose.material3.Text("Embedded video") }) }
        ui.onNodeWithText("Home").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithText("Search").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        ui.onNodeWithTag("desktop-search").performTextInput("kevin franzen")
        ui.onNodeWithTag("poster-${film.id}").assertExists().performClick()
        ui.onNodeWithText("Watch film").assertExists()
        screenshot("desktop-detail")
        ui.onNodeWithText("Watch film").performClick()
        ui.onNodeWithText("Embedded video").assertExists()
        ui.onNodeWithText("Back").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        ui.onNodeWithText("Watch film").assertExists()
        ui.onNodeWithText("Back").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        ui.onNodeWithTag("desktop-search").assertTextContains("kevin franzen")
        ui.onNode(hasText("Search") and hasClickAction()).assertIsFocused()
        ui.onRoot().performKeyInput { pressKey(Key.F11) }
        assertEquals(1, fullscreenChanges)
    }

    @Test fun `series retry fetches again and only playable episodes are shown`() {
        val original = fixture().visibleItems.first { it.type == "series" && !it.paid }
        val episode = Episode("available", "Playable episode", 7, PlaybackSource("vimeo", "https://vimeo.com/123456"))
        val series = original.copy(title = "Unique series fixture", seasons = listOf(Season(1, "Season 1", listOf(episode, Episode("missing", "Hidden episode", 9, null)))))
        var attempts = 0
        var opened: String? = null
        ui.setContent { DesktopBrowse(Catalog(listOf(series), "fixture"), false, null, {}, {
            attempts++
            if (attempts == 1) error("offline") else series
        }, false, {}, { opened = it }, { playback ->
            assertEquals("/player/series/${series.slug}", playback.websiteUrl.path)
            assertEquals("season=1&episode=7", playback.websiteUrl.query)
            androidx.compose.material3.Text("Embedded episode")
        }) }
        ui.onNodeWithText("Search").performClick()
        ui.onNodeWithTag("poster-${series.id}").performClick()
        ui.onNodeWithText("Retry episodes").performClick()
        ui.onNodeWithText("7. Playable episode").assertExists().performClick()
        ui.onNodeWithText("9. Hidden episode").assertDoesNotExist()
        assertEquals(2, attempts)
        ui.onNodeWithText("Embedded episode").assertExists()
        assertNull(opened)
        ui.onNodeWithText("Open in browser").performClick()
        assertEquals("https://vimeo.com/123456", opened)
    }

    @Test fun `home keeps New Explore and mascot in the desktop TV layout`() {
        ui.setContent { DesktopBrowse(fixture(), false, null, {}, { error("Not a series") }, false, {}, {}) }
        ui.onNodeWithContentDescription("JUMPFLIX popcorn character").assertExists()
        ui.onNodeWithText("New").assertExists()
        screenshot("desktop-home")
        ui.onNodeWithText("Explore").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Randomize").performClick()
        ui.onNodeWithText("Explore").assertIsDisplayed()
    }

    @Test fun `paid film opens its access page even when it has a video source`() {
        val film = fixture().visibleItems.first { it.type == "movie" && it.playback?.kind == "youtube" }.copy(paid = true)
        var opened: String? = null
        ui.setContent { DesktopBrowse(Catalog(listOf(film), "fixture"), false, null, {}, { error("Not a series") },
            false, {}, { opened = it }, { error("Paid film opened the embedded player") }) }
        ui.onNodeWithText("Search").performClick()
        ui.onNodeWithTag("poster-${film.id}").performClick()
        ui.onNodeWithText("View access options").performClick()
        assertEquals(film.url, opened)
    }

    @Test fun `account form signs in and clears activity on sign out`() {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            val account = DesktopAccount(server.url("/").toString(), "public")
            server.loginResponses()
            server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(204))
            val catalog = fixture()
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Not a series") }, false, {}, {}, account = account) }
            ui.onNodeWithText("Account").performClick()
            ui.onNodeWithText("Sign in").assertIsNotEnabled()
            ui.onNodeWithText("Email").performTextInput("a@example.test")
            ui.onNodeWithText("Password").performTextInput("secret")
            ui.onNodeWithText("Sign in").performClick()
            ui.waitUntil(10000) { account.summary != null && !account.busy }
            ui.onNodeWithContentDescription("XPOP").assertIsDisplayed()
            ui.onNodeWithText("25").assertIsDisplayed()
            screenshot("desktop-account")
            ui.onNodeWithText("Sign out").performClick()
            ui.waitUntil(10000) { account.profile == null && !account.busy }
            ui.onNodeWithText("Sign in").assertIsNotEnabled()
        }
    }

    @Test fun `continue watching plays from the selected position`() {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            server.loginResponses()
            val account = DesktopAccount(server.url("/").toString(), "public")
            kotlinx.coroutines.runBlocking { account.signIn("a@example.test", "password") }
            val film = fixture().visibleItems.first { !it.paid && it.type == "movie" && it.playback?.kind == "youtube" }.copy(id = "movie:555")
            val catalog = Catalog(listOf(film), "fixture")
            account.record("movie:555:yt:abc", film.title, 45000, 180000)
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { error("Not a series") }, false, {}, {},
                player = { playback -> androidx.compose.material3.Text("Start ${playback.startSeconds}") }, account = account) }
            ui.onNodeWithText("Continue watching").assertExists()
            ui.onAllNodesWithTag("poster-movie:555").onFirst().performClick()
            ui.onNodeWithContentDescription("Save to my list").assertExists()
            ui.onNodeWithText("Resume").performScrollTo().performClick()
            ui.onNodeWithText("Start 45").assertExists()
        }
    }

    @Test fun `series resumes exact episode then advances after remote completion`() {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            server.loginResponses()
            val account = DesktopAccount(server.url("/").toString(), "public")
            kotlinx.coroutines.runBlocking { account.signIn("a@example.test", "password") }
            val source = PlaybackSource("vimeo", "https://vimeo.com/123456")
            val series = fixture().visibleItems.first { it.type == "series" && !it.paid }.copy(
                id = "series:2", title = "Series fixture", description = "", creators = emptyList(), starring = emptyList(),
                seasons = listOf(Season(1, "Season 1", listOf(Episode("one", "First", 1, source))),
                    Season(2, "Season 2", listOf(Episode("two", "Second", 3, source))),
                    Season(3, "Season 3", listOf(Episode("three", "Third", 6, source)))))
            account.record("series:2:ep:two", "Second", 45000, 180000)
            val catalog = Catalog(listOf(series), "fixture")
            ui.setContent { DesktopBrowse(catalog, false, null, {}, { series }, false, {}, {},
                player = { playback -> androidx.compose.material3.Text("${playback.mediaId} ${playback.websiteUrl.query}") },
                account = account) }
            ui.onAllNodesWithTag("poster-series:2").onFirst().performClick()
            ui.onNodeWithText("Resume  ·  S2 E3").performClick()
            ui.onNodeWithText("series:2:ep:two season=2&episode=3&start=45").assertExists()
            ui.onNodeWithText("Back").performKeyInput { pressKey(Key.Escape) }
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("[]"))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(204))
            ui.onNodeWithContentDescription("Mark episode 3 watched").performScrollTo().performClick()
            ui.waitUntil(10000) { account.seen("series:2:ep:two") }
            ui.onNodeWithText("Next episode  ·  S3 E6").performScrollTo().performClick()
            ui.onNodeWithText("series:2:ep:three season=3&episode=6").assertExists()
            assertEquals(30L, account.summary?.total)
        }
    }

    private fun screenshot(name: String) {
        val image = ui.onRoot().captureToImage()
        val pixels = image.toPixelMap()
        val bitmap = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until image.height) for (x in 0 until image.width) bitmap.setRGB(x, y, pixels[x, y].toArgb())
        val file = File("build/screenshots/$name.png")
        file.parentFile.mkdirs()
        check(ImageIO.write(bitmap, "png", file))
    }
}
