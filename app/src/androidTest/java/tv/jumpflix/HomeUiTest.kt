// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import kotlin.random.Random
import org.junit.Rule
import org.junit.Test
import tv.jumpflix.data.*
import tv.jumpflix.ui.*

@OptIn(ExperimentalTestApi::class)
class HomeUiTest {
    @get:Rule val app = createComposeRule()

    private fun checkHome(tv: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog.parse(context.assets.open("catalog-seed.json").bufferedReader().use { it.readText() })
        val films = catalog.visibleItems.take(36)
        val continuing = films.first()
        val state = CatalogState(catalog = catalog.copy(items = films), loading = false, cached = true, error = "Offline",
            progress = listOf(Progress(continuing.id, continuing.id, continuing.title, 50_000, 100_000, 0)))
        val saved = StateRestorationTester(app)
        saved.setContent { JumpflixTheme { Home(state, tv, {}, {}) } }
        app.onNodeWithText("Browsing saved catalog").assertDoesNotExist()
        app.onNodeWithText("Retry").assertDoesNotExist()
        app.onNodeWithTag("home-feed").performScrollToIndex(1)
        app.onNodeWithText("Continue watching").assertIsDisplayed()
        app.onNodeWithTag("home-feed").performScrollToIndex(2)
        app.onNodeWithText("New").assertIsDisplayed()
        app.onNodeWithTag("home-feed").performScrollToIndex(3)
        app.onNodeWithText("Explore").assertIsDisplayed()
        val rowTag = "film-row-Explore"
        app.onNodeWithTag(rowTag).performScrollToIndex(10)
        val button = app.onNodeWithContentDescription("Randomize archive")
        if (tv) {
            button.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            button.performKeyInput { pressKey(Key.DirectionCenter) }
        } else button.performClick()
        val first = films.shuffled(Random(LocalDate.now().toEpochDay().toInt() + 1)).first()
        val firstCard = hasContentDescription(first.title) and hasAnyAncestor(hasTestTag(rowTag))
        app.onNode(firstCard).assertIsDisplayed()
        saved.emulateSavedInstanceStateRestore()
        app.onNode(firstCard).assertIsDisplayed()
    }

    @Test fun phoneHomeOrdersRowsAndRandomizesTheArchiveWithoutTheCacheBanner() = checkHome(false)
    @Test fun remoteHomeCanRandomizeAndRestoreTheArchiveRow() = checkHome(true)

    @Test fun shuffledExploreKeepsItsOrderAndFocusedFilmWhenReturningFromDetails() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog.parse(context.assets.open("catalog-seed.json").bufferedReader().use { it.readText() })
        val films = catalog.visibleItems.take(36)
        val state = CatalogState(catalog = catalog.copy(items = films), loading = false)
        var selected by mutableStateOf<CatalogItem?>(null)
        app.setContent {
            val screens = rememberSaveableStateHolder()
            JumpflixTheme {
                if (selected == null) screens.SaveableStateProvider("home") {
                    Home(state, true, { selected = it }, {})
                }
            }
        }
        app.onNodeWithTag("home-feed").performScrollToIndex(2)
        val shuffle = app.onNodeWithContentDescription("Randomize archive")
        shuffle.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        shuffle.performKeyInput { pressKey(Key.DirectionCenter) }
        val ordered = films.shuffled(Random(LocalDate.now().toEpochDay().toInt() + 1))
        val row = "film-row-Explore"
        fun poster(index: Int) = app.onNode(hasContentDescription(ordered[index].title) and hasAnyAncestor(hasTestTag(row)))
        app.onNodeWithTag(row).performScrollToIndex(10)
        poster(10).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        poster(10).performKeyInput { pressKey(Key.DirectionCenter) }
        app.onNodeWithTag("home-feed").assertDoesNotExist()
        app.runOnIdle { selected = null }
        poster(10).assertIsDisplayed().assertIsFocused()
        poster(11).assertIsDisplayed()
    }

    private fun checkContinueWatching(tv: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog.parse(context.assets.open("catalog-seed.json").bufferedReader().use { it.readText() })
        val film = dailyFeatured(catalog.items, LocalDate.now()).first()
        val state = CatalogState(catalog = catalog.copy(items = listOf(film)), loading = false,
            progress = listOf(Progress(film.id, film.id, film.title, 30_000, 100_000, 0)))
        var watched by mutableStateOf<Set<String>?>(null)
        app.setContent { JumpflixTheme { Home(state, tv, {}, {}, watched) } }
        app.onNodeWithText("Continue watching").assertDoesNotExist()
        app.runOnIdle { watched = emptySet() }
        app.onNodeWithTag("home-feed").performScrollToIndex(1)
        app.onNodeWithText("Continue watching").assertIsDisplayed()
        app.runOnIdle { watched = setOf("${film.id}:yt:previous-provider") }
        app.onNodeWithText("Continue watching").assertDoesNotExist()
        app.onNodeWithTag("home-feed").performScrollToIndex(0)
        app.onNodeWithText("New").assertIsDisplayed()
        app.runOnIdle { watched = null }
        app.onNodeWithText("Continue watching").assertDoesNotExist()
    }

    @Test fun phoneContinueWatchingRemovesWatchedTitlesAndWaitsForHistory() = checkContinueWatching(false)
    @Test fun remoteContinueWatchingRemovesWatchedTitlesAndWaitsForHistory() = checkContinueWatching(true)

    @Test fun unavailableTitlesDoNotAppearInHomeOrContinueWatching() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog.parse(context.assets.open("catalog-seed.json").bufferedReader().use { it.readText() })
        val film = catalog.visibleItems.first { it.type == "movie" && !it.paid && !it.explicit }
        val hidden = film.copy(id = "movie:999", title = "Unavailable fixture", available = false, addedAt = "9999")
        val state = CatalogState(catalog = catalog.copy(items = listOf(hidden, film)), loading = false,
            saved = setOf(hidden.id), progress = listOf(Progress(hidden.id, hidden.id, hidden.title, 30_000, 100_000, 0)))
        app.setContent { JumpflixTheme { Home(state, false, {}, {}) } }
        app.onNodeWithText("Continue watching").assertDoesNotExist()
        app.onNodeWithTag("home-feed").performScrollToNode(hasText("New"))
        app.onAllNodesWithContentDescription(hidden.title).assertCountEquals(0)
        app.onNodeWithTag("home-feed").performScrollToNode(hasText("Explore"))
        app.onAllNodesWithContentDescription(hidden.title).assertCountEquals(0)
        app.runOnIdle { org.junit.Assert.assertTrue(hidden.id in state.saved) }
    }

    @Test fun unknownHistoryWithholdsFeaturesAndWatchedUpdatesRemoveExistingPicks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = Catalog.parse(context.assets.open("catalog-seed.json").bufferedReader().use { it.readText() })
        val state = CatalogState(catalog = catalog, loading = false)
        var watched by mutableStateOf<Set<String>?>(null)
        var pending by mutableStateOf(true)
        app.setContent { JumpflixTheme { Home(state, false, {}, {}, watched, pending) } }
        app.onNodeWithText("Discover film").assertDoesNotExist()
        app.onNodeWithText("New").assertIsDisplayed()
        app.runOnIdle { watched = emptySet() }
        val first = dailyFeatured(catalog.items, LocalDate.now()).first()
        val featuredTitle = hasText(first.title) and hasAnyAncestor(hasTestTag("featured-picks"))
        app.onNode(featuredTitle).assertIsDisplayed()
        app.runOnIdle { watched = setOf("${first.id}:yt:old-provider") }
        app.onNode(featuredTitle).assertDoesNotExist()
        app.onNodeWithText("Discover film").assertExists()
        app.runOnIdle { watched = catalog.items.map { it.id }.toSet() }
        app.onNodeWithText("Discover film").assertDoesNotExist()
        app.onNodeWithText("New").assertIsDisplayed()
        app.onAllNodesWithText("Watched", useUnmergedTree = true).onFirst().assertIsDisplayed()
        app.runOnIdle { watched = null; pending = false }
        app.onNodeWithTag("featured-picks").assertDoesNotExist()
        app.onNodeWithText("Watched", useUnmergedTree = true).assertDoesNotExist()
        app.onNodeWithText("New").assertIsDisplayed()
    }
}
