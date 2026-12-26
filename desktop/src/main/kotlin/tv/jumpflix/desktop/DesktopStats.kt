// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import tv.jumpflix.data.CatalogItem
import tv.jumpflix.stats.*
import tv.jumpflix.ui.*

@Composable
internal fun DesktopStats(account: DesktopAccount, catalog: List<CatalogItem>, back: () -> Unit, select: (CatalogItem) -> Unit) {
    val owner = account.profile?.id ?: return
    var attempt by remember(owner) { mutableIntStateOf(0) }
    var state by remember(owner) { mutableStateOf(UserStatsState(owner, loading = true)) }
    val first = remember { FocusRequester() }
    val visible = remember(catalog) { catalog.associateBy { it.id } }
    LaunchedEffect(owner, attempt) {
        state = UserStatsState(owner, loading = true)
        state = try { UserStatsState(owner, data = account.loadStats(owner)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { UserStatsState(owner, error = "Could not load your stats.") }
    }
    val stats = state.data
    val rated = remember(stats, visible) {
        stats?.ratedTitles.orEmpty().mapNotNull { (media, rating) ->
            visible["${media.type}:${media.id}"]?.let { it to rating }
        }
    }
    val reviews = remember(stats, visible) {
        stats?.recentReviews.orEmpty().mapNotNull { review ->
            val media = review.media ?: return@mapNotNull null
            visible["${media.type}:${media.id}"]?.let { it to review }
        }
    }
    var page by remember(stats) { mutableIntStateOf(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            TvButton("Back to account", Icons.AutoMirrored.Outlined.ArrowBack, Modifier.focusRequester(first), onClick = back)
            LaunchedEffect(Unit) { first.requestFocus() }
        }
        item { PageHeading("Your stats", stats?.let { "${it.xpop.total} XPOP" }) }
        if (state.loading) item { LinearProgressIndicator(color = Accent) }
        if (state.error != null) item { TvButton("Retry stats") { attempt++ } }
        if (stats == null) return@LazyColumn
        val totals = stats.overview
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Stat("Watched", "${totals.watched}", "${totals.series} series", Modifier.weight(1f))
                Stat("Saved playback time", statsDuration(totals.positionSeconds), "From synced positions", Modifier.weight(1f))
                Stat("Average rating", totals.averageRating?.let { "%.1f / 10".format(it) } ?: "—",
                    countLabel(totals.ratings, "rating") + " · " + countLabel(totals.reviews, "review"), Modifier.weight(1f))
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ProgressLine("Films", totals.movies, totals.catalogMovies)
                ProgressLine("Episodes", totals.episodes, totals.catalogEpisodes)
            }
        }
        item {
            Text("Rating distribution", color = Ink, style = MaterialTheme.typography.titleLarge)
            val peak = stats.distribution.maxOrNull()?.coerceAtLeast(1) ?: 1L
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom) {
                stats.distribution.forEachIndexed { index, count ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(count.toString(), color = Ink, style = MaterialTheme.typography.labelLarge)
                        Box(Modifier.fillMaxWidth().height((76 * catalogFraction(count, peak)).coerceAtLeast(2f).dp)
                            .background(if (count > 0) Accent else Outline, RoundedCornerShape(4.dp)))
                        Text("${index + 1}", color = Muted)
                    }
                }
            }
        }
        item {
            val contributions = stats.contributions
            Text("Archive contributions", color = Ink, style = MaterialTheme.typography.titleLarge)
            Text("${contributions.approved} approved · ${contributions.pending} pending · ${contributions.declined} declined", color = Muted)
        }
        if (rated.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Your ratings", Modifier.weight(1f), color = Ink, style = MaterialTheme.typography.titleLarge)
                    if (rated.size > 10) {
                        TvButton("Previous", enabled = page > 0) { page-- }
                        TvButton("Next", enabled = (page + 1) * 10 < rated.size) { page++ }
                    }
                }
            }
            items(rated.drop(page * 10).take(10)) { (film, rating) ->
                TvButton("${film.title}  ·  $rating/10", modifier = Modifier.fillMaxWidth()) { select(film) }
            }
        }
        if (reviews.isNotEmpty()) {
            item { Text("Recent reviews", color = Ink, style = MaterialTheme.typography.titleLarge) }
            items(reviews) { (film, review) ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton(film.title) { select(film) }
                    Text(review.body, color = Muted, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun countLabel(count: Long, name: String) = if (count == 1L) "1 $name" else "$count ${name}s"

@Composable
private fun Stat(label: String, value: String, detail: String, modifier: Modifier) {
    Column(modifier.background(Surface, RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Muted)
        Text(value, color = Ink, style = MaterialTheme.typography.headlineMedium)
        Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ProgressLine(label: String, watched: Long, total: Long) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(110.dp), color = Ink)
        Box(Modifier.weight(1f).height(5.dp).background(Outline, RoundedCornerShape(4.dp))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(catalogFraction(watched, total))
                .background(Accent, RoundedCornerShape(4.dp)))
        }
        Text(if (total > 0) "$watched / $total" else "$watched watched", Modifier.padding(start = 16.dp), color = Muted)
    }
}
