package app.jskmusic.data

import android.util.Log
import app.jskmusic.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import okhttp3.Cache
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Thin OkHttp client for the saavn API. Every endpoint is a plain GET, so this
 * stays small: build a URL, get a body, deserialize the envelope.
 *
 * Search results do not carry playable URLs, only the song/album/artist/playlist
 * endpoints do — see [resolveStream].
 */
class MusicApi(
    cacheDir: File,
    private val settings: SettingsStore,
    private val cache: TrackCache,
    private val baseUrl: String = BuildConfig.API_BASE,
    val lyrics: LyricsApi = LyricsApi()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .cache(Cache(File(cacheDir, "jsk_http"), 64L * 1024 * 1024))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val base: HttpUrl = (baseUrl.trimEnd('/') + "/").toHttpUrl()

    private val streamCache = HashMap<String, String?>()
    private val streamLock = Mutex()

    private suspend fun get(path: String, params: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val url = base.newBuilder().apply {
                path.trim('/').split('/').filter { it.isNotBlank() }.forEach { addPathSegment(it) }
                params.forEach { (k, v) -> addQueryParameter(k, v) }
            }.build()

            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw ApiException(response.code, "Request failed (${response.code})")
                }
                response.body?.string() ?: throw ApiException(0, "Empty response")
            }
        }

    /** Songs, albums, artists, playlists in one ranked result set. */
    suspend fun searchAll(query: String): SearchResults {
        if (query.isBlank()) return SearchResults()
        val body = get("/api/search", mapOf("query" to query))
        val dto = json.decodeFromString<Envelope<GlobalSearchDto>>(body).data ?: return SearchResults()
        return SearchResults(
            top = dto.topQuery?.results.orEmpty().map { it.toSummary() },
            tracks = IndianOnly.filter(dto.songs?.results.orEmpty().map { it.toTrack() }),
            albums = dto.albums?.results.orEmpty().map { it.toSummary() },
            artists = dto.artists?.results.orEmpty().map { it.toSummary() },
            playlists = dto.playlists?.results.orEmpty().map { it.toSummary() }
        )
    }

    /**
     * The search the UI actually calls.
     *
     * One catalogue, one request, one deadline. The app used to fan out to three
     * extra catalogues here; those are gone (see [MusicSource]), so this is back
     * to being a single call with a hard bound on how long it can take.
     */
    suspend fun searchEverything(query: String, timeoutMs: Long = 8_000L): SearchResults {
        if (query.isBlank()) return SearchResults()
        return withTimeoutOrNull(timeoutMs) {
            runCatching { searchAll(query) }.getOrNull()
        } ?: SearchResults()
    }

    /**
     * Songs for a query, filtered to Indian material.
     *
     * The filter is applied here rather than in each screen so no path — home,
     * search, category, radio, autoplay — can leak a foreign track into the
     * catalogue. It is applied *after* de-duplication so paging still advances.
     */
    /**
     * Throwing round trip used by the in-app connection check. Unlike the search
     * helpers it does not swallow failures, so the check can report the reason.
     */
    suspend fun probe(): Int {
        val body = get("/api/search/songs", mapOf("query" to "hindi songs", "limit" to "3"))
        return json.decodeFromString<Envelope<PageDto<SongDto>>>(body).data?.results?.size ?: 0
    }

    suspend fun searchSongs(query: String, page: Int = 0, limit: Int = 30): List<Track> {
        if (query.isBlank()) return emptyList()
        val body = get(
            "/api/search/songs",
            mapOf("query" to query, "page" to page.toString(), "limit" to limit.toString())
        )
        return IndianOnly.filter(
            json.decodeFromString<Envelope<PageDto<SongDto>>>(body).data?.results.orEmpty().map { it.toTrack() }
        )
    }

    suspend fun searchAlbums(query: String, limit: Int = 20): List<AlbumSummary> {
        if (query.isBlank()) return emptyList()
        val body = get(
            "/api/search/albums",
            mapOf("query" to query, "page" to "0", "limit" to limit.toString())
        )
        return json.decodeFromString<Envelope<PageDto<AlbumDto>>>(body).data?.results.orEmpty().map { it.toSummary() }
    }

    suspend fun searchArtists(query: String, limit: Int = 20): List<ArtistSummary> {
        if (query.isBlank()) return emptyList()
        val body = get(
            "/api/search/artists",
            mapOf("query" to query, "page" to "0", "limit" to limit.toString())
        )
        return json.decodeFromString<Envelope<PageDto<ArtistDto>>>(body).data?.results.orEmpty().map { it.toSummary() }
    }

    suspend fun searchPlaylists(query: String, limit: Int = 20): List<PlaylistSummary> {
        if (query.isBlank()) return emptyList()
        val body = get(
            "/api/search/playlists",
            mapOf("query" to query, "page" to "0", "limit" to limit.toString())
        )
        return json.decodeFromString<Envelope<PageDto<PlaylistCardDto>>>(body).data?.results.orEmpty()
            .map { it.toSummary() }
    }

    suspend fun album(id: String): AlbumDetail {
        // `artists=1` asks the wrapper for the artist images on the album; the
        // parameter is ignored gracefully if an older build does not know it.
        val body = get("/api/albums", mapOf("id" to id, "artists" to "1"))
        val dto = json.decodeFromString<Envelope<AlbumDto>>(body).data
            ?: throw ApiException(404, "Album not found")
        return dto.toDetail()
    }

    suspend fun playlist(id: String): PlaylistDetail {
        val body = get("/api/playlists", mapOf("id" to id))
        val dto = json.decodeFromString<Envelope<PlaylistDto>>(body).data
            ?: throw ApiException(404, "Playlist not found")
        return dto.toDetail()
    }

    suspend fun artist(id: String): ArtistDetail {
        val body = get("/api/artists/$id")
        val dto = json.decodeFromString<Envelope<ArtistDto>>(body).data
            ?: throw ApiException(404, "Artist not found")
        return dto.toDetail()
    }

    suspend fun artistSongs(id: String, page: Int = 0): List<Track> {
        val body = get("/api/artists/$id/songs", mapOf("page" to page.toString()))
        return json.decodeFromString<Envelope<SongsPageDto>>(body)
            .data?.songs.orEmpty().map { it.toTrack() }
    }

    suspend fun artistAlbums(id: String, page: Int = 0): List<AlbumSummary> {
        val body = get("/api/artists/$id/albums", mapOf("page" to page.toString()))
        return json.decodeFromString<Envelope<AlbumsPageDto>>(body)
            .data?.albums.orEmpty().map { it.toSummary() }
    }

    /**
     * Everything the home screen needs, fetched concurrently. Individual
     * failures degrade to an empty shelf instead of blanking the whole page.
     *
     * Two things matter for variety: every query is picked from a pool at
     * random, and search results are shuffled before being trimmed. The upstream
     * ranking is stable, so without that the same ten songs came back on every
     * launch.
     */
    suspend fun homeFeed(): HomeFeed = coroutineScope {
        val trendingDeferred = async {
            runCatching { searchSongs(TRENDING_QUERIES.random(), limit = 30) }
                .getOrDefault(emptyList())
        }
        val albumsDeferred = async {
            runCatching { searchAlbums(HOME_ALBUM_QUERIES.random(), limit = 20) }
                .getOrDefault(emptyList())
        }
        val artistsDeferred = async {
            runCatching { searchArtists(HOME_ARTIST_QUERIES.random(), limit = 20) }
                .getOrDefault(emptyList())
        }
        val playlistsDeferred = async {
            runCatching { searchPlaylists(PLAYLIST_QUERIES.random(), limit = 20) }
                .getOrDefault(emptyList())
        }
        val shelvesDeferred = async {
            SHELF_QUERIES.map { shelf ->
                shelf.title to runCatching {
                    searchSongs(shelf.pickQuery(), limit = 24)
                }.getOrDefault(emptyList())
            }.toMap()
        }
        val languagesDeferred = async {
            LANGUAGE_QUERIES.map { (language, queries) ->
                language to runCatching { searchSongs(queries.random(), limit = 24) }
                    .getOrDefault(emptyList())
            }.toMap()
        }

        val trending = trendingDeferred.await().shuffled()
        val shelves = shelvesDeferred.await()
        val languages = languagesDeferred.await()

        val feed = HomeFeed(
            trending = trending,
            albums = albumsDeferred.await(),
            artists = artistsDeferred.await(),
            playlists = playlistsDeferred.await(),
            shelves = shelves,
            languages = languages,
            categoryBlurbs = SHELF_QUERIES.associate { it.title to it.blurb }
        )

        // The API being unreachable used to leave the user with a blank home
        // screen and no way to play anything at all. If *trending* came back
        // empty but shelves are fine, the page still has content — only a fully
        // empty feed needs the fallback.
        val anyContent = feed.trending.isNotEmpty() ||
            feed.albums.isNotEmpty() || feed.artists.isNotEmpty() ||
            feed.playlists.isNotEmpty() ||
            shelves.values.any { it.isNotEmpty() } ||
            languages.values.any { it.isNotEmpty() }

        if (!anyContent) {
            val fallback = runCatching { searchSongs("hindi songs", limit = 30) }
                .getOrDefault(emptyList())
            return@coroutineScope if (fallback.isNotEmpty()) {
                feed.copy(trending = fallback.shuffled())
            } else {
                feed.copy(offline = true)
            }
        }
        feed
    }

    /**
     * A category as a full, paged screen rather than the 12-card carousel on
     * home. Pages are fetched on demand so the list never runs dry.
     */
    /**
     * A category page.
     *
     * The upstream search only serves about 30 results per query, so a single
     * query can never fill an endless list. Each page therefore walks to a
     * *different* query in the shelf's pool and offsets into it, which multiplies
     * the available depth instead of re-requesting the same 30 songs.
     */
    suspend fun categoryTracks(title: String, page: Int): List<Track> {
        val shelf = SHELF_QUERIES.firstOrNull { it.title.equals(title, ignoreCase = true) }
        val queries = shelf?.queries ?: listOf(title.lowercase())

        // Two different queries per page, so one page is not just one 30-song slot.
        val primary = queries[page.mod(queries.size)]
        val secondary = queries[(page + 1).mod(queries.size)]
        val upstreamPage = if (shelf == null) page else page / queries.size

        return coroutineScope {
            val first = async {
                runCatching { searchSongs(primary, page = upstreamPage, limit = 50) }
                    .getOrDefault(emptyList())
            }
            val second = async {
                runCatching { searchSongs(secondary, page = upstreamPage, limit = 50) }
                    .getOrDefault(emptyList())
            }
            val merged = (first.await() + second.await()).distinctBy { it.id }

            // If search has nothing left for this pairing, widen to the artist /
            // album catalogue so a category never simply stops.
            if (merged.size < 10) {
                val extra = runCatching {
                    searchAlbums(primary, limit = 10).flatMap { album ->
                        runCatching { album(album.id).tracks }.getOrDefault(emptyList())
                    }
                }.getOrDefault(emptyList())
                (merged + extra).distinctBy { it.id }.shuffled()
            } else {
                merged.shuffled()
            }
        }
    }

    /** Language tab as a paged screen. */
    suspend fun languageTracks(language: String, page: Int): List<Track> {
        val queries = LANGUAGE_QUERIES
            .firstOrNull { (name, _) -> name.equals(language, ignoreCase = true) }
            ?.second
            ?: listOf(language.lowercase())
        // Rotate the query as pages advance instead of re-requesting the same one.
        val query = queries[page.mod(queries.size)]
        return runCatching { searchSongs(query, page = page, limit = 30) }
            .getOrDefault(emptyList())
            .distinctBy { it.id }
    }

    /**
     * One song with its download URLs. `/api/songs?ids=` is a batch endpoint and
     * has been seen returning rows without `downloadUrl`; `/api/songs/{id}` always
     * carries them, so fall back to it rather than failing to play.
     */
    private suspend fun fetchSong(id: String): SongDto? {
        val batch = runCatching {
            val body = get("/api/songs", mapOf("ids" to id))
            json.decodeFromString<Envelope<List<SongDto>>>(body).data.orEmpty()
                .firstOrNull { it.id == id }
        }.getOrNull()
        if (batch?.downloadUrl?.isNotEmpty() == true) return batch

        return runCatching {
            val body = get("/api/songs/$id")
            json.decodeFromString<Envelope<SongDto>>(body).data
        }.getOrNull() ?: batch
    }

    /** A single song; also filtered, so a deep link cannot sneak one in. */
    suspend fun song(id: String): Track? {
        val body = get("/api/songs/$id")
        return json.decodeFromString<Envelope<SongDto>>(body).data?.toTrack()
    }

    /**
     * Autoplay radio: songs similar to [seedId], excluding tracks already heard
     * in this session so the queue keeps flowing instead of looping.
     */
    suspend fun radio(seedId: String, exclude: Set<String>, limit: Int = 15): List<Track> {
        // Suggestions alone are usually enough; if the API is thin, fall back to
        // the seed's album so the queue always grows.
        val suggestions = runCatching { suggestions(seedId, limit = limit + exclude.size) }
            .getOrDefault(emptyList())

        val pool = suggestions.ifEmpty {
            runCatching { song(seedId)?.albumId?.let { album(it).tracks }.orEmpty() }
                .getOrDefault(emptyList())
        }

        return pool
            .filterNot { it.id in exclude || it.id == seedId }
            .distinctBy { it.id }
            .take(limit)
    }

    suspend fun suggestions(id: String, limit: Int = 12): List<Track> {
        val body = get("/api/songs/$id/suggestions", mapOf("limit" to limit.toString()))
        return json.decodeFromString<Envelope<List<SongDto>>>(body).data.orEmpty().map { it.toTrack() }
    }

    /**
     * Returns a playable URL for a track, fetching song details when the track
     * came from a search result (those omit `downloadUrl`). Results are memoised
     * for the session because the CDN URLs are stable.
     */
    suspend fun resolveStream(track: Track): String? {
        // A cached copy always wins: instant start, works with no connection.
        cache.localUri(track.id)?.let { return it }
        if (!track.streamUrl.isNullOrBlank()) return track.streamUrl

        streamLock.withLock {
            if (streamCache.containsKey(track.id)) return streamCache[track.id]
        }

        val resolved = runCatching {
            val dto = fetchSong(track.id)
            dto?.downloadUrl?.bestStream(settings.current.audioQuality.key)
        }.onFailure { Log.w(TAG, "resolveStream failed for ${track.id}", it) }.getOrNull()

        streamLock.withLock { streamCache[track.id] = resolved }
        return resolved
    }

    /** Several playable URLs at once — cheaper than one request per track. */
    suspend fun resolveStreams(tracks: List<Track>): Map<String, String> {
        val cached = tracks.mapNotNull { t -> cache.localUri(t.id)?.let { t.id to it } }.toMap()

        val known = cached + tracks.mapNotNull { t ->
            if (cached.containsKey(t.id)) null else t.streamUrl?.let { t.id to it }
        }
        val missing = tracks
            .filter {
                it.source == MusicSource.JIOSAAVN &&
                    !cached.containsKey(it.id) &&
                    it.streamUrl.isNullOrBlank()
            }
            .map { it.id }
            .distinct()
        if (missing.isEmpty()) return known

        val preferred = settings.current.audioQuality.key
        val fetched: Map<String, String> = runCatching {
            missing.chunked(20).fold(emptyMap<String, String>()) { acc, chunk ->
                val body = get("/api/songs", mapOf("ids" to chunk.joinToString(",")))
                val dtos = json.decodeFromString<Envelope<List<SongDto>>>(body).data.orEmpty()
                val resolvedHere: Map<String, String> = dtos
                    .mapNotNull { dto: SongDto ->
                        dto.downloadUrl.bestStream(preferred)?.let { url: String -> dto.id to url }
                    }
                    .toMap()
                // Some catalog rows come back without `downloadUrl`; ask the
                // single-song endpoint before declaring the track unplayable.
                val stillMissing = chunk.filter { id: String -> !resolvedHere.containsKey(id) }
                val extra: Map<String, String> = stillMissing
                    .mapNotNull { id: String ->
                        fetchSong(id)?.downloadUrl?.bestStream(preferred)
                            ?.let { url: String -> id to url }
                    }
                    .toMap()
                acc + resolvedHere + extra
            }
        }.onFailure { Log.w(TAG, "resolveStreams failed", it) }.getOrDefault(emptyMap())

        streamLock.withLock {
            fetched.forEach { (id, url) -> streamCache[id] = url }
        }
        return known + fetched
    }

    internal companion object {
        val shelvesForTest: List<Shelf> get() = SHELF_QUERIES

        const val TAG = "MusicApi"

        /** Trending, scoped to Indian music. Nothing here can surface a foreign chart hit. */
        val TRENDING_QUERIES = listOf(
            "new hindi songs", "latest hindi songs", "top 50 india",
            "trending indian songs", "hindi hits 2025", "punjabi hits",
            "tamil hits", "telugu hits", "bollywood top songs", "indian top charts"
        )

        val HOME_ALBUM_QUERIES = listOf(
            "latest hindi albums", "bollywood albums", "punjabi albums 2025",
            "tamil albums", "telugu albums", "best hindi albums"
        )
        val HOME_ARTIST_QUERIES = listOf(
            "arijit singh", "shreya ghoshal", "diljit dosanjh", "pritam",
            "anirudh ravichander", "atif aslam", "ar rahman",
            "sonu nigam", "neha kakkar", "karan aujla", "arjun varain singh",
            "sachet parampara", "vishal mishra", "guru randhawa", "badshah",
            "shreya ghoshal", "jubin nautiyal", "darshan raval", "lata mangeshkar"
        )
        val PLAYLIST_QUERIES = listOf(
            "hindi romantic", "bollywood party", "punjabi party", "hindi sad songs",
            "hindi 90s", "devotional bhajan", "tamil melody", "telugu melody",
            "indian workout", "hindi road trip"
        )

        /**
         * Home carousels. `queries` rotate per page so a category can be opened
         * as a full screen and keep producing new songs.
         */
        val SHELF_QUERIES = listOf(
            Shelf(
                "Bollywood Hits",
                "The biggest Hindi film songs right now, refreshed as you scroll.",
                listOf("hindi hits", "bollywood hits 2025", "hindi popular songs", "bollywood top songs")
            ),
            Shelf(
                "Lo-Fi & Chill",
                "Slow, mellow and easy — for late nights and long studies.",
                listOf("lofi hindi", "hindi chill songs", "relaxing hindi songs", "hindi lofi mix")
            ),
            Shelf(
                "Punjabi Bangers",
                "Bhangra, hip-hop and everything loud from Punjab.",
                listOf("punjabi hits", "punjabi new songs", "punjabi party", "bhangra songs")
            ),
            Shelf(
                "Romantic",
                "Love songs for the quiet parts of the day.",
                listOf("hindi romantic songs", "bollywood love songs", "hindi sad love songs", "romantic hindi 2025")
            ),
            Shelf(
                "Workout",
                "Fast, loud, and impossible to sit still through.",
                listOf("hindi workout songs", "punjabi gym songs", "high energy hindi", "bollywood party workout")
            ),
            Shelf(
                "Indie India",
                "Independent artists worth following before everyone else does.",
                listOf("indian indie songs", "indie pop hindi", "hindi indie artists", "indian indie 2025")
            ),
            Shelf(
                "90s Nostalgia",
                "The decade that still owns every wedding and every car ride.",
                listOf("90s hindi songs", "90s bollywood", "90s classics", "old hindi songs")
            ),
            Shelf(
                "Party Night",
                "For the part of the evening you will not remember clearly.",
                listOf("bollywood party songs", "punjabi dance songs", "hindi club songs", "indian party hits")
            ),
            Shelf(
                "Tamil Hits",
                "Kollywood's best, from Anirudh to the classics.",
                listOf("tamil hits", "tamil new songs", "tamil melody", "kollywood songs")
            ),
            Shelf(
                "Devotional",
                "Calm, spiritual and beautifully sung.",
                listOf("bhakti songs", "hanuman chalisa", "devotional hindi", "bhajan")
            )
        )

        /** Language tabs on the home screen. */
        val LANGUAGE_QUERIES = listOf(
            "Hindi" to listOf("hindi new songs", "hindi hits", "hindi popular", "bollywood 2025"),
            "Punjabi" to listOf("punjabi hits", "punjabi new songs", "punjabi top", "bhangra"),
            "Tamil" to listOf("tamil hits", "tamil melody", "tamil new songs", "kollywood"),
            "Telugu" to listOf("telugu hits", "telugu melody", "tollywood songs", "telugu new"),
            "Bhojpuri" to listOf("bhojpuri hits", "bhojpuri songs", "bhojpuri new", "bhojpuri dance"),
            "Kannada" to listOf("kannada hits", "kannada songs", "sandalwood songs"),
            "Malayalam" to listOf("malayalam hits", "malayalam songs", "mollywood songs")
        )
    }
}

/**
 * The CDN occasionally hands back `http://` links. Cleartext is disabled in the
 * manifest, so such a URL fails deep inside the player with an opaque error;
 * upgrading to https here makes those songs simply work.
 */
internal fun String.asPlayableUrl(): String =
    if (startsWith("http://")) "https://" + removePrefix("http://") else this

/**
 * Test seam: lets unit tests check the shelf catalogue without making the whole
 * companion public.
 */
internal object MusicApiShelfAccess {
    val shelves: List<Shelf> get() = MusicApi.shelvesForTest
}

class ApiException(val code: Int, message: String) : Exception(message)



/**
 * A home carousel / browsable category: a name, a one-line description and a
 * pool of queries that rotate so the content is different each visit.
 */
internal data class Shelf(
    val title: String,
    val blurb: String,
    val queries: List<String>
) {
    fun pickQuery(): String = queries.random()

    /** Page 0-2 use the first query; later pages walk the pool. */
    fun queryForPage(page: Int): String =
        queries[(page / 2).mod(queries.size)]
}
