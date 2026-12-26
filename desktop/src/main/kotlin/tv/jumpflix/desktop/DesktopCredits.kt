// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import tv.jumpflix.data.*
import tv.jumpflix.ui.*

@Composable
internal fun DesktopCredits(reference: CreditReference, repository: VideoCreditsRepository, timeline: PlaybackTimeline,
    open: (String) -> Unit, close: () -> Unit) {
    var attempt by remember(reference) { mutableIntStateOf(0) }
    var credits by remember(reference) { mutableStateOf<VideoCredits?>(null) }
    var songs by remember(reference) { mutableStateOf(false) }
    var loading by remember(reference) { mutableStateOf(true) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    LaunchedEffect(reference, attempt) {
        loading = true
        val data = repository.load(reference, force = attempt > 0)
        if (credits == null && data.spots.isEmpty() && data.songs.isNotEmpty()) songs = true
        credits = data
        loading = false
    }
    Column(Modifier.width(340.dp).fillMaxHeight().background(Surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (reference.type == "movie") "Spots & songs" else "Spots", color = Ink,
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TvButton("Close", Icons.Outlined.Close, Modifier.focusRequester(first), onClick = close)
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
        val data = credits ?: return@Column
        if (reference.type == "movie") Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Spots (${data.spots.size})", active = !songs) { songs = false }
            TvButton("Songs (${data.songs.size})", active = songs) { songs = true }
        }
        val error = if (songs) data.songsError else data.spotsError
        if (error != null) {
            Text(error, color = Muted)
            TvButton("Retry credits", enabled = !loading) { attempt++ }
        }
        key(songs) { CreditEntries(data, timeline, songs, open) }
    }
}

@Composable
private fun CreditEntries(data: VideoCredits, timeline: PlaybackTimeline, songs: Boolean, open: (String) -> Unit) {
    val activeSpot by remember(data, timeline) { derivedStateOf { data.spotAt(timeline.seconds) } }
    val activeSong by remember(data, timeline) { derivedStateOf { data.songAt(timeline.seconds) } }
    val offsets = remember(data) { data.songs.groupingBy { it.start }.eachCount() }
    // Start near the matching cue without moving the list while someone is browsing.
    val initial = remember(data, songs) {
        if (songs) data.songs.indexOfFirst { it == activeSong } else data.spots.indexOfFirst { it == activeSpot }
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = initial.coerceAtLeast(0))
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (songs) {
            if (data.songs.isEmpty() && data.songsError == null) item { Text("No songs credited yet.", color = Muted) }
            items(data.songs) { song ->
                val time = song.start?.takeIf { offsets[it] == 1 }
                CreditEntry(song.title, listOfNotNull(song.artist, "Explicit".takeIf { song.explicit },
                    "Timing unavailable".takeIf { time == null }).joinToString(" · "), time, song == activeSong,
                    timeline, "Spotify", song.spotifyUrl, open)
            }
        } else {
            if (data.spots.isEmpty() && data.spotsError == null) item { Text("No spots linked yet.", color = Muted) }
            items(data.spots) { spot ->
                CreditEntry(spot.name, listOfNotNull(spot.country, "${creditTime(spot.start)} – ${creditTime(spot.end)}")
                    .joinToString(" · "), spot.start, spot == activeSpot, timeline, "parkour.spot", spot.url, open)
            }
        }
    }
}

@Composable
private fun CreditEntry(title: String, description: String, time: Long?, active: Boolean, timeline: PlaybackTimeline,
    linkLabel: String, url: String?, open: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (active) Text("Now playing", color = Accent, style = MaterialTheme.typography.labelLarge)
        Text(title, color = Ink, style = MaterialTheme.typography.titleMedium)
        Text(description, color = Muted, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (time != null) TvButton(creditTime(time), Icons.Outlined.PlayArrow,
                active = active, enabled = timeline.canSeek(time)) { timeline.seek(time) }
            if (url != null) TvButton(linkLabel, Icons.AutoMirrored.Outlined.OpenInNew) { open(url) }
        }
        HorizontalDivider(color = Outline)
    }
}
