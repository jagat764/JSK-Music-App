package app.jskmusic.ui

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.jskmusic.AppContainer
import app.jskmusic.data.CrashLog
import app.jskmusic.data.Track
import app.jskmusic.playback.PlayerController
import app.jskmusic.ui.components.CoverArt
import app.jskmusic.ui.components.CrashReportDialog
import app.jskmusic.ui.components.PlayingBars
import app.jskmusic.ui.theme.JskColors
import app.jskmusic.ui.screens.AlbumScreen
import app.jskmusic.ui.screens.ArtistScreen
import app.jskmusic.ui.screens.HomeScreen
import app.jskmusic.ui.screens.LibraryScreen
import app.jskmusic.ui.screens.RemotePlaylistScreen
import app.jskmusic.ui.screens.SearchScreen
import app.jskmusic.ui.screens.SettingsScreen
import app.jskmusic.ui.screens.UserPlaylistScreen
import app.jskmusic.ui.screens.ArchiveScreen
import app.jskmusic.ui.screens.OpenverseScreen
import app.jskmusic.ui.screens.AudiusScreen
import app.jskmusic.ui.screens.CategoryScreen
import app.jskmusic.ui.screens.StudioScreen
import app.jskmusic.ui.screens.NowPlayingScreen

@Composable
fun JskRoot(container: AppContainer) {
    CompositionLocalProvider(LocalAppContainer provides container) {
        JskRootContent(container)
    }
}

@Composable
private fun JskRootContent(container: AppContainer) {
    val navController = rememberNavController()
        val player = container.player
        val playerState by player.state.collectAsStateWithLifecycle()
        // Surface a crash from the previous run, once, with the real stack trace.
        var crashReport by remember {
            mutableStateOf(if (CrashLog.hasCrash()) CrashLog.read() else null)
        }

        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route

        Box(
            Modifier
                .fillMaxSize()
                .background(JskColors.Background)
        ) {
            Scaffold(
                containerColor = JskColors.Background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (currentRoute != Routes.PLAYER) JskBottomBar(
                        currentRoute = currentRoute,
                        navController = navController,
                        player = player,
                        currentTrack = playerState.current,
                        isPlaying = playerState.isPlaying,
                        progress = if (playerState.durationMs > 0)
                            (playerState.positionMs.toFloat() / playerState.durationMs).coerceIn(0f, 1f)
                        else 0f
                    )
                }
            ) { padding ->
                NavHost(
                    navController = navController,
                    startDestination = Routes.HOME,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = padding.calculateBottomPadding()),
                    enterTransition = { fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 24 } },
                    exitTransition = { fadeOut(tween(140)) },
                    popEnterTransition = { fadeIn(tween(180)) },
                    popExitTransition = { fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 24 } }
                ) {
                    composable(Routes.HOME) {
                        HomeScreen(
                            onOpenAlbum = { navController.navigate(Routes.album(it)) },
                            onOpenArtist = { navController.navigate(Routes.artist(it)) },
                            onOpenPlaylist = { navController.navigate(Routes.remotePlaylist(it)) },
                            onOpenSearch = { navController.navigate(Routes.search()) },
                            onOpenPlayer = { navController.navigate(Routes.PLAYER) },
                            onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                            onOpenCategory = { navController.navigate(Routes.category(it)) },
                            onOpenStudio = { navController.navigate(Routes.STUDIO) },
                            onOpenAudius = { navController.navigate(Routes.AUDIUS) },
                            onOpenArchive = { navController.navigate(Routes.ARCHIVE) },
                            onOpenOpenverse = { navController.navigate(Routes.OPENVERSE) }
                        )
                    }
                    composable(
                        route = Routes.SEARCH,
                        arguments = listOf(navArgument("q") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        })
                    ) { entry ->
                        SearchScreen(
                            initialQuery = entry.arguments?.getString("q"),
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = { navController.navigate(Routes.album(it)) },
                            onOpenArtist = { navController.navigate(Routes.artist(it)) },
                            onOpenPlaylist = { navController.navigate(Routes.remotePlaylist(it)) }
                        )
                    }
                    composable(Routes.LIBRARY) {
                        LibraryScreen(
                            onOpenUserPlaylist = { navController.navigate(Routes.userPlaylist(it)) }
                        )
                    }
                    composable(Routes.ALBUM) { entry ->
                        AlbumScreen(
                            albumId = entry.arguments?.getString("id").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onOpenArtist = { navController.navigate(Routes.artist(it)) }
                        )
                    }
                    composable(Routes.ARTIST) { entry ->
                        ArtistScreen(
                            artistId = entry.arguments?.getString("id").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = { navController.navigate(Routes.album(it)) }
                        )
                    }
                    composable(Routes.REMOTE_PLAYLIST) { entry ->
                        RemotePlaylistScreen(
                            playlistId = entry.arguments?.getString("id").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onOpenArtist = { navController.navigate(Routes.artist(it)) }
                        )
                    }
                    composable(Routes.USER_PLAYLIST) { entry ->
                        UserPlaylistScreen(
                            playlistId = entry.arguments?.getString("id").orEmpty(),
                            onBack = { navController.popBackStack() }
                        )
                    }
                    // Full-screen player: also handles the system back gesture by
                    // popping this destination instead of closing the app.
                    composable(Routes.PLAYER) {
                        NowPlayingScreen(onBack = { navController.popBackStack() })
                    }
                    composable(
                        route = Routes.CATEGORY,
                        arguments = listOf(navArgument("title") {
                            type = NavType.StringType
                            defaultValue = ""
                        })
                    ) { entry ->
                        CategoryScreen(
                            title = entry.arguments?.getString("title").orEmpty(),
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(Routes.STUDIO) {
                        StudioScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.AUDIUS) {
                        AudiusScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.ARCHIVE) {
                        ArchiveScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.OPENVERSE) {
                        OpenverseScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(onBack = { navController.popBackStack() })
                    }
                }
            }

            crashReport?.let { report ->
                CrashReportDialog(report = report, onDismiss = { crashReport = null })
            }
        }
    }

/**
 * `route` is what we navigate to; `pattern` is the route pattern Navigation uses
 * for the destination, which is what `currentBackStackEntry.destination.route`
 * reports. They differ only for screens with optional arguments (Search).
 */
private data class BottomDestination(
    val route: String,
    val pattern: String,
    val label: String,
    val icon: ImageVector
)

private val bottomDestinations = listOf(
    BottomDestination(Routes.HOME, Routes.HOME, "Home", Icons.Rounded.Home),
    BottomDestination(Routes.search(), Routes.SEARCH, "Search", Icons.Rounded.Search),
    BottomDestination(Routes.LIBRARY, Routes.LIBRARY, "Library", Icons.Rounded.LibraryMusic)
)

private val tabPatterns = bottomDestinations.map { it.pattern }.toSet()

@Composable
private fun JskBottomBar(
    currentRoute: String?,
    navController: NavHostController,
    player: PlayerController,
    currentTrack: Track?,
    isPlaying: Boolean,
    progress: Float
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Mini player only on tab screens — detail screens are full-bleed.
        AnimatedVisibility(
            visible = currentTrack != null && currentRoute in tabPatterns,
            enter = slideInVertically { it },
            exit = slideOutVertically { it }
        ) {
            if (currentTrack != null) {
                MiniPlayer(
                    track = currentTrack,
                    isPlaying = isPlaying,
                    progress = progress,
                    onOpen = { navController.navigate(Routes.PLAYER) },
                    onToggle = { player.togglePlayPause() },
                    onNext = { player.next() }
                )
            }
        }

        NavigationBar(
            containerColor = JskColors.Background,
            contentColor = JskColors.TextSecondary,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0),
            modifier = Modifier.fillMaxWidth()
        ) {
            bottomDestinations.forEach { destination ->
                val selected = currentRoute == destination.pattern ||
                    (currentRoute == null && destination.pattern == Routes.HOME)
                NavigationBarItem(
                    selected = selected,
                    onClick = {
                        if (!selected) {
                            navController.navigate(destination.route) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = destination.icon,
                            contentDescription = destination.label,
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    label = { Text(destination.label, style = MaterialTheme.typography.labelSmall) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = JskColors.TextPrimary,
                        selectedTextColor = JskColors.TextPrimary,
                        unselectedIconColor = JskColors.TextSecondary,
                        unselectedTextColor = JskColors.TextSecondary,
                        indicatorColor = JskColors.SurfaceHigh
                    )
                )
            }
        }
        Spacer(Modifier.height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()))
    }
}

@Composable
private fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(JskColors.SurfaceHigh)
            .clickable(onClick = onOpen)
    ) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = JskColors.TextPrimary,
            trackColor = Color.Transparent
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverArt(url = track.imageUrl, size = 40.dp, corner = 6.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PlayingBars(
                    isPlaying = isPlaying,
                    modifier = Modifier.padding(end = 2.dp)
                )
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onToggle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = JskColors.TextPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onNext),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = JskColors.TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
