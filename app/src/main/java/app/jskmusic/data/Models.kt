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
    val source: MusicSource = MusicSource.JIOSAAVN,
    /**
     * Attribution / licence line for openly licensed sources (Openverse, Archive).
     * CC content requires credit, so this travels with the track.
     */
    val licence: String? = null
) {
    val durationMs: Long get() = durationSec * 1000L

    val isAudius: Boolean get() = source == MusicSource.AUDIUS
    val isArchive: Boolean get() = source == MusicSource.ARCHIVE
    val isOpenverse: Boolean get() = source == MusicSource.OPENVERSE
}

/**
 * Catalogues the app can stream from. JioSaavn carries the mainstream Indian
 * catalogue; Audius is a genuinely open, artist-uploaded catalogue with its own
 * free public API. Ids are namespaced (`audius:<id>`) so the two can never
 * collide in the library, cache or queue.
 */
@Serializable
enum class MusicSource(val label: String) {
    JIOSAAVN("JioSaavn"),
    AUDIUS("Audius"),
    ARCHIVE("Internet Archive"),
    OPENVERSE("Openverse")
}

@Serializable
data class AlbumSummary(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String? = null,
    val year: String? = null
)

@Serializable
data class PlaylistSummary(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String? = null
)

@Serializable
data class ArtistSummary(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String? = null
)

data class AlbumDetail(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String? = null,
    val year: String? = null,
    val trackCount: Int = 0,
    val tracks: List<Track> = emptyList()
)

data class PlaylistDetail(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String? = null,
    val trackCount: Int = 0,
    val tracks: List<Track> = emptyList()
)

data class ArtistDetail(
    val id: String,
    val name: String,
    val imageUrl: String? = null,
    val followers: Long = 0,
    val verified: Boolean = false,
    val bio: String = "",
    val topTracks: List<Track> = emptyList()
)

data class SearchResults(
    val top: List<ArtistSummary> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList()
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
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
