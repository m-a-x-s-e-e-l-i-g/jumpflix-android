// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.player

import android.content.Context
import androidx.core.content.edit
import tv.jumpflix.data.Autoplay

internal class AutoplayPreferences(context: Context) {
    private val store = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    var autoplay: Autoplay
        get() = Autoplay.fromSeconds(store.getInt("autoplay_seconds", Autoplay.Default.seconds))
        set(value) { store.edit { putInt("autoplay_seconds", value.seconds) } }
}
