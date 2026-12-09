package app.jskmusic.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.jskmusic.playback.PlayerController
import app.jskmusic.ui.LocalAppContainer
import app.jskmusic.ui.components.CoverArt
import app.jskmusic.ui.components.LikeButton
import app.jskmusic.ui.components.TrackOverflow
import app.jskmusic.ui.components.formatTime
import app.jskmusic.ui.components.shareTrack
import app.jskmusic.ui.theme.JskColors
import app.jskmusic.ui.theme.LocalAccent
import kotlinx.coroutines.delay

@Composable
fun NowPlayingScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val player = container.player
    val library = container.library
    val state by player.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    // Local confirmation message (kept simple instead of wiring a SnackbarHost
    // through the whole player).
    val onToast: (String) -> Unit = { message -> toast = message }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1800)
            toast = null
        }
    }

    // Local progress so the slider animates smoothly between player updates.
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

    val knownDuration = state.durationMs.takeIf { it > 0 }
        ?: state.current?.durationMs
        ?: 0L

    // Re-sync whenever the player reports a new position (seek, track change).
    LaunchedEffect(state.positionMs, state.current?.id) {
        if (!dragging) sliderPosition = state.positionMs.toFloat()
    }

    // Tick forward locally while playing so the bar does not stutter.
    LaunchedEffect(state.isPlaying, dragging, knownDuration) {
        val max = if (knownDuration > 0) knownDuration.toFloat() else Float.MAX_VALUE
        while (state.isPlaying && !dragging) {
            delay(500)
            sliderPosition = (sliderPosition + 500f).coerceAtMost(max)
        }
    }

    val track = state.current
    val max = if (knownDuration > 0) knownDuration.toFloat() else 1f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1B2E24), Color(0xFF0A0A0A), JskColors.Background),
                    endY = 1400f
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // ---------------------------------------------------------- top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        "Close player",
                        tint = JskColors.TextPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "PLAYING FROM",
                        style = MaterialTheme.typography.labelSmall,
                        color = JskColors.TextSecondary,
                        fontSize = 9.sp
                    )
                    Text(
                        track?.album ?: "JSK Music",
                        style = MaterialTheme.typography.labelLarge,
                        color = JskColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { showQueue = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", tint = JskColors.TextPrimary)
                }
            }

            if (track == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Nothing playing yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = JskColors.TextSecondary
                    )
                }
                return@Column
            }

            Spacer(Modifier.height(16.dp))

            // ---------------------------------------------------------- artwork
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp)
            ) {
                CoverArt(
                    url = track.imageUrl,
                    size = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    corner = 14.dp
                )
            }

            Spacer(Modifier.height(22.dp))

            // ---------------------------------------------------------- metadata
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = JskColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = track.artists.ifBlank { "Unknown artist" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = JskColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LikeButton(track, library, tint = JskColors.TextPrimary)
                TrackOverflow(track, library, player)
            }

            Spacer(Modifier.height(12.dp))

            // ---------------------------------------------------------- seek bar
            Column(Modifier.padding(horizontal = 26.dp)) {
                Slider(
                    value = sliderPosition.coerceIn(0f, max),
                    onValueChange = {
                        dragging = true
                        sliderPosition = it
                    },
                    onValueChangeFinished = {
                        player.seekTo(sliderPosition.toLong())
                        dragging = false
                    },
                    valueRange = 0f..max,
                    colors = SliderDefaults.colors(
                        thumbColor = JskColors.TextPrimary,
                        activeTrackColor = JskColors.TextPrimary,
                        inactiveTrackColor = JskColors.SurfaceHighest
                    )
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        formatTime(sliderPosition.toLong()),
                        style = MaterialTheme.typography.labelMedium,
                        color = JskColors.TextSecondary
                    )
                    Text(
                        formatTime(max.toLong()),
                        style = MaterialTheme.typography.labelMedium,
                        color = JskColors.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // ---------------------------------------------------------- transport
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconAction(
                    icon = Icons.Rounded.Shuffle,
                    active = state.shuffle,
                    contentDescription = "Shuffle",
                    onClick = { player.toggleShuffle() }
                )
                IconAction(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    large = true,
                    onClick = { player.previous() }
                )
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clip(RoundedCornerShape(50))
                        .background(JskColors.TextPrimary)
                        .clickable { player.togglePlayPause() },
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
                IconAction(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    large = true,
                    onClick = { player.next() }
                )
                IconAction(
                    icon = if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    active = state.repeat != 0,
                    contentDescription = "Repeat",
                    onClick = { player.cycleRepeat() }
                )
            }

            Spacer(Modifier.weight(1f))

            // ---------------------------------------------------------- bottom actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 30.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconAction(
                    icon = Icons.AutoMirrored.Rounded.Article,
                    contentDescription = "Lyrics",
                    onClick = { showLyrics = true }
                )
                IconAction(
                    icon = Icons.Rounded.Bedtime,
                    active = state.sleepTimerEndsAt > 0,
                    contentDescription = "Sleep timer",
                    onClick = { showSleep = true }
                )
                IconAction(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Up next",
                    onClick = { showQueue = true }
                )
                IconAction(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share",
                    onClick = { shareTrack(context, track) }
                )
                // 8D audio: a live toggle on the stream, right where you would look.
                val settingsState by LocalAppContainer.current.settings.state
                    .collectAsStateWithLifecycle()
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (settingsState.spatialEnabled) JskColors.Accent
                            else JskColors.SurfaceHigh
                        )
                        .clickable {
                            val on = player.toggleSpatial()
                            onToast(if (on) "8D audio on — headphones recommended" else "8D off")
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "8D",
                        color = if (settingsState.spatialEnabled) Color.Black else JskColors.TextSecondary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                // Playback speed: 0.5x – 2x, tap to cycle.
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(50))
                        .background(JskColors.SurfaceHigh)
                        .clickable {
                            val next = when {
                                state.speed < 0.99f -> 1f
                                state.speed < 1.24f -> 1.25f
                                state.speed < 1.49f -> 1.5f
                                state.speed < 1.9f -> 2f
                                else -> 0.75f
                            }
                            player.setSpeed(next)
                            onToast("Speed ${next}x")
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.speed == 1f) "1x" else "${state.speed}x",
                        color = if (state.speed == 1f) JskColors.TextSecondary else JskColors.Accent,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Lightweight confirmation pill (kept local instead of a SnackbarHost).
        androidx.compose.animation.AnimatedVisibility(
            visible = toast != null,
            enter = androidx.compose.animation.fadeIn() +
                androidx.compose.animation.slideInVertically { -it },
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 54.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(JskColors.SurfaceHighest)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    toast.orEmpty(),
                    color = JskColors.TextPrimary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }

    if (state.error != null && track != null) {
        AlertDialog(
            onDismissRequest = { },
            containerColor = JskColors.SurfaceHighest,
            title = { Text("Playback problem", color = JskColors.TextPrimary) },
            text = { Text(state.error ?: "", color = JskColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { player.next() }) {
                    Text("Skip track", color = JskColors.Accent)
                }
            }
        )
    }

    if (showQueue) {
        QueueSheet(
            player = player,
            library = library,
            onDismiss = { showQueue = false }
        )
    }

    if (showLyrics && track != null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            // The area above the sheet dismisses it, which is what a tap there
            // should do anyway.
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable { showLyrics = false }
            )
            LyricsSheet(
                track = track,
                positionMs = state.positionMs,
                onDismiss = { showLyrics = false },
                onSeekTo = { player.seekTo(it) }
            )
        }
    }

    if (showSleep) {
        SleepTimerDialog(
            onDismiss = { showSleep = false },
            onPick = { minutes ->
                player.sleepTimer(minutes)
                showSleep = false
            }
        )
    }
}

@Composable
private fun IconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    large: Boolean = false
) {
    // Follows the artwork's colour, like the rest of the accents on this screen.
    val accent = LocalAccent.current
    Box(
        modifier = Modifier
            .size(if (large) 52.dp else 44.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) accent else JskColors.TextPrimary,
            modifier = Modifier.size(if (large) 34.dp else 24.dp)
        )
    }
}

@Composable
private fun QueueSheet(
    player: PlayerController,
    library: app.jskmusic.data.LibraryStore,
    onDismiss: () -> Unit
) {
    val state by player.state.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JskColors.SurfaceHighest,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Up next", color = JskColors.TextPrimary, modifier = Modifier.weight(1f))
                Text(
                    "${state.queue.size} songs",
                    style = MaterialTheme.typography.labelMedium,
                    color = JskColors.TextSecondary
                )
            }
        },
        text = {
            LazyColumn(modifier = Modifier.height(420.dp)) {
                itemsIndexed(state.queue, key = { index, _ -> index }) { index, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { player.play(track) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CoverArt(url = track.imageUrl, size = 42.dp, corner = 6.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (index == state.currentIndex) JskColors.Accent else JskColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                track.artists.ifBlank { "Unknown artist" },
                                style = MaterialTheme.typography.bodySmall,
                                color = JskColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        TrackOverflow(track, library, player)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = JskColors.Accent) }
        }
    )
}

@Composable
private fun SleepTimerDialog(onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JskColors.SurfaceHighest,
        title = { Text("Sleep timer", color = JskColors.TextPrimary) },
        text = {
            Column {
                listOf(5, 10, 15, 30, 45, 60).forEach { minutes ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPick(minutes) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = JskColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "$minutes minutes",
                            color = JskColors.TextPrimary,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onPick(0) }
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        "Turn off timer",
                        color = JskColors.Danger,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = JskColors.TextSecondary)
            }
        }
    )
}
