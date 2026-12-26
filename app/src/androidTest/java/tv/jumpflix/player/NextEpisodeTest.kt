// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.player

import android.app.AlertDialog
import android.content.DialogInterface
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.jumpflix.data.*
import java.util.concurrent.atomic.AtomicInteger

class NextEpisodeTest {
    @get:Rule val app = createAndroidComposeRule<ComponentActivity>()
    private val episode = Episode("b", "The next episode", 2, PlaybackSource("vimeo", "https://vimeo.com/123456"))
    private val next = EpisodeChoice(Season(1, "Season 1", listOf(episode)), episode, "Next episode", 0)

    @Test fun cancelAndPlayNowStopTheTimerAndTimeoutAdvancesOnlyOnce() {
        val calls = AtomicInteger()
        lateinit var dialog: AlertDialog
        app.runOnUiThread {
            dialog = app.activity.nextEpisodeDialog(next, 1) { calls.incrementAndGet() }
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        }
        app.waitUntil(3000) { !dialog.isShowing }
        app.runOnUiThread {
            dialog = app.activity.nextEpisodeDialog(next, 1) { calls.incrementAndGet() }
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            assertEquals(1, calls.get())
            dialog = app.activity.nextEpisodeDialog(next, 1) { calls.incrementAndGet() }
        }
        app.waitUntil(4000) { !dialog.isShowing }
        assertEquals(2, calls.get())
    }
}
