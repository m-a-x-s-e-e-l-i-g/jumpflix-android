// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalWindowInfo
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
import kotlinx.coroutines.delay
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
    DesktopBrowse(catalog, loading, error, { if (!loading) refresh++ }, repository::series, fullscreen, toggleFullscreen, openUrl, account = account,
        autoplayStore = remember { DesktopAutoplay() }, musicRepository = account.music, windowFocused = LocalWindowInfo.current.isWindowFocused)
}

@Composable
private fun UpNext(choice: EpisodeChoice, seconds: Int, cancel: () -> Unit, play: () -> Unit) {
    var remaining by remember(choice, seconds) { mutableIntStateOf(seconds) }
    val first = remember { FocusRequester() }
    val advance by rememberUpdatedState(play)
    LaunchedEffect(choice, seconds) {
        first.requestFocus()
        while (remaining > 0) {
            delay(1000)
            remaining--
        }
        advance()
    }
    Row(Modifier.fillMaxWidth().background(Surface).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text("${choice.label}  ·  Playing in ${remaining}s", color = Muted)
            Text(choice.episode.title, color = Ink, style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TvButton("Cancel", modifier = Modifier.focusRequester(first), onClick = cancel)
        TvButton("Play now", Icons.Outlined.PlayArrow, active = true, onClick = play)
    }
}

private enum class Destination(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Outlined.Home), Search("Search", Icons.Outlined.Search), Library("My list", Icons.Outlined.BookmarkBorder), Account("Account", Icons.Outlined.Person), Settings("Settings", Icons.Outlined.Settings),
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopBrowse(catalog: Catalog?, loading: Boolean, error: String?, refresh: () -> Unit,
    series: suspend (String) -> CatalogItem, fullscreen: Boolean, toggleFullscreen: () -> Unit, openUrl: (String) -> Unit,
    player: (@Composable PlaybackTimeline.(DesktopPlayback) -> Unit)? = null,
    account: DesktopAccount = remember { DesktopAccount.configured() }, musicRepository: MusicSearchRepository? = null,
    windowFocused: Boolean = true, autoplayStore: DesktopAutoplay? = null) {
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
        val people = remember(visible) { buildPeopleIndex(visible).associateBy { it.key } }
        var trail by remember { mutableStateOf(BrowseTrail()) }
        val timeline = remember(playback) { PlaybackTimeline() }
        var toolbarHidden by remember(playback, fullscreen) { mutableStateOf(false) }
        var cancelNext by remember(playback, timeline.ended) { mutableStateOf(false) }
        var autoplay by remember(autoplayStore) { mutableStateOf(autoplayStore?.read() ?: Autoplay.Default) }
        val upcoming = remember(selected, playback, timeline.ended, autoplay) {
            if (timeline.ended && autoplay != Autoplay.Off) playback?.let { selected?.nextEpisode(it.mediaId) } else null
        }
        var creditsOpen by remember(playback) { mutableStateOf(false) }
        var statsOpen by remember(account.profile?.id) { mutableStateOf(false) }
        val creditsFocus = remember { FocusRequester() }
        fun closeCredits() {
            creditsOpen = false
            creditsFocus.requestFocus()
        }
        var reviews by remember { mutableStateOf(false) }
        var peopleMode by remember { mutableStateOf(false) }
        var music by remember { mutableStateOf(emptyMap<String, List<MusicCredit>>()) }
        var musicAttempt by remember { mutableIntStateOf(0) }
        var musicLoading by remember { mutableStateOf(false) }
        var musicError by remember { mutableStateOf(false) }
        LaunchedEffect(destination) {
            if (destination == Destination.Search && musicAttempt == 0) musicAttempt++
        }
        LaunchedEffect(musicAttempt) {
            if (musicAttempt == 0 || musicRepository == null) return@LaunchedEffect
            musicLoading = true
            musicError = false
            try {
                if (music.isEmpty()) music = musicRepository.saved().orEmpty()
                music = musicRepository.refresh()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { musicError = true }
            finally { musicLoading = false }
        }
        fun navigate(entry: Destination) {
            destination = entry
            statsOpen = false
            selected = null
            reviews = false
            trail = BrowseTrail()
        }
        fun back() {
            if (reviews) { reviews = false; return }
            trail = trail.back()
            selected = visible.firstOrNull { it.id == trail.film }
        }
        val person = people[trail.person]
        LaunchedEffect(selected?.id, destination, playback, trail, reviews, statsOpen) {
            editingText = false
            if (!statsOpen && selected == null && playback == null && person == null) navigationFocus.getValue(destination).requestFocus()
        }
        // A refresh can remove a previously selected title, just as on Android.
        LaunchedEffect(visible) {
            if ((selected != null && visible.none { it.id == selected?.id }) ||
                (trail.person != null && person == null)) navigate(destination)
        }
        LaunchedEffect(selected?.id, detailAttempt) {
            val item = selected
            detailError = null
            detailLoading = item?.type == "series"
            if (item?.type == "series") {
                try {
                    val updated = series(item.slug)
                    if (updated.available) selected = updated else navigate(destination)
                }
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
            if (playback != null) {
                timeline.status("interaction")
                if (toolbarHidden && event.key != Key.F11 && event.key != Key.Escape) {
                    toolbarHidden = false
                    return@onPreviewKeyEvent true
                }
            }
            when (event.key) {
                Key.F11 -> { toggleFullscreen(); true }
                Key.Escape -> when {
                    creditsOpen -> { closeCredits(); true }
                    upcoming != null && !cancelNext -> { cancelNext = true; true }
                    playback != null && fullscreen -> { toggleFullscreen(); true }
                    playback != null -> { playback = null; true }
                    selected != null || person != null -> { back(); true }
                    statsOpen -> { statsOpen = false; true }
                    destination != Destination.Home -> { destination = Destination.Home; true }
                    fullscreen -> { toggleFullscreen(); true }
                    else -> false
                }
                Key.DirectionUp -> if (editingText && reviews) false else focus.moveFocus(FocusDirection.Up)
                Key.DirectionDown -> if (editingText && reviews) false else focus.moveFocus(FocusDirection.Down)
                Key.DirectionLeft -> if (editingText) false else focus.moveFocus(FocusDirection.Left)
                Key.DirectionRight -> if (editingText) false else focus.moveFocus(FocusDirection.Right)
                else -> false
            }
        }) {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(24.dp).zIndex(1f))
            val playing = playback
            if (playing != null) {
                key(playing) {
                    val backFocus = remember { FocusRequester() }
                    val hiddenFocus = remember { FocusRequester() }
                    val canHide = fullscreen && timeline.playing && !creditsOpen
                    LaunchedEffect(canHide, timeline.interaction) {
                        toolbarHidden = false
                        if (canHide) {
                            delay(1600)
                            toolbarHidden = true
                        }
                    }
                    LaunchedEffect(upcoming, windowFocused, creditsOpen) {
                        if (upcoming != null && (!windowFocused || creditsOpen)) cancelNext = true
                    }
                    val reference = remember(playing) { playing.credits }
                    Column(Modifier.fillMaxSize()) {
                        AnimatedVisibility(!toolbarHidden, enter = expandVertically(tween(100)),
                            exit = shrinkVertically(tween(100))) {
                            Row(Modifier.fillMaxWidth()
                                .onPointerEvent(PointerEventType.Move) { if (!toolbarHidden) timeline.status("interaction") }
                                .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvButton("Back", Icons.AutoMirrored.Outlined.ArrowBack, Modifier.focusRequester(backFocus)) { playback = null }
                                Text(playing.title, Modifier.weight(1f), color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (reference != null) {
                                    TvButton(if (reference.type == "movie") "Spots & songs" else "Spots",
                                        modifier = Modifier.focusRequester(creditsFocus), active = creditsOpen) { creditsOpen = !creditsOpen }
                                }
                                TvButton(if (fullscreen) "Windowed" else "Fullscreen",
                                    if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, onClick = toggleFullscreen)
                                TvButton("Open in browser", Icons.AutoMirrored.Outlined.OpenInNew) {
                                    playback = null
                                    open(playing.fallbackUrl)
                                }
                            }
                        }
                        if (toolbarHidden) {
                            Box(Modifier.fillMaxWidth().height(5.dp).background(Color.Black)
                                .onPointerEvent(PointerEventType.Move) { timeline.status("interaction") }
                                .onPointerEvent(PointerEventType.Press) { timeline.status("interaction") }
                                .focusRequester(hiddenFocus).focusable())
                        }
                        val showNext = upcoming != null && !cancelNext && !creditsOpen && windowFocused
                        if (upcoming != null && showNext) {
                            UpNext(upcoming, autoplay.seconds, cancel = { cancelNext = true }) {
                                if (playback == playing && timeline.ended && !cancelNext) {
                                    selected?.desktopEpisode(upcoming.season, upcoming.episode, upcoming.startSeconds)?.let { playback = it }
                                }
                            }
                        }
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (player != null) timeline.player(playing) else {
                                    var lastUpload by remember(playing) { mutableLongStateOf(0L) }
                                    EmbeddedVideo(playing, timeline) { position, duration ->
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
                            if (creditsOpen && reference != null) {
                                DesktopCredits(reference, account.credits, timeline, open, ::closeCredits)
                            }
                        }
                    }
                    LaunchedEffect(toolbarHidden, upcoming, cancelNext) {
                        if (toolbarHidden) hiddenFocus.requestFocus()
                        else if (!creditsOpen && (upcoming == null || cancelNext)) backFocus.requestFocus()
                    }
                }
                return@Box
            }
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(178.dp).fillMaxHeight().background(Surface.copy(alpha = .5f)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BrandMark(painterResource(Res.drawable.mascot), wordmark, Modifier.padding(vertical = 20.dp), compact = true)
                    Destination.entries.forEach { entry ->
                        TvButton(entry.label, entry.icon, Modifier.fillMaxWidth().focusRequester(navigationFocus.getValue(entry)),
                            active = destination == entry && selected == null && person == null) { navigate(entry) }
                    }
                    Spacer(Modifier.weight(1f))
                    TvButton(if (fullscreen) "Windowed" else "Fullscreen", if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                        Modifier.fillMaxWidth(), onClick = toggleFullscreen)
                    Text("Alpha 34", style = MaterialTheme.typography.labelSmall, color = Muted)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val item = selected
                    when {
                        person != null -> key(person.key) {
                            DesktopProfile(person, visible, account, ::back, open) { film ->
                                trail = trail.openFilm(film.id)
                                selected = film
                            }
                        }
                        item != null && reviews -> key(item.id, account.profile?.id) {
                            DesktopReviews(item, account, ::back, { navigate(Destination.Account) }) { editingText = it }
                        }
                        item != null -> Details(item, detailLoading, detailError, ::back, { detailAttempt++ }, open,
                            { reviews = true }, { trail = trail.openPerson(item.id, personKey(it)) },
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
                        statsOpen && account.profile != null -> DesktopStats(account, visible,
                            { statsOpen = false }, { selected = it })
                        destination == Destination.Account -> AccountPanel(account, openUrl, { statsOpen = true }) { editingText = it }
                        destination == Destination.Settings -> Column(Modifier.padding(36.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            PageHeading("Settings")
                            PlaybackSettings(autoplay) { choice ->
                                autoplay = choice
                                if (autoplayStore?.save(choice) == false) {
                                    scope.launch { snackbar.showSnackbar("Could not save this setting. It applies until you close the app.") }
                                }
                            }
                            HorizontalDivider(color = Outline)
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
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedTextField(query, { query = it }, singleLine = true,
                                    label = { Text(if (peopleMode) "Creator or athlete" else "Film, person, or song") },
                                    modifier = Modifier.weight(1f).testTag("desktop-search").onFocusChanged { editingText = it.isFocused })
                                TvButton("Titles", active = !peopleMode) { peopleMode = false }
                                TvButton("People", active = peopleMode) { peopleMode = true }
                            }
                            if (peopleMode) {
                                val matches = remember(people, query) {
                                    val terms = peopleSearchTerms(query)
                                    people.values.filter { it.matches(terms) }
                                }
                                Text("${matches.size} people", color = Muted)
                                LazyVerticalGrid(GridCells.Adaptive(245.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(matches, key = { it.key }) { result ->
                                        TvButton(result.name, Icons.Outlined.Person) { trail = trail.openPerson(null, result.key) }
                                    }
                                }
                            } else {
                                val results = remember(visible, query, music) {
                                    val terms = catalogSearchTerms(query)
                                    visible.filter { it.matches(terms, music[it.id].orEmpty()) }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("${results.size} titles", color = Muted)
                                    if (musicLoading) Text("Loading song credits…", color = Muted)
                                    if (musicError) TvButton("Retry songs") { musicAttempt++ }
                                }
                                if (results.isEmpty() && !musicLoading) Text("No films found. Try another name.", color = Muted)
                                LazyVerticalGrid(GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(6.dp),
                                    modifier = Modifier.testTag("desktop-results")) {
                                    items(results, key = { it.id }) { film -> DesktopPoster(film, watched = film.id in account.watched) { selected = film } }
                                }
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
        if (films.isEmpty()) item { Column(Modifier.padding(30.dp)) { PageHeading("No films available", "Check Settings for catalog status.") } }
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
    open: (String) -> Unit, reviews: () -> Unit, profile: (String) -> Unit,
    account: DesktopAccount, toggleSaved: () -> Unit, markWatched: (String) -> Unit,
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
        film.desktopEpisode(season, episode, start)?.let(play) ?: open(source.url)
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton("Reviews", Icons.Outlined.Star, onClick = reviews)
                        if (account.profile != null) {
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
                    if (film.rating != null && film.ratingCount > 0) {
                        Text("Bangerometer  ${"%.1f".format(film.rating)}  ·  ${film.ratingCount} ratings", color = Muted)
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
        if (film.creators.isNotEmpty()) item { CreditRow("Created by", film.creators, profile) }
        if (film.starring.isNotEmpty()) item { CreditRow("Featuring", film.starring, profile) }
    }
}

@Composable
private fun CreditRow(label: String, names: List<String>, profile: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, color = Muted)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(names.filter(String::isNotBlank).distinctBy(::personKey)) { name ->
                TvButton(name, Icons.Outlined.Person, Modifier.widthIn(max = 300.dp)) { profile(name) }
            }
        }
    }
}

@Composable
private fun DesktopProfile(person: Person, films: List<CatalogItem>, account: DesktopAccount,
    back: () -> Unit, open: (String) -> Unit, select: (CatalogItem) -> Unit) {
    val first = remember { FocusRequester() }
    var retry by remember { mutableIntStateOf(0) }
    val linkState = produceState(PersonLinks(), retry) {
        value = account.people.links(person.key, force = retry > 0)
    }
    val links = linkState.value
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp),
        contentPadding = PaddingValues(vertical = 28.dp)) {
        item {
            Column(Modifier.padding(horizontal = 30.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TvButton("Back", Icons.AutoMirrored.Outlined.ArrowBack, Modifier.focusRequester(first), onClick = back)
                PageHeading(person.name, "${person.role}  ·  ${person.titles.size} " +
                    if (person.titles.size == 1) "title" else "titles")
                if (links.instagram.isNotEmpty() || links.error != null) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(links.instagram) { handle ->
                            TvButton("@$handle", Icons.AutoMirrored.Outlined.OpenInNew) { open("https://www.instagram.com/$handle/") }
                        }
                        if (links.error != null) item { TvButton("Retry social links") { retry++ } }
                    }
                }
            }
            LaunchedEffect(Unit) { first.requestFocus() }
        }
        if (person.created.isNotEmpty()) item {
            FilmRow("Created by", films.filter { it.id in person.created }, account.watched, select)
        }
        if (person.featured.isNotEmpty()) item {
            FilmRow("Featuring", films.filter { it.id in person.featured }, account.watched, select)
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
