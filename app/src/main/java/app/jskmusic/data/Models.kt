package app.jskmusic.data

import kotlinx.serialization.Serializable

/**
 * App-level models. These are what the UI and the player work with, and they
 * are serializable so they can be persisted locally (liked songs, playlists,
 * recently played).
 */

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artists: String = "",
    val album: String? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val imageUrl: String? = null,
    val durationSec: Int = 0,
    val language: String? = null,
    val year: String? = null,
    val streamUrl: String? = null,
    /** Canonical page on the source service, used for sharing. */
    val shareUrl: String? = null,
    /** Which catalogue this came from; ids are namespaced by it. */
    val source: MusicSource = MusicSource.JIOSAAVN
) {
    val durationMs: Long get() = durationSec * 1000L
}

/**
 * Where a track came from. There is exactly one catalogue now: the JioSaavn
 * service the app was built on. The type is kept (instead of being deleted) so
 * ids stay namespaced and old libraries keep resolving.
 */
enum class MusicSource(val label: String) {
    JIOSAAVN("JioSaavn")
}


@Serializable
data class UserPlaylist(
    val id: String,
    val name: String,
    val tracks: List<Track> = emptyList(),
    val createdAt: Long = 0L
)

/** One shot of editorial content for the home screen. */
@Serializable
data class HomeFeed(
    val trending: List<Track> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val shelves: Map<String, List<Track>> = emptyMap(),
    val languages: Map<String, List<Track>> = emptyMap(),
    /** One-line descriptions for the shelf names, shown on the category screen. */
    val categoryBlurbs: Map<String, String> = emptyMap(),
    /** True when search was unavailable and this feed is a built-in fallback. */
    val offline: Boolean = false
)
