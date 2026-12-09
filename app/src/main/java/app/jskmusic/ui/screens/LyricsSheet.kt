package app.jskmusic.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.jskmusic.data.LyricLine
import app.jskmusic.data.Lyrics
import app.jskmusic.data.Track
import app.jskmusic.ui.LocalAppContainer
import app.jskmusic.ui.components.pressScale
import app.jskmusic.ui.theme.JskColors
import app.jskmusic.ui.theme.LocalAccent

/**
 * Lyrics from LRCLIB, shown in a sheet over the player.
 *
 * When the database has timings the current line is highlighted and followed
 * automatically; otherwise the text is just readable and scrollable.
 */
@Composable
fun LyricsSheet(
    track: Track,
    positionMs: Long,
    onDismiss: () -> Unit,
    /** Tap a timed line to jump to it. Null disables the behaviour. */
    onSeekTo: ((Long) -> Unit)? = null
) {
    val container = LocalAppContainer.current
    var lyrics by remember(track.id) { mutableStateOf<Lyrics?>(null) }
    var loading by remember(track.id) { mutableStateOf(true) }

    LaunchedEffect(track.id) {
        loading = true
        lyrics = container.api.lyrics.find(
            title = track.title,
            artist = track.artists,
            durationSec = track.durationSec
        )
        loading = false
    }

    LyricsSheetScaffold(track = track, onDismiss = onDismiss) {
        when {
            loading -> Box(
                Modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = JskColors.Accent, strokeWidth = 2.5.dp)
            }

            lyrics == null || lyrics?.lines.isNullOrEmpty() -> Column(
                Modifier.fillMaxWidth().padding(vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "No lyrics for this one",
                    style = MaterialTheme.typography.titleMedium,
                    color = JskColors.TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "LRCLIB covers a lot, but not everything. The song still plays.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JskColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }

            else -> {
                val timed = lyrics!!.timed
                val synced = lyrics!!.synced && timed.isNotEmpty()
                // Untimed lyrics have no timestamps at all, so they still have to
                // be rendered (and be scrollable) — just without a highlight.
                val displayLines = if (synced) timed else lyrics!!.lines.map { LyricLine(-1L, it) }
                val activeIndex = if (synced) {
                    LyricTracker.activeIndex(timed, positionMs)
                } else {
                    -1
                }
                val listState = rememberLazyListState()

                // Compose's own smooth scroll is used rather than animating each
                // line's offset: it runs on the list's own frame clock, so it does
                // not fight the user's fling, and it survives the item being
                // recycled mid-animation. `animateScrollToItem` is a *snap* in
                // comparison and is what made the old panel lurch line by line.
                var viewportPx by remember { mutableIntStateOf(0) }
                var following by remember { mutableStateOf(true) }
                var lineHeight by remember { mutableFloatStateOf(48f) }

                // If the user drags, stop following them around until the current
                // line changes: yanking the list back mid-scroll is maddening, and
                // treating a deliberate scroll as "I want to read ahead" is what
                // every karaoke UI does.
                //
                // This watches *drag interactions*, not `isScrollInProgress` —
                // our own programmatic scroll also flips that flag, so using it
                // would make the panel stop following itself after one line.
                LaunchedEffect(listState) {
                    listState.interactionSource.interactions.collect { interaction ->
                        if (interaction is DragInteraction.Start) following = false
                    }
                }
                LaunchedEffect(activeIndex) {
                    // Re-arm after the song moves on, but never mid-drag.
                    if (activeIndex >= 0 && !listState.isScrollInProgress) following = true
                }

                LaunchedEffect(activeIndex, viewportPx, following, synced) {
                    if (!synced || activeIndex < 0 || !following || viewportPx == 0) return@LaunchedEffect
                    val target = LyricTracker.scrollAnchor(
                        lines = timed,
                        activeIndex = activeIndex,
                        viewportPx = viewportPx,
                        lineHeights = { lineHeight }
                    )
                    runCatching {
                        listState.animateScrollToItem(target.index, target.offsetPx)
                    }.onFailure {
                        // A stale index after a track change is harmless; just snap.
                        runCatching { listState.scrollToItem(target.index) }
                    }
                }

                Box(Modifier.fillMaxHeight(0.78f)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(JskColors.SurfaceHighest, Color.Transparent)
                                )
                            )
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, JskColors.SurfaceHighest)
                                )
                            )
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { viewportPx = it.height },
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            // Room above the first and below the last line so any
                            // line can reach the reading position, even the first.
                            top = 24.dp,
                            bottom = 120.dp
                        )
                    ) {
                        itemsIndexed(displayLines) { index, line ->
                            val isActive = synced && index == activeIndex
                            // Distance from the active line drives the shrink, so
                            // the panel reads like a column of text receding rather
                            // than a list of links switching on and off.
                            val distance = if (activeIndex < 0) 2 else (index - activeIndex)
                            val emphasis = when {
                                isActive -> 1f
                                distance in -1..1 -> 0.72f
                                else -> 0.52f
                            }

                            val alpha by animateFloatAsState(
                                targetValue = emphasis,
                                animationSpec = tween(320, easing = FastOutSlowInEasing),
                                label = "lyricAlpha"
                            )
                            val scale by animateFloatAsState(
                                targetValue = if (isActive) 1f else 0.94f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioLowBouncy,
                                    stiffness = Spring.StiffnessLow
                                ),
                                label = "lyricScale"
                            )
                            val lift by animateFloatAsState(
                                targetValue = if (isActive) 1f else 0f,
                                animationSpec = tween(320, easing = FastOutSlowInEasing),
                                label = "lyricLift"
                            )

                            Text(
                                text = line.text,
                                style = if (isActive) {
                                    MaterialTheme.typography.titleMedium
                                } else {
                                    MaterialTheme.typography.bodyLarge
                                },
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                color = (if (isActive) LocalAccent.current else JskColors.TextPrimary)
                                    .copy(alpha = alpha),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    // Tapping a line jumps playback there — the
                                    // obvious gesture, and the one that makes the
                                    // panel usable rather than read-only.
                                    .let { base ->
                                        if (synced && onSeekTo != null) {
                                            base.clickable {
                                                onSeekTo(line.timeMs)
                                                following = true
                                            }
                                        } else base
                                    }
                                    .onSizeChanged { if (isActive) lineHeight = it.height.toFloat() }
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        // Scale from the left edge: lyrics are
                                        // left-aligned, and centre-scaling would
                                        // drift them sideways as they shrink.
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    }
                                    .padding(vertical = (10 + lift * 4).dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Shared sheet chrome so the lyrics panel matches the rest of the app. */
@Composable
private fun LyricsSheetScaffold(
    track: Track,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.86f)
            .background(
                JskColors.SurfaceHighest,
                RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
            )
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .fillMaxWidth(0.18f)
                    .height(4.dp)
                    .background(JskColors.TextSecondary.copy(alpha = 0.35f), RoundedCornerShape(50))
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "LYRICS",
                style = MaterialTheme.typography.labelSmall,
                color = JskColors.TextSecondary
            )
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                color = JskColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.artists,
                style = MaterialTheme.typography.bodySmall,
                color = JskColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            content()
            Spacer(Modifier.height(4.dp))
            Text(
                "Close",
                style = MaterialTheme.typography.labelLarge,
                color = JskColors.Accent,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(0.96f, onDismiss)
                    .padding(vertical = 10.dp)
            )
        }
    }
}
