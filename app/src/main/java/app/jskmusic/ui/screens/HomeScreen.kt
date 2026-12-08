package app.jskmusic.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jskmusic.data.ArtistSummary
import app.jskmusic.data.HomeFeed
import app.jskmusic.data.Track
import app.jskmusic.ui.LocalAppContainer
import app.jskmusic.ui.components.Chip
import app.jskmusic.ui.components.CoverArt
import app.jskmusic.ui.components.MediaCard
import app.jskmusic.ui.components.Pill
import app.jskmusic.ui.components.PlayingBars
import app.jskmusic.ui.components.SectionHeader
import app.jskmusic.ui.components.SectionSpacing
import app.jskmusic.ui.components.SkeletonList
import app.jskmusic.ui.components.TrackInfoSheet
import app.jskmusic.ui.components.TrackRow
import app.jskmusic.ui.components.pressScale
import app.jskmusic.ui.theme.JskColors

@Composable
fun HomeScreen(
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenStudio: () -> Unit,
    onOpenAudius: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenOpenverse: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val container = LocalAppContainer.current
    val player = container.player
    val library = container.library
    val playerState by player.state.collectAsStateWithLifecycle()

    val settingsState by container.settings.state.collectAsStateWithLifecycle()
    val homeStore = container.home
    // Served from memory (or disk on cold start), so coming back from another
    // screen paints instantly instead of refetching 16 endpoints.
    val feed by homeStore.feed.collectAsStateWithLifecycle()
    var failed by remember { mutableStateOf(false) }
    var reloadToken by remember { mutableStateOf(0) }
    var language by remember { mutableStateOf("Hindi") }
    val greeting = remember { greetingForHour() }

    // `refreshing` flips only when there is nothing to show yet, so a returning
    // visit renders the cached feed immediately with no spinner at all.
    var refreshing by remember { mutableStateOf(!homeStore.hasContent) }
    val loading = refreshing && !failed

    // Pull-to-refresh state (kept simple: NestedScroll tracks the overscroll and
    // triggers a reload past a threshold).
    var pullOffset by remember { mutableStateOf(0f) }
    val pullThreshold = 180f
    val pullRotation by animateFloatAsState(
        targetValue = (pullOffset / pullThreshold).coerceIn(0f, 1f) * 360f,
        label = "pullRotation"
    )

    LaunchedEffect(reloadToken) {
        failed = false
        val hadContent = homeStore.hasContent
        refreshing = !hadContent
        val ok = homeStore.refreshIfStale(
            // Initial visit / explicit retry refresh for real; revisits reuse
            // the feed unless it is older than 15 minutes.
            maxAgeMillis = if (reloadToken == 0) 0L else 15 * 60 * 1000L
        )
        if (!ok && !hadContent) failed = true
        refreshing = false
    }

    var infoTrack by remember { mutableStateOf<Track?>(null) }

    fun playAll(tracks: List<Track>, index: Int = 0) {
        if (tracks.isEmpty()) return
        player.playTracks(tracks, index)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(
                remember {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            if (available.y < 0 && pullOffset > 0) {
                                pullOffset = (pullOffset + available.y).coerceAtLeast(0f)
                            }
                            return Offset.Zero
                        }

                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource
                        ): Offset {
                            if (available.y > 0) {
                                pullOffset = (pullOffset + available.y * 0.5f)
                                    .coerceAtMost(pullThreshold * 1.4f)
                                if (pullOffset >= pullThreshold) {
                                    pullOffset = 0f
                                    reloadToken++
                                }
                            }
                            return Offset.Zero
                        }

                        override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                            pullOffset = 0f
                            return androidx.compose.ui.unit.Velocity.Zero
                        }
                    }
                }
            )
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0C3A24), Color(0xFF071A12), JskColors.Background),
                    endY = 1000f
                )
            ),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            HomeHeader(greeting, onOpenSearch, onOpenSettings)
            if (pullOffset > 0f || refreshing) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .graphicsLayer { rotationZ = pullRotation }
                    ) {
                        CircularProgressIndicator(
                            progress = { (pullOffset / pullThreshold).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxSize(),
                            color = JskColors.Accent,
                            strokeWidth = 2.5.dp,
                            trackColor = JskColors.SurfaceHigh
                        )
                    }
                }
            }
        }

        if (loading) {
            item { SkeletonList(rows = 8, modifier = Modifier.padding(top = 16.dp)) }
            return@LazyColumn
        }
        if (failed) {
            item {
                RetryRow {
                    failed = false
                    reloadToken++
                }
            }
            return@LazyColumn
        }

        // ---------------------------------------------------- quick mix tiles
        item {
            QuickTiles(
                recent = library.recentTracks().take(4),
                likedCount = library.likedTracks().size,
                onShuffleLiked = {
                    val liked = library.likedTracks()
                    if (liked.isNotEmpty()) playAll(liked.shuffled())
                },
                onRadio = {
                    val seed = playerState.current ?: feed.trending.firstOrNull()
                    val tracks = if (seed != null) feed.trending.shuffled() else emptyList()
                    if (tracks.isNotEmpty()) playAll(tracks)
                },
                onRecent = { index ->
                    val recent = library.recentTracks()
                    if (recent.isNotEmpty()) playAll(recent, index)
                },
                spatialEnabled = settingsState.spatialEnabled,
                // Home has no toast host; the tile label itself flips to "8D on",
                // which is clearer feedback than a pill over the list.
                onToggleSpatial = { player.toggleSpatial() },
                onOpenStudio = onOpenStudio,
                onOpenAudius = onOpenAudius,
                onOpenArchive = onOpenArchive,
                onOpenOpenverse = onOpenOpenverse
            )
        }

        // ---------------------------------------------------- hero shuffle
        val heroTrack = feed.trending.firstOrNull()
        if (heroTrack != null) {
            item {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    ShuffleHero(
                        track = heroTrack,
                        isPlaying = playerState.isPlaying,
                        onPlay = { playAll(feed.trending.shuffled()) }
                    )
                }
            }
        }

        // ---------------------------------------------------- language tabs
        if (feed.languages.isNotEmpty()) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(feed.languages.keys.toList()) { key ->
                        Chip(label = key, selected = language == key) {
                            language = key
                        }
                    }
                }
            }
            val languageTracks = feed.languages[language].orEmpty()
            if (languageTracks.isNotEmpty()) {
                item {
                    Column {
                        SectionHeader(
                            "$language picks",
                            action = "See all",
                            onAction = { onOpenCategory(language) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(languageTracks) { index, track ->
                                TrackCard(track) {
                                    playAll(languageTracks, index)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---------------------------------------------------- jump back in
        val recent = library.recentTracks()
        if (recent.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = SectionSpacing)) {
                    SectionHeader(
                        "Jump back in",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        recent.take(2).forEachIndexed { index, track ->
                            RecentCard(
                                track = track,
                                modifier = Modifier.weight(1f)
                            ) { playAll(recent, index) }
                        }
                    }
                }
            }
        }

        // ---------------------------------------------------- trending list
        if (feed.trending.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = SectionSpacing)) {
                    SectionHeader(
                        "Trending now",
                        action = "Play all",
                        onAction = { playAll(feed.trending) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    feed.trending.take(8).forEachIndexed { index, track ->
                        val isCurrent = playerState.current?.id == track.id
                        TrackRow(
                            modifier = Modifier.animateItem(),
                            track = track,
                            isCurrent = isCurrent,
                            isPlaying = playerState.isPlaying,
                            onClick = { playAll(feed.trending, index) },
                            onLongClick = { infoTrack = track },
                            trailing = {
                                if (isCurrent) {
                                    PlayingBars(isPlaying = playerState.isPlaying)
                                } else {
                                    Text(
                                        "${index + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = JskColors.TextSecondary
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        // ---------------------------------------------------- albums
        if (feed.albums.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = SectionSpacing)) {
                    SectionHeader(
                        "Popular albums",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(feed.albums.distinctBy { it.id }) { album ->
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
        }

        // ---------------------------------------------------- artists
        if (feed.artists.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = SectionSpacing)) {
                    SectionHeader(
                        "Artists for you",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(feed.artists.distinctBy { it.id }) { artist: ArtistSummary ->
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
        }

        // ---------------------------------------------------- playlists
        if (feed.playlists.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = SectionSpacing)) {
                    SectionHeader(
                        "Made for you",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(feed.playlists.distinctBy { it.id }) { playlist ->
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

        // ---------------------------------------------------- icon grid
        if (feed.shelves.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = SectionSpacing)) {
                    SectionHeader(
                        "Browse categories",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        feed.shelves.keys.chunked(2).forEach { pair ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { title ->
                                    val tracks = feed.shelves[title].orEmpty()
                                    CategoryTile(
                                        title = title,
                                        imageUrl = tracks.firstOrNull()?.imageUrl,
                                        count = tracks.size,
                                        modifier = Modifier.weight(1f)
                                    ) { onOpenCategory(title) }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // ---------------------------------------------------- mood carousels
        feed.shelves.forEach { (title, tracks) ->
            if (tracks.isNotEmpty()) {
                item(key = "shelf-$title") {
                    Column(Modifier.padding(top = 18.dp)) {
                        SectionHeader(
                            title,
                            action = "See all",
                            onAction = { onOpenCategory(title) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(tracks) { index, track ->
                                TrackCard(track) { playAll(tracks, index) }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Music by JioSaavn · JSK Music is free, forever",
                style = MaterialTheme.typography.labelSmall,
                color = JskColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 26.dp)
            )
        }
    }

    infoTrack?.let { selected ->
        TrackInfoSheet(
            track = selected,
            player = player,
            library = library,
            onDismiss = { infoTrack = null }
        )
    }
}

private fun greetingForHour(hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): String =
    when (hour) {
        in 4..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Late night vibes"
    }

@Composable
private fun HomeHeader(greeting: String, onOpenSearch: () -> Unit, onOpenSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = greeting.ifBlank { "JSK" },
                style = MaterialTheme.typography.bodySmall,
                color = JskColors.TextSecondary
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "JSK",
                    style = MaterialTheme.typography.displaySmall,
                    color = JskColors.Accent,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1).sp
                )
                Spacer(Modifier.width(8.dp))
                Pill("free")
            }
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(50))
                .background(JskColors.SurfaceHigh)
                .pressScale { onOpenSearch() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Search, "Search", tint = JskColors.TextPrimary)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(50))
                .background(JskColors.SurfaceHigh)
                .pressScale { onOpenSettings() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Settings, "Settings", tint = JskColors.TextPrimary)
        }
    }
}

@Composable
private fun QuickTiles(
    recent: List<Track>,
    likedCount: Int,
    onShuffleLiked: () -> Unit,
    onRadio: () -> Unit,
    onRecent: (Int) -> Unit,
    spatialEnabled: Boolean,
    onToggleSpatial: () -> Unit,
    onOpenStudio: () -> Unit,
    onOpenAudius: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenOpenverse: () -> Unit
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickTile(
                label = "Shuffle\n${if (likedCount > 0) "$likedCount liked" else "discover"}",
                icon = { Icon(Icons.Rounded.Shuffle, null, tint = Color.Black) },
                modifier = Modifier.weight(1f),
                onClick = if (likedCount > 0) onShuffleLiked else onRadio
            )
            QuickTile(
                label = "Radio",
                icon = { Icon(Icons.Rounded.Bolt, null, tint = Color.Black) },
                modifier = Modifier.weight(1f),
                onClick = onRadio
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickTile(
                label = if (spatialEnabled) "8D\non" else "8D\naudio",
                icon = { Icon(Icons.Rounded.GraphicEq, null, tint = if (spatialEnabled) Color.Black else JskColors.TextPrimary) },
                modifier = Modifier.weight(1f),
                accent = spatialEnabled,
                onClick = onToggleSpatial
            )
            QuickTile(
                label = "Studio",
                icon = { Icon(Icons.Rounded.Tune, null, tint = JskColors.TextPrimary) },
                modifier = Modifier.weight(1f),
                accent = false,
                onClick = onOpenStudio
            )
            QuickTile(
                label = "Audius\nopen",
                icon = { Icon(Icons.Rounded.Public, null, tint = JskColors.TextPrimary) },
                modifier = Modifier.weight(1f),
                accent = false,
                onClick = onOpenAudius
            )
            QuickTile(
                label = "Archive\npublic",
                icon = { Icon(Icons.Rounded.Waves, null, tint = JskColors.TextPrimary) },
                modifier = Modifier.weight(1f),
                accent = false,
                onClick = onOpenArchive
            )
            QuickTile(
                label = "Openverse\nCC audio",
                icon = { Icon(Icons.Rounded.TravelExplore, null, tint = JskColors.TextPrimary) },
                modifier = Modifier.weight(1f),
                accent = false,
                onClick = onOpenOpenverse
            )
        }
        if (recent.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                recent.forEachIndexed { index, track ->
                    RecentCard(track = track, modifier = Modifier.weight(1f)) { onRecent(index) }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(
    label: String,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (accent) Brush.linearGradient(listOf(JskColors.Accent, JskColors.AccentDim))
                else Brush.linearGradient(listOf(JskColors.SurfaceHigh, JskColors.Surface))
            )
            .pressScale(0.96f, onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = if (accent) Color.Black else JskColors.TextPrimary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ShuffleHero(track: Track, isPlaying: Boolean, onPlay: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF1F5A3B), JskColors.SurfaceHigh)
                )
            )
            .clickable(onClick = onPlay)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Gentle "breathing" on the artwork while audio is running, so the hero
        // visibly reacts to playback instead of sitting still.
        val breathe = rememberInfiniteTransition(label = "heroBreathe")
        val scale by breathe.animateFloat(
            initialValue = 1f,
            targetValue = if (isPlaying) 1.06f else 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "heroScale"
        )
        CoverArt(
            url = track.imageUrl,
            size = 64.dp,
            corner = 10.dp,
            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "Shuffle the charts",
                style = MaterialTheme.typography.titleMedium,
                color = JskColors.TextPrimary
            )
            Text(
                text = "A random mix from today's top songs",
                style = MaterialTheme.typography.bodySmall,
                color = JskColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(50))
                .background(JskColors.Accent)
                .pressScale { onPlay() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = "Play",
                tint = Color.Black,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun RecentCard(track: Track, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(JskColors.SurfaceHigh)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(url = track.imageUrl, size = 52.dp, corner = 8.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.labelLarge,
            color = JskColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp)
        )
    }
}

@Composable
private fun CategoryTile(
    title: String,
    imageUrl: String?,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(72.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(JskColors.SurfaceHigh)
            .clickable(onClick = onClick)
    ) {
        CoverArt(
            url = imageUrl,
            size = 72.dp,
            corner = 10.dp,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = JskColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 12.dp, end = 60.dp)
        )
    }
}

@Composable
private fun TrackCard(track: Track, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(132.dp)
            .clip(RoundedCornerShape(10.dp))
    ) {
        CoverArt(
            url = track.imageUrl,
            size = 132.dp,
            corner = 10.dp,
            modifier = Modifier.pressScale(0.93f, onClick)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleMedium,
            color = JskColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = track.artists.ifBlank { "Unknown artist" },
            style = MaterialTheme.typography.bodySmall,
            color = JskColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RetryRow(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Can't reach the music service",
            style = MaterialTheme.typography.titleMedium,
            color = JskColors.TextPrimary
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Check your connection and try again.",
            style = MaterialTheme.typography.bodySmall,
            color = JskColors.TextSecondary
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Retry",
            style = MaterialTheme.typography.labelLarge,
            color = JskColors.Accent,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(JskColors.SurfaceHigh)
                .clickable(onClick = onRetry)
                .padding(horizontal = 20.dp, vertical = 8.dp)
        )
    }
}
