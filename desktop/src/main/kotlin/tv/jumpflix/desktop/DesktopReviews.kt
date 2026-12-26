// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tv.jumpflix.data.*
import tv.jumpflix.ui.*
import tv.jumpflix.xpop.MediaAccountState

@Composable
internal fun DesktopReviews(film: CatalogItem, account: DesktopAccount, back: () -> Unit,
    signIn: () -> Unit, editing: (Boolean) -> Unit) {
    val first = remember { FocusRequester() }
    val owner = account.profile?.id
    var feed by remember { mutableStateOf(ReviewFeed(loading = true)) }
    var cursor by remember { mutableStateOf<ReviewCursor?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var editor by remember { mutableStateOf(false) }
    var own by remember { mutableStateOf<MediaAccountState?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retryOwn by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var score by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(cursor, attempt) {
        feed = feed.copy(loading = true, error = null)
        try {
            feed = feed.accept(account.reviews.page(film.id, cursor), reset = cursor == null)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { feed = feed.copy(loading = false, error = "Could not load reviews.") }
    }
    LaunchedEffect(editor, retryOwn) {
        if (!editor || owner == null || own != null) return@LaunchedEffect
        failed = false
        try {
            val state = account.feedback(owner, film.id)
            own = state
            draft = state.review
            score = state.rating ?: 0
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    fun save(rating: Int? = null, review: String? = null) {
        val previous = own ?: return
        if (account.busy) return
        message = null
        scope.launch {
            try {
                own = account.saveFeedback(previous, rating, review)
                message = if (rating != null) "Rating saved" else "Review saved"
                if (review != null) {
                    draft = review
                    cursor = null
                    attempt++
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Could not save. Check your connection and try again." }
        }
    }

    val page = feed
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            TvButton("Back", Icons.AutoMirrored.Outlined.ArrowBack, Modifier.focusRequester(first), onClick = back)
            LaunchedEffect(Unit) { first.requestFocus() }
        }
        item {
            PageHeading("Reviews", film.title)
            Spacer(Modifier.height(16.dp))
            if (owner == null) TvButton("Sign in to rate or review", onClick = signIn)
            else TvButton(if (editor) "Hide rating & review" else "Rate & review", Icons.Outlined.Star,
                active = !editor, enabled = !account.busy) { editor = !editor }
        }
        if (editor) item {
            val state = own
            when {
                failed -> TvButton("Retry your rating & review") { retryOwn++ }
                state == null -> LinearProgressIndicator(color = Accent)
                else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(state.rating?.let { "Your rating  ·  $it/10" } ?: "Your first rating earns 15 XPOP", color = Ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (value in 1..10) TvButton("$value", active = score == value, enabled = !account.busy,
                            modifier = Modifier.weight(1f)) { score = value }
                    }
                    TvButton("Save rating", enabled = !account.busy && score != 0 && score != state.rating) { save(rating = score) }
                    Text("Reviews are public. Your first review earns 25 XPOP.", color = Muted)
                    OutlinedTextField(draft, { if (it.length <= 2000) draft = it }, label = { Text("Your review") },
                        modifier = Modifier.fillMaxWidth().onFocusChanged { editing(it.isFocused) },
                        enabled = !account.busy, minLines = 3, maxLines = 7,
                        supportingText = { Text("${draft.length}/2000") })
                    TvButton(if (state.review.isEmpty()) "Post review" else "Save review", active = true,
                        enabled = !account.busy && draft.isNotBlank() && draft.trim() != state.review) { save(review = draft.trim()) }
                    if (account.busy) LinearProgressIndicator(color = Accent)
                    message?.let { Text(it, color = Ink) }
                }
            }
        }
        if (page.loaded && page.reviews.isEmpty() && !page.loading && page.error == null)
            item { Text("No reviews yet. Be the first to share one.", color = Muted) }
        items(page.reviews, key = { it.id }) { review -> ReviewEntry(review) }
        item {
            when {
                page.loading -> LinearProgressIndicator(color = Accent)
                page.error != null -> TvButton("Retry reviews") { attempt++ }
                page.next != null -> TvButton("More reviews") { cursor = page.next }
            }
        }
    }
}

@Composable
private fun ReviewEntry(review: MediaReview) {
    var expanded by remember(review.updated) { mutableStateOf(false) }
    var overflow by remember(review.updated) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val date = remember(review.created) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(review.created)
    }
    Column(Modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }
        .border(1.dp, if (focused) Ink else Outline, RoundedCornerShape(12.dp)).focusable().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(review.author, color = Ink, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(date + if (review.updated.isAfter(review.created.plusSeconds(1))) " · Edited" else "", color = Muted)
        }
        Text(review.body, color = Ink, maxLines = if (expanded) Int.MAX_VALUE else 5,
            overflow = TextOverflow.Ellipsis, onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
        if (overflow || expanded) TvButton(if (expanded) "Show less" else "Read full review") { expanded = !expanded }
    }
}
