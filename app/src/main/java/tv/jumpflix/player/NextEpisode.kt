// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.player

import android.app.AlertDialog
import android.content.DialogInterface
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.jumpflix.data.AUTOPLAY_SECONDS
import tv.jumpflix.data.EpisodeChoice

/** Dismissal by Back, Cancel or activity backgrounding stops the timer. */
internal fun ComponentActivity.nextEpisodeDialog(choice: EpisodeChoice, seconds: Int = AUTOPLAY_SECONDS,
    play: () -> Unit): AlertDialog {
    val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(choice.label)
        .setMessage(choice.episode.title)
        .setPositiveButton("Play now", null)
        .setNegativeButton("Cancel", null)
        .show()
    fun advance() {
        if (!dialog.isShowing) return
        dialog.dismiss()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing) play()
    }
    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { advance() }
    dialog.getButton(DialogInterface.BUTTON_NEGATIVE).requestFocus()
    val countdown = lifecycleScope.launch {
        for (remaining in seconds downTo 1) {
            dialog.setMessage("${choice.episode.title}\n\nPlaying in ${remaining}s")
            delay(1000)
        }
        advance()
    }
    dialog.setOnDismissListener { countdown.cancel() }
    return dialog
}
