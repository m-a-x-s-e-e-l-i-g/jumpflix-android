// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tv.jumpflix.CatalogViewModel
import tv.jumpflix.TvSignIn
import kotlin.math.floor

@Composable
internal fun TvPairingDialog(model: CatalogViewModel) {
    val state by model.pairing.collectAsState()
    DisposableEffect(model) { onDispose { model.cancelPairing() } }
    state?.let { TvPairingPanel(it, model::confirmPairing, model::startPairing, model::cancelPairing) }
}

@Composable
internal fun TvPairingPanel(state: TvSignIn, confirm: () -> Unit, retry: () -> Unit, cancel: () -> Unit) {
    Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val focus = remember { FocusRequester() }
        Row(Modifier.widthIn(max = 690.dp).fillMaxWidth().background(Surface, RoundedCornerShape(24.dp)).padding(32.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
            state.pair?.let { pair ->
                val matrix = remember(pair) { pair.matrix() }
                Canvas(Modifier.size(224.dp).background(Color.White, RoundedCornerShape(12.dp)).testTag("tv-qr")) {
                    val cell = floor(size.width / matrix.width)
                    val edge = floor((size.width - matrix.width * cell) / 2)
                    for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                        if (matrix[x, y]) drawRect(Color.Black, Offset(edge + x * cell, edge + y * cell), Size(cell, cell))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                Text(if (state.account == null) "Sign in with your phone" else "Is this your account?",
                    style = MaterialTheme.typography.headlineSmall, color = Ink)
                when {
                    state.pair != null -> {
                        Text("Scan the QR code with your phone camera. Match this code, then continue with Google.", color = Muted)
                        Text(state.pair.label, style = MaterialTheme.typography.headlineMedium, color = Ink)
                        Text("Valid for 5 minutes", color = Muted, style = MaterialTheme.typography.labelLarge)
                    }
                    state.account != null -> {
                        Text(state.account.email, color = Ink)
                        AppAction("Sign in on this TV", true, primary = true, action = confirm)
                    }
                    state.error != null -> {
                        Text(state.error, color = Muted)
                        AppAction("Get a new code", true, primary = true, action = retry)
                    }
                    else -> Text("Connecting to JUMPFLIX…", color = Muted)
                }
                AppAction("Cancel", true, modifier = Modifier.focusRequester(focus), action = cancel)
            }
        }
        LaunchedEffect(state) { focus.requestFocus() }
    }
}
