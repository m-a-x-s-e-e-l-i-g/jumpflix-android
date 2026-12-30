// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import tv.jumpflix.auth.AccountProfile
import tv.jumpflix.ui.AccountScreen
import tv.jumpflix.ui.JumpflixTheme
import tv.jumpflix.xpop.XpopState
import tv.jumpflix.xpop.XpopSummary

@OptIn(ExperimentalTestApi::class)
class AccountScreenTest {
    @get:Rule val app = createComposeRule()

    private fun show(profile: AccountProfile?) {
        app.setContent { JumpflixTheme { AccountScreen(AccountState(profile = profile), false, { _, _ -> }, {}, {}, {}, {}) } }
    }
    @Test fun googleLinkedAccountShowsConnectionInsteadOfAnotherLogin() {
        show(AccountProfile("test-user", "viewer@example.test", "Viewer", setOf("email", "google")))
        app.onNodeWithText("Google connected").assertExists()
        app.onNodeWithText("Continue with Google").assertDoesNotExist()
        app.onNodeWithText("Connect Google account").assertDoesNotExist()
    }
    @Test fun passwordAccountCanConnectGoogleWithoutShowingSignIn() {
        show(AccountProfile("test-user", "viewer@example.test", "Viewer", setOf("email")))
        app.onNodeWithText("Connect Google account").assertExists()
        app.onNodeWithText("Continue with Google").assertDoesNotExist()
    }
    @Test fun tvOffersQrSignIn() {
        var start = false
        app.setContent { JumpflixTheme { AccountScreen(AccountState(), true, { _, _ -> }, {}, {}, {}, {}, pairTv = { start = true }) } }
        app.onNodeWithTag("tv-pair").assertIsFocused()
        app.onNodeWithTag("tv-pair").performKeyInput { pressKey(Key.DirectionCenter) }
        app.runOnIdle { assertEquals(true, start) }
    }
    @Test fun tvCodeAndCancelAreVisible() {
        val pair = tv.jumpflix.auth.TvPairing()
        var cancelled = false
        app.setContent { JumpflixTheme { tv.jumpflix.ui.TvPairingPanel(TvSignIn(pair), {}, {}, { cancelled = true }) } }
        app.onNodeWithTag("tv-qr").assertIsDisplayed()
        app.onNodeWithText(pair.label).assertIsDisplayed()
        app.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        app.runOnIdle { assertEquals(true, cancelled) }
    }
    @Test fun tvRequiresRemoteApprovalOfTheVerifiedAccount() {
        var approved = false
        val profile = AccountProfile("test", "guest@example.test", "Guest")
        app.setContent { JumpflixTheme { tv.jumpflix.ui.TvPairingPanel(TvSignIn(account = profile), { approved = true }, {}, {}) } }
        app.onNodeWithText(profile.email).assertIsDisplayed()
        app.runOnIdle { assertEquals(false, approved) }
        app.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        app.onNodeWithText("Sign in on this TV").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        app.runOnIdle { assertEquals(true, approved) }
    }
    @Test fun signedOutAccountShowsGoogleSignIn() {
        show(null)
        app.onNodeWithText("Continue with Google").assertExists()
        app.onNodeWithText("Connect Google account").assertDoesNotExist()
    }
    @Test fun signedInPullRefreshKeepsIdentityAndDoesNotStartAnotherSignIn() {
        var refreshed = 0
        var retriedAuth = 0
        val profile = AccountProfile("test-user", "viewer@example.test", "Viewer", setOf("google"))
        app.setContent { JumpflixTheme { AccountScreen(AccountState(profile = profile), false, { _, _ -> }, {}, { retriedAuth++ }, {}, {},
            XpopState(profile.id, XpopSummary(2, 3, 4, 7)), { refreshed++ }) } }
        app.onNodeWithTag("account-list").performTouchInput { swipeDown(startY = height * .2f, endY = height * .9f, durationMillis = 600) }
        app.runOnIdle { assertEquals(1, refreshed); assertEquals(0, retriedAuth) }
        app.onNodeWithText("Google connected").assertExists()
        app.onNodeWithText("Continue with Google").assertDoesNotExist()
        app.onNodeWithText("Refresh XPOP").assertDoesNotExist()
    }
}
