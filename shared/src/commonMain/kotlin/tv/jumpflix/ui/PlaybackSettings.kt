// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tv.jumpflix.data.Autoplay

@Composable
fun PlaybackSettings(autoplay: Autoplay, change: (Autoplay) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Autoplay next episode", style = MaterialTheme.typography.titleLarge, color = Ink)
        Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val shape = RoundedCornerShape(12.dp)
            for (option in Autoplay.entries) {
                val selected = autoplay == option
                var focused by remember { mutableStateOf(false) }
                Box(Modifier.weight(1f).heightIn(min = 52.dp)
                    .border(2.dp, when { focused -> Ink; selected -> Accent; else -> Outline }, shape)
                    .clip(shape).background(if (selected) ActionAccent else if (focused) SurfaceRaised else Surface)
                    .onFocusChanged { focused = it.isFocused }
                    .selectable(selected, role = Role.RadioButton) { change(option) }
                    .padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(if (option == Autoplay.Off) "Off" else "${option.seconds}s", color = Ink,
                        style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Text(if (autoplay == Autoplay.Off) "Choose when to start the next episode on this device."
            else "On this device, the next episode starts after ${autoplay.seconds} seconds. You can cancel during the countdown.",
            style = MaterialTheme.typography.bodyMedium, color = Muted)
    }
}
