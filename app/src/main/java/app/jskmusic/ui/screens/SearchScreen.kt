package app.jskmusic.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jskmusic.data.SearchResults
import app.jskmusic.ui.LocalAppContainer
import app.jskmusic.ui.components.Chip
import app.jskmusic.ui.components.EmptyState
import app.jskmusic.ui.components.MediaCard
import app.jskmusic.ui.components.Pill
import app.jskmusic.ui.components.PlayingBars
import app.jskmusic.ui.components.SectionHeader
import app.jskmusic.ui.components.TrackRow
import app.jskmusic.ui.components.pressScale
import app.jskmusic.ui.theme.JskColors
import kotlinx.coroutines.delay

private val browseMoods = listOf(
    "Trending", "Romantic", "Workout", "Chill", "Party", "Sad", "Lo-Fi",
    "Punjabi", "Tamil", "English", "Devotional", "Retro", "Indie", "Bhojpuri"
)

private val languageFilters = listOf("All", "Hindi", "Punjabi", "Tamil", "Telugu", "English", "Bengali")

@Composable
fun SearchScreen(
    initialQuery: String?,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit
) {
    val container = LocalAppContainer.current
    val player = container.player
    val library = container.library
    val playerState by player.state.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var results by remember { mutableStateOf(SearchResults()) }
    var loading by remember { mutableStateOf(false) }
    var degradedSources by remember { mutableStateOf<List<String>>(emptyList()) }
    var emptyReason by remember { mutableStateOf("Nothing found") }
    var error by remember { mutableStateOf<String?>(null) }
    var language by rememberSaveable { mutableStateOf("All") }
    var showHistory by remember { mutableStateOf(query.isBlank()) }
    var recentSearches by remember {
        mutableStateOf(container.history.recent())
    }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        if (initialQuery.isNullOrBlank()) runCatching { focusRequester.requestFocus() }
    }

    // Debounced search: one request per pause in typing.
    LaunchedEffect(query) {
        val q = query.trim()
        error = null
        degradedSources = emptyList()
        showHistory = q.isEmpty()
        if (q.length < 2) {
            results = SearchResults()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        delay(350)
        // One call that fans out to every source in parallel, each with its own
        // deadline. Previously the sources were queried one after another, so a
        // single slow host held the whole result hostage and the screen could sit
        // on the spinner indefinitely.
        val outcome = container.api.searchEverythingDetailed(q)

        if (outcome.hasResults) {
            results = outcome.results
            degradedSources = buildList {
                if (!outcome.catalogAnswered) add("main catalogue")
                if (!outcome.openCatalogueAnswered) add("Audius / Archive")
                if (!outcome.openverseAnswered) add("Openverse")
            }
            container.history.add(q)
        } else {
            // Be specific: "no such song" and "the sources timed out" are
            // different problems and deserve different messages.
            error = if (outcome.anySourceAnswered) null else "No source answered in time."
            emptyReason = when {
                outcome.anySourceAnswered -> "Nothing found"
                else -> "Sources did not answer"
            }
        }
        loading = false
    }

    val filteredTracks = remember(results, language) {
        if (language == "All") results.tracks
        else results.tracks.filter { it.language?.equals(language, ignoreCase = true) == true }
    }
    // The API repeats albums across a result set; keep the first of each.
    val distinctAlbums = remember(results) { results.albums.distinctBy { it.id } }
    val distinctArtists = remember(results) { results.artists.distinctBy { it.id } }

    Box(Modifier.fillMaxSize().background(JskColors.Background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = if (playerState.current != null) 96.dp else 24.dp)
        ) {
            item {
                SearchField(
                    query = query,
                    onQueryChange = { query = it },
                    onBack = onBack,
                    focusRequester = focusRequester,
                    onSubmit = { keyboard?.hide() }
                )
            }

            // Thin progress line while a query is in flight — no layout jump.
            item {
                AnimatedVisibility(visible = loading && results.isEmpty, enter = fadeIn(), exit = fadeOut()) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = JskColors.Accent,
                        trackColor = JskColors.SurfaceHigh
                    )
                }
            }

            // Quietly say so when a source missed its deadline: silence would be
            // indistinguishable from "that song does not exist".
            if (degradedSources.isNotEmpty() && !loading && !showHistory) {
                item {
                    Text(
                        "Slow just now: ${degradedSources.joinToString(", ")}. " +
                            "Results may be incomplete.",
                        style = MaterialTheme.typography.labelSmall,
                        color = JskColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }

            if (showHistory) {
                if (recentSearches.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.History,
                                contentDescription = null,
                                tint = JskColors.TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Recent searches",
                                style = MaterialTheme.typography.labelLarge,
                                color = JskColors.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "Clear",
                                style = MaterialTheme.typography.labelMedium,
                                color = JskColors.TextSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        container.history.clear()
                                        recentSearches = emptyList()
                                    }
                                    .padding(4.dp)
                            )
                        }
                    }
                    items(recentSearches) { term ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { query = term }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = JskColors.TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                term,
                                style = MaterialTheme.typography.bodyLarge,
                                color = JskColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                item {
                    Column(Modifier.padding(top = 10.dp)) {
                        SectionHeader(
                            "Browse all",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(browseMoods) { mood ->
                                Chip(mood) { query = mood }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        CatalogueHint()
                    }
                }
                return@LazyColumn
            }

            when {
                error != null -> item {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = "Search failed",
                        message = error ?: "Try again in a moment."
                    )
                }

                !loading && results.isEmpty -> item {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = emptyReason,
                        message = if (emptyReason == "Nothing found") {
                            "No results for \"${query.trim()}\". Try another spelling."
                        } else {
                            "The open catalogues were unreachable just now. " +
                                "Settings → Music sources reports why."
                        }
                    )
                }

                else -> {
                    // Filter row with result counts.
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(end = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = JskColors.TextSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            items(languageFilters) { filter ->
                                Chip(label = filter, selected = language == filter) {
                                    language = filter
                                }
                            }
                        }
                    }

                    if (filteredTracks.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Songs",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = JskColors.TextPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "${filteredTracks.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = JskColors.TextSecondary
                                )
                            }
                        }
                        itemsIndexed(filteredTracks, key = { _, item -> item.id }) { index, track ->
                            val isCurrent = playerState.current?.id == track.id
                            TrackRow(
                                modifier = Modifier.animateItem(),
                                track = track,
                                isCurrent = isCurrent,
                                isPlaying = playerState.isPlaying,
                                onClick = {
                                    keyboard?.hide()
                                    player.playAt(filteredTracks, index)
                                },
                                trailing = {
                                    if (isCurrent) {
                                        PlayingBars(isPlaying = playerState.isPlaying)
                                    } else {
                                        Text(
                                            text = track.durationSec.let { s ->
                                                if (s > 0) "%d:%02d".format(s / 60, s % 60) else ""
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = JskColors.TextSecondary
                                        )
                                    }
                                }
                            )
                        }
                    }

                    if (distinctArtists.isNotEmpty()) {
                        item {
                            SectionHeader(
                                "Artists",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(distinctArtists) { artist ->
                                    MediaCard(
                                        title = artist.title,
                                        subtitle = "Artist",
                                        imageUrl = artist.imageUrl,
                                        circular = true,
                                        onClick = { onOpenArtist(artist.id) }
                                    )
                                }
                            }
                        }
                    }

                    if (distinctAlbums.isNotEmpty()) {
                        item {
                            SectionHeader(
                                "Albums",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(distinctAlbums) { album ->
                                    MediaCard(
                                        title = album.title,
                                        subtitle = album.subtitle,
                                        imageUrl = album.imageUrl,
                                        onClick = { onOpenAlbum(album.id) }
                                    )
                                }
                            }
                        }
                    }

                    if (results.playlists.isNotEmpty()) {
                        item {
                            SectionHeader(
                                "Playlists",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(results.playlists.distinctBy { it.id }) { playlist ->
                                    MediaCard(
                                        title = playlist.title,
                                        subtitle = playlist.subtitle,
                                        imageUrl = playlist.imageUrl,
                                        onClick = { onOpenPlaylist(playlist.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Inline player: you can start songs and keep browsing results.
        val current = playerState.current
        AnimatedVisibility(
            visible = current != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            if (current != null) {
                SearchMiniPlayer(
                    title = current.title,
                    subtitle = current.artists.ifBlank { "Unknown artist" },
                    imageUrl = current.imageUrl,
                    isPlaying = playerState.isPlaying,
                    isLoading = playerState.isLoading,
                    progress = if (playerState.durationMs > 0)
                        playerState.positionMs.toFloat() / playerState.durationMs else 0f,
                    onToggle = { player.togglePlayPause() },
                    onNext = { player.next() }
                )
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    focusRequester: FocusRequester,
    onSubmit: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(50))
                .pressScale { onBack() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = JskColors.TextPrimary)
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .height(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(JskColors.SurfaceHigh)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Search,
                contentDescription = null,
                tint = JskColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "Songs, artists, albums…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = JskColors.TextSecondary
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = JskColors.TextPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(JskColors.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Clear",
                    tint = JskColors.TextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            onQueryChange("")
                            runCatching { focusRequester.requestFocus() }
                        }
                )
            }
        }
    }
}

@Composable
private fun CatalogueHint() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(JskColors.SurfaceHigh)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Hindi, Punjabi, Tamil, English & more",
                    style = MaterialTheme.typography.titleMedium,
                    color = JskColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Pill("free")
            }
            Text(
                text = "Powered by JioSaavn's catalogue",
                style = MaterialTheme.typography.bodySmall,
                color = JskColors.TextSecondary
            )
        }
    }
}

@Composable
private fun SearchMiniPlayer(
    title: String,
    subtitle: String,
    imageUrl: String?,
    isPlaying: Boolean,
    isLoading: Boolean,
    progress: Float,
    onToggle: () -> Unit,
    onNext: () -> Unit
) {
    val animatedProgress by animateFloatAsState(progress.coerceIn(0f, 1f), label = "searchProgress")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(JskColors.SurfaceHighest)
    ) {
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = JskColors.Accent,
            trackColor = Color.Transparent
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            app.jskmusic.ui.components.CoverArt(url = imageUrl, size = 40.dp, corner = 6.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = JskColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = JskColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isLoading) {
                CircularProgressIndicator(
                    color = JskColors.Accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .size(22.dp)
                        .padding(end = 2.dp)
                )
            } else {
                PlayingBars(isPlaying = isPlaying, modifier = Modifier.padding(end = 8.dp))
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = JskColors.TextPrimary,
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(50))
                    .pressScale { onToggle() }
                    .padding(3.dp)
            )
            Icon(
                Icons.Rounded.SkipNext,
                contentDescription = "Next",
                tint = JskColors.TextPrimary,
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(50))
                    .pressScale { onNext() }
                    .padding(2.dp)
            )
        }
    }
}
