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
import kotlin.test.*
import tv.jumpflix.data.*

class DesktopBrowseTest {
    @get:Rule val ui = createComposeRule()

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
