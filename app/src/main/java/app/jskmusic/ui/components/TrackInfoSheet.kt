package app.jskmusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jskmusic.data.LibraryStore
import app.jskmusic.data.Track
import app.jskmusic.playback.PlayerController
import app.jskmusic.ui.LocalAppContainer
import app.jskmusic.ui.theme.JskColors

/**
 * Slide-up sheet with everything known about a track: artwork, credits,
 * language/year, offline state and the primary actions (play, radio, download,
 * share, like). Long-press any song row to open it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackInfoSheet(
    track: Track,
    player: PlayerController,
    library: LibraryStore,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val cache = LocalAppContainer.current.cache
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cachedIds by cache.cachedIds.collectAsStateWithLifecycle()
    val downloadingIds by cache.downloading.collectAsStateWithLifecycle()
    var liked by remember(track.id) { mutableStateOf(library.isLiked(track.id)) }

    val isCached = track.id in cachedIds
    val isDownloading = track.id in downloadingIds

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = JskColors.Surface,
        contentColor = JskColors.TextPrimary,
        dragHandle = {
            Box(
                Modifier
                    .padding(vertical = 12.dp)
                    .size(width = 42.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(JskColors.SurfaceHighest)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverArt(url = track.imageUrl, size = 96.dp, corner = 12.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = JskColors.TextPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        track.artists.ifBlank { "Unknown artist" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = JskColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // ---------------------------------------------------- actions
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PrimaryAction(
                    icon = Icons.Rounded.PlayArrow,
                    label = "Play",
                    onClick = {
                        player.play(track)
                        onDismiss()
                    }
                )
                CircleAction(
                    icon = Icons.Rounded.Radio,
                    description = "Start song radio",
                    onClick = {
                        player.startRadio(track)
                        onDismiss()
                    }
                )
                CircleAction(
                    icon = Icons.Rounded.Share,
                    description = "Share",
                    onClick = { shareTrack(context, track) }
                )
                CircleAction(
                    icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    description = if (liked) "Remove from favourites" else "Add to favourites",
                    tint = if (liked) JskColors.Accent else JskColors.TextPrimary,
                    onClick = { liked = library.toggleLike(track) }
                )
                DownloadButton(track = track, player = player, size = 40.dp)
            }

            Spacer(Modifier.height(20.dp))

            // ---------------------------------------------------- metadata
            InfoRow(Icons.Rounded.Person, "Artist", track.artists.ifBlank { "Unknown" })
            InfoRow(Icons.Rounded.Album, "Album", track.album ?: "Single")
            if (!track.year.isNullOrBlank()) {
                InfoRow(Icons.Rounded.CalendarMonth, "Year", track.year.orEmpty())
            }
            if (!track.language.isNullOrBlank()) {
                InfoRow(
                    Icons.Rounded.Language,
                    "Language",
                    track.language.replaceFirstChar { it.uppercase() }
                )
            }
            InfoRow(Icons.Rounded.GraphicEq, "Duration", formatDuration(track.durationSec))
            // Open licences require credit, so it is shown where the rest of the
            // track's provenance lives.
            if (!track.licence.isNullOrBlank()) {
                InfoRow(Icons.Rounded.VerifiedUser, "Licence", track.licence.orEmpty())
            }
            InfoRow(
                if (isCached) Icons.Rounded.CloudDone else Icons.Rounded.Download,
                "Offline",
                when {
                    isCached -> "Saved on this device"
                    isDownloading -> "Downloading…"
                    else -> "Not downloaded"
                }
            )
        }
    }
}

@Composable
private fun PrimaryAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(JskColors.Accent)
            .pressScale(0.95f, onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.Black, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun CircleAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    tint: Color = JskColors.TextPrimary
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(50))
            .background(JskColors.SurfaceHigh)
            .pressScale(0.9f, onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun InfoRow(icon: ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = JskColors.TextSecondary,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = JskColors.TextSecondary,
            modifier = Modifier.width(84.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = JskColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
