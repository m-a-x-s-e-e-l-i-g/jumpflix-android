// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.foundation.Image
import androidx.compose.ui.Alignment
import org.jetbrains.compose.resources.painterResource
import tv.jumpflix.desktop.resources.Res
import tv.jumpflix.desktop.resources.xpop_kernel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.jumpflix.ui.*

@Composable
internal fun AccountPanel(account: DesktopAccount, openUrl: (String) -> Unit, showStats: () -> Unit, editing: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val profile = account.profile
    var google by remember { mutableStateOf(false) }
    var browserLogin by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(account) {
        if (profile == null) google = account.googleAvailable()
        else account.refresh()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (profile == null) {
            var email by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            PageHeading("Sign in to JUMPFLIX", "See your XPOP and watched films on this computer.")
            val field = Modifier.widthIn(max = 440.dp).fillMaxWidth().onFocusChanged { editing(it.isFocused) }
            OutlinedTextField(email, { email = it }, field, label = { Text("Email") }, singleLine = true, enabled = !account.busy)
            OutlinedTextField(password, { password = it }, field, label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !account.busy)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Sign in", Icons.Outlined.Person, active = true,
                    enabled = !account.busy && email.isNotBlank() && password.isNotEmpty()) {
                    val submitted = password
                    password = ""
                    scope.launch { account.signIn(email, submitted) }
                }
                if (browserLogin != null) {
                    TvButton("Cancel") { browserLogin?.cancel() }
                } else if (google) {
                    TvButton("Continue with Google", enabled = !account.busy) {
                        password = ""
                        browserLogin = scope.launch {
                            try { account.google(openUrl) } finally { browserLogin = null }
                        }
                    }
                }
            }
            if (browserLogin != null) Text("Continue in your browser to sign in.", color = Ink)
            Text("Closing the app signs you out on this computer.", color = Muted)
        } else {
            PageHeading(profile.name, profile.email)
            account.summary?.let { stats ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(painterResource(Res.drawable.xpop_kernel), "XPOP", Modifier.size(36.dp))
                    Text(stats.total.toString(), style = MaterialTheme.typography.headlineMedium, color = Ink)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                    listOf("Watched" to stats.watching, "Ratings" to stats.ratings, "Reviews" to stats.reviews).forEach { (label, count) ->
                        Column {
                            Text(count.toString(), style = MaterialTheme.typography.headlineSmall, color = Ink)
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = Muted)
                        }
                    }
                }
            }
            TvButton("Your stats", Icons.Outlined.BarChart, active = true, enabled = !account.busy, onClick = showStats)
            Text("Watched films are marked in the archive and skipped in daily picks.", color = Muted)
            Text("Your private list and viewing progress sync with JUMPFLIX.", color = Muted)
            TvButton("Sign out", enabled = !account.busy) { scope.launch { account.signOut() } }
        }
        if (account.busy) LinearProgressIndicator(modifier = Modifier.width(320.dp), color = Accent)
        account.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
