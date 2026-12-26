// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tv.jumpflix.data.*
import tv.jumpflix.xpop.watchKey
import tv.jumpflix.ui.*
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource
import tv.jumpflix.desktop.resources.*

@Composable
internal fun DesktopApp(repository: CatalogClient, account: DesktopAccount, fullscreen: Boolean, toggleFullscreen: () -> Unit, openUrl: (String) -> Unit) {
    var catalog by remember { mutableStateOf<Catalog?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        loading = true
        error = null
        if (catalog == null) catalog = repository.saved()
        try { catalog = repository.refresh() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "Could not refresh the catalog." }
        finally { loading = false }
    }
    DesktopBrowse(catalog, loading, error, { if (!loading) refresh++ }, repository::series, fullscreen, toggleFullscreen, openUrl, account = account)
}

private enum class Destination(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Outlined.Home), Search("Search", Icons.Outlined.Search), Library("My list", Icons.Outlined.BookmarkBorder), Account("Account", Icons.Outlined.Person), About("About", Icons.Outlined.Info),
}

@Composable
internal fun DesktopBrowse(catalog: Catalog?, loading: Boolean, error: String?, refresh: () -> Unit,
    series: suspend (String) -> CatalogItem, fullscreen: Boolean, toggleFullscreen: () -> Unit, openUrl: (String) -> Unit,
    player: (@Composable (DesktopPlayback) -> Unit)? = null,
    account: DesktopAccount = remember { DesktopAccount.configured() }) {
    val font = FontFamily(Font(Res.font.noto_sans))
    val wordmark = FontFamily(Font(Res.font.bebas_neue))
    JumpflixMaterialTheme(font) {
        val focus = LocalFocusManager.current
        val navigationFocus = remember { Destination.entries.associateWith { FocusRequester() } }
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        var destination by remember { mutableStateOf(Destination.Home) }
        var selected by remember { mutableStateOf<CatalogItem?>(null) }
        var playback by remember { mutableStateOf<DesktopPlayback?>(null) }
        var query by remember { mutableStateOf("") }
        var editingText by remember { mutableStateOf(false) }
        var detailLoading by remember { mutableStateOf(false) }
        var detailError by remember { mutableStateOf<String?>(null) }
        var detailAttempt by remember { mutableIntStateOf(0) }
        val visible = remember(catalog) { catalog?.visibleItems.orEmpty() }
        LaunchedEffect(selected?.id, destination, playback) {
            editingText = false
            if (selected == null && playback == null) navigationFocus.getValue(destination).requestFocus()
        }
        // A refresh can remove a previously selected title, just as on Android.
        LaunchedEffect(visible) { if (selected != null && visible.none { it.id == selected?.id }) selected = null }
        LaunchedEffect(selected?.id, detailAttempt) {
            val item = selected
            detailError = null
            detailLoading = item?.type == "series"
            if (item?.type == "series") {
                try { selected = series(item.slug).takeIf { it.available } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { detailError = "Episodes could not be loaded." }
                finally { detailLoading = false }
            }
        }
        val open: (String) -> Unit = { url ->
            scope.launch {
                try { browserUri(url); openUrl(url) }
                catch (_: Exception) { snackbar.showSnackbar("Could not open your browser. Please check that a browser is installed.") }
            }
        }
        Box(Modifier.fillMaxSize().background(Background).onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.F11 -> { toggleFullscreen(); true }
                Key.Escape -> when {
                    playback != null -> { playback = null; true }
                    selected != null -> { selected = null; true }
                    destination != Destination.Home -> { destination = Destination.Home; true }
                    fullscreen -> { toggleFullscreen(); true }
                    else -> false
                }
                Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
                Key.DirectionDown -> focus.moveFocus(FocusDirection.Down)
                Key.DirectionLeft -> if (editingText) false else focus.moveFocus(FocusDirection.Left)
                Key.DirectionRight -> if (editingText) false else focus.moveFocus(FocusDirection.Right)
                else -> false
            }
        }) {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(24.dp).zIndex(1f))
            val playing = playback
            if (playing != null) {
                val backFocus = remember { FocusRequester() }
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton("Back", Icons.AutoMirrored.Outlined.ArrowBack, Modifier.focusRequester(backFocus)) { playback = null }
                        Text(playing.title, Modifier.weight(1f), color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TvButton(if (fullscreen) "Windowed" else "Fullscreen",
                            if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, onClick = toggleFullscreen)
                        TvButton("Open in browser", Icons.AutoMirrored.Outlined.OpenInNew) {
                            playback = null
                            open(playing.fallbackUrl)
                        }
                    }
                    if (player != null) player(playing) else {
                        var lastUpload by remember(playing) { mutableLongStateOf(0L) }
                        EmbeddedVideo(playing) { position, duration ->
                            if (playback == playing && account.profile != null) {
                                val previouslySeen = account.seen(playing.mediaId)
                                account.record(playing.mediaId, playing.title, position, duration)
                                val now = System.currentTimeMillis()
                                if (now - lastUpload >= 30_000 || (!previouslySeen && account.seen(playing.mediaId))) {
                                    lastUpload = now
                                    scope.launch { account.flush() }
                                }
                            }
                        }
                        DisposableEffect(playing) { onDispose { scope.launch { account.flush() } } }
                    }
                }
                LaunchedEffect(playing) { backFocus.requestFocus() }
                return@Box
            }
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(178.dp).fillMaxHeight().background(Surface.copy(alpha = .5f)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BrandMark(painterResource(Res.drawable.mascot), wordmark, Modifier.padding(vertical = 20.dp), compact = true)
                    Destination.entries.forEach { entry ->
                        TvButton(entry.label, entry.icon, Modifier.fillMaxWidth().focusRequester(navigationFocus.getValue(entry)),
                            active = destination == entry && selected == null) { destination = entry; selected = null }
                    }
                    Spacer(Modifier.weight(1f))
                    TvButton(if (fullscreen) "Windowed" else "Fullscreen", if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                        Modifier.fillMaxWidth(), onClick = toggleFullscreen)
                    Text("Alpha 30", style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val item = selected
                    when {
                        item != null -> Details(item, detailLoading, detailError, { selected = null }, { detailAttempt++ }, open,
                            account, { scope.launch {
                                account.toggle(item.id)
                                account.error?.let { snackbar.showSnackbar(it) }
                            } }, { mediaId -> scope.launch {
                                account.markWatched(mediaId)
                                account.error?.let { snackbar.showSnackbar(it) }
                            } }, { playback = it })
                        destination == Destination.Library -> {
                            LaunchedEffect(Unit) { account.refresh() }
                            Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                PageHeading("My list")
                                if (account.profile == null) {
                                    Text("Sign in to see your private list across devices.", color = Muted)
                                    TvButton("Sign in", Icons.Outlined.Person, active = true) { destination = Destination.Account }
                                } else {
                                    val saved = account.saved.mapNotNull { id -> visible.find { it.id == id } }
                                    if (account.busy) LinearProgressIndicator(color = Accent)
                                    account.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    if (saved.isEmpty() && !account.busy) Text("Use the bookmark on a film or series to save it here.", color = Muted)
                                    LazyVerticalGrid(GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                        items(saved, key = { it.id }) { film ->
                                            DesktopPoster(film, watched = film.id in account.watched) { selected = film }
                                        }
                                    }
                                }
                            }
                        }
                        destination == Destination.Account -> AccountPanel(account, openUrl) { editingText = it }
                        destination == Destination.About -> Column(Modifier.padding(36.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            PageHeading("JUMPFLIX", "Parkour cinema, made for the big screen.")
                            Text("Watch films and episodes in JUMPFLIX. Some titles need to open in a browser. Sign in under Account to see your XPOP and watched titles. Your private list and viewing progress sync when signed in.", color = Muted)
                            Text("Arrow keys move focus · Enter selects · Esc goes back · F11 toggles fullscreen", color = Ink)
                            Text("${visible.size} available titles · Catalog ${catalog?.generatedAt ?: "not loaded"}", color = Muted)
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            TvButton(if (loading) "Refreshing…" else "Refresh catalog", Icons.Outlined.Refresh, enabled = !loading, onClick = refresh)
                            Text("GPL-3.0-only · NuvioTV focus-card attribution and font licenses are bundled with this app. Artwork and videos belong to their respective owners.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        catalog == null -> Column(Modifier.padding(36.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            PageHeading(if (loading) "Loading films…" else "The archive could not be loaded")
                            if (loading) CircularProgressIndicator(color = Accent)
                            else { Text(error ?: "Please check your connection.", color = Muted); TvButton("Retry", Icons.Outlined.Refresh, onClick = refresh) }
                        }
                        destination == Destination.Search -> Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            PageHeading("Search")
                            OutlinedTextField(query, { query = it }, label = { Text("Film, filmmaker or athlete") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("desktop-search").onFocusChanged { editingText = it.isFocused })
                            val terms = remember(query) { catalogSearchTerms(query) }
                            val results = remember(visible, terms) { visible.filter { it.matches(terms) } }
                            Text("${results.size} titles", color = Muted, style = MaterialTheme.typography.bodySmall)
                            if (results.isEmpty()) Text("No films found. Try another name.", color = Muted)
                            LazyVerticalGrid(GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
                                contentPadding = PaddingValues(6.dp), modifier = Modifier.testTag("desktop-results")) {
                                items(results, key = { it.id }) { film -> DesktopPoster(film, watched = film.id in account.watched) { selected = film } }
                            }
                        }
                        else -> Home(visible, account.watched, account.progress) { selected = it }
                    }
                }
            }
        }
    }
}

@Composable
private fun Home(films: List<CatalogItem>, watched: Set<String>, progress: List<Progress>, select: (CatalogItem) -> Unit) {
    val featured = remember(films, LocalDate.now(), watched) { dailyFeatured(films, LocalDate.now(), watched) }
    var feature by remember { mutableIntStateOf(0) }
    var shuffle by remember { mutableIntStateOf(0) }
    val fresh = remember(films) { films.sortedByDescending { it.addedAt }.take(24) }
    val continuing = remember(films, progress, watched) { continueWatching(films, progress, watched) }
    val explore = remember(films, shuffle) { films.shuffled() }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(28.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (featured.isNotEmpty()) item {
            val film = featured[feature.coerceIn(0, featured.lastIndex)]
            Box(Modifier.fillMaxWidth().height(340.dp)) {
                Artwork(film, Modifier.fillMaxSize(), wide = true)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Background, Background.copy(alpha = .7f), Color.Transparent))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Background))))
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(.75f).padding(30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("FEATURED FILM", color = Muted, style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
                    Text(film.title, color = Ink, fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(film.metadata, color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton("Discover film", Icons.Outlined.PlayArrow, active = true) { select(film) }
                        TvButton("Next pick", Icons.AutoMirrored.Outlined.ArrowForward) { feature = (feature + 1) % featured.size }
                    }
                }
            }
        }
        if (continuing.isNotEmpty()) item { FilmRow("Continue watching", continuing, watched, select, progress = progress) }
        item { FilmRow("New", fresh, watched, select) }
        item { FilmRow("Explore", explore, watched, select, shuffle) { shuffle++ } }
        if (films.isEmpty()) item { Column(Modifier.padding(30.dp)) { PageHeading("No films available", "Check About for catalog status.") } }
    }
}

@Composable
private fun FilmRow(title: String, films: List<CatalogItem>, watched: Set<String>, select: (CatalogItem) -> Unit, shuffle: Int = 0, progress: List<Progress> = emptyList(), randomize: (() -> Unit)? = null) {
    val row = rememberLazyListState()
    LaunchedEffect(shuffle) { if (shuffle > 0) row.scrollToItem(0) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 30.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Ink, modifier = Modifier.weight(1f))
            randomize?.let { TvButton("Randomize", Icons.Outlined.Shuffle, onClick = it) }
        }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 30.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(films, key = { it.id }) { film -> DesktopPoster(film, Modifier.width(154.dp), film.id in watched, progress.firstOrNull { it.itemId == film.id }) { select(film) } }
        }
    }
}

@Composable
private fun DesktopPoster(film: CatalogItem, modifier: Modifier = Modifier, watched: Boolean, progress: Progress? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(onClick, modifier.onFocusChanged { focused = it.isFocused }.testTag("poster-${film.id}"), shape = RoundedCornerShape(10.dp), color = Background,
        border = BorderStroke(2.dp, if (focused) Ink else Color.Transparent)) {
        Column { FilmPosterContent(film.title, film.metadata.ifBlank { if (film.type == "series") "Series" else "Film" }, film.paid, watched = watched,
            progress = progress?.takeIf { it.durationMs > 0 }?.let { it.positionMs.toFloat() / it.durationMs }) { Artwork(film, it) } }
    }
}

@Composable
private fun Artwork(film: CatalogItem, modifier: Modifier, wide: Boolean = false) {
    var fallback by remember(film.id) { mutableStateOf(false) }
    val youtube = film.playback?.takeIf { it.kind == "youtube" }?.providerId
    val url = if (wide && youtube != null && !fallback) "https://i.ytimg.com/vi/$youtube/maxresdefault.jpg" else film.thumbnail
    AsyncImage(url, null, modifier.background(Surface), contentScale = ContentScale.Crop, onError = { fallback = true })
}

@Composable
private fun Details(film: CatalogItem, loading: Boolean, error: String?, back: () -> Unit, retry: () -> Unit,
    open: (String) -> Unit, account: DesktopAccount, toggleSaved: () -> Unit, markWatched: (String) -> Unit,
    play: (DesktopPlayback) -> Unit) {
    val first = remember(film.id) { FocusRequester() }
    val seasons = film.availableSeasons
    val choice = remember(film, loading, error, account.progress, account.completed) {
        if (loading || error != null) null else film.seriesPlayback(account.progress, account.completed)
    }
    var seasonNumber by remember(film.id) { mutableStateOf<Int?>(null) }
    val selectedSeason = seasons.firstOrNull { it.number == seasonNumber } ?: choice?.season ?: seasons.firstOrNull()
    fun playEpisode(season: Season, episode: Episode, start: Long) {
        val source = episode.playback ?: return
        if (source.embeddedOnDesktop) {
            play(DesktopPlayback(episode.title, source, if (source.native) film.url else source.url,
                websitePlayerUrl(film.slug, season.number, episode.position, start),
                watchKey(film.id, null, episode.id), start))
        } else open(source.url)
    }
    LazyColumn(contentPadding = PaddingValues(30.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item {
            TvButton("Back", Icons.AutoMirrored.Outlined.ArrowBack, Modifier.focusRequester(first), onClick = back)
            LaunchedEffect(film.id) { first.requestFocus() }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Artwork(film, Modifier.width(185.dp).aspectRatio(2f / 3f))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    PageHeading(film.title, film.metadata)
                    if (film.creators.isNotEmpty()) Text(film.creators.joinToString(" · "), color = Ink)
                    if (film.starring.isNotEmpty()) Text(film.starring.joinToString(" · "), color = Muted)
                    if (choice != null) {
                        TvButton(choice.label, Icons.Outlined.PlayArrow, active = true) {
                            playEpisode(choice.season, choice.episode, choice.startSeconds)
                        }
                    }
                    if (film.type != "series" || film.paid) {
                        val source = film.playback?.takeIf { !film.paid && it.embeddedOnDesktop }
                        val label = when {
                            film.paid -> "View access options"
                            source != null && account.seen(film.id) -> "Rewatch"
                            source != null && account.resume(film.id) > 0 -> "Resume"
                            source != null -> "Watch film"
                            else -> "Watch in browser"
                        }
                        TvButton(label, Icons.Outlined.PlayArrow, active = true) {
                            val url = playbackUrl(film)
                            if (source != null) {
                                val start = account.resume(film.id)
                                play(DesktopPlayback(film.title, source, url, websitePlayerUrl(film.slug, start = start),
                                    watchKey(film.id, source), start))
                            } else open(url)
                        }
                    }
                    if (account.profile != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val saved = film.id in account.saved
                            OutlinedIconButton(onClick = toggleSaved, enabled = !account.busy) {
                                Icon(if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                                    if (saved) "Remove from my list" else "Save to my list", tint = if (saved) Accent else Ink)
                            }
                            if (film.type == "movie" && film.available && !film.paid) {
                                val seen = account.seen(film.id)
                                TvButton(if (seen) "Watched" else "Mark watched", Icons.Outlined.Check,
                                    enabled = !seen && !account.busy) { markWatched(watchKey(film.id, film.playback)) }
                            }
                        }
                    }
                    if (film.description.isNotBlank()) Text(film.description, color = Muted, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (loading) item { CircularProgressIndicator(color = Accent) }
        if (error != null) item { Text(error, color = MaterialTheme.colorScheme.error); TvButton("Retry episodes", Icons.Outlined.Refresh, onClick = retry) }
        if (film.type == "series" && !film.paid && !loading && error == null) {
            if (selectedSeason == null) item { Text("No episodes available.", color = Muted) }
            else {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) {
                        items(seasons) { season ->
                            TvButton(season.title, active = season == selectedSeason) { seasonNumber = season.number }
                        }
                    }
                }
                items(selectedSeason.episodes, key = { it.id }) { episode ->
                    val mediaId = watchKey(film.id, null, episode.id)
                    val start = account.resume(mediaId)
                    val suffix = when {
                        account.seen(mediaId) -> "  /  Rewatch"
                        start > 0 -> "  /  Resume"
                        else -> ""
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton("${episode.position}. ${episode.title}$suffix", Icons.Outlined.PlayArrow, Modifier.weight(1f)) {
                            playEpisode(selectedSeason, episode, start)
                        }
                        if (account.profile != null) {
                            val seen = account.seen(mediaId)
                            OutlinedIconButton(onClick = { markWatched(mediaId) }, enabled = !seen && !account.busy) {
                                Icon(if (seen) Icons.Outlined.CheckCircle else Icons.Outlined.Check,
                                    if (seen) "Episode ${episode.position} watched" else "Mark episode ${episode.position} watched",
                                    tint = if (seen) Accent else Ink)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun playbackUrl(film: CatalogItem): String {
    val source = film.playback
    return if (film.paid || source == null || source.native) film.url else source.url
}

@Composable
internal fun TvButton(label: String, icon: ImageVector? = null, modifier: Modifier = Modifier, active: Boolean = false,
    enabled: Boolean = true, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    OutlinedButton(onClick, modifier.heightIn(min = 52.dp).onFocusChanged { focused = it.isFocused }, enabled = enabled,
        shape = RoundedCornerShape(10.dp), border = BorderStroke(2.dp, if (focused) Ink else if (active) Accent else Outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (active) ActionAccent else Surface, contentColor = Ink),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(22.dp)); Spacer(Modifier.width(8.dp)) }
        Text(label, maxLines = 2, style = MaterialTheme.typography.labelLarge)
    }
}
