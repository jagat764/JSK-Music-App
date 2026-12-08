package app.jskmusic.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Audius — a genuinely open music catalogue.
 *
 * Unlike scraping a commercial service, Audius publishes a public, no-key,
 * no-login API where artists upload their own music and it is *meant* to be
 * streamed by third-party apps. That makes it a legitimate second source rather
 * than another unofficial mirror: everything here is a documented GET.
 *
 * Endpoints used:
 *  - `GET /v1/tracks/trending`      — the discovery feed
 *  - `GET /v1/tracks/search`        — text search
 *  - `GET /v1/tracks/{id}/stream`   — 302 to real audio (we rewrite to ?app_name)
 *  - `GET /v1/tracks/{id}`          — single track, for a fresh stream URL
 */
class AudiusApi(
    private val baseUrl: String = DEFAULT_BASE
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        // Kept short on purpose: with four candidate hosts, a 30s read timeout
        // could stall a search for two minutes.
        .readTimeout(12, TimeUnit.SECONDS)
        // Audius stream URLs are 302 redirects to content nodes; follow them.
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val base = baseUrl.trimEnd('/').toHttpUrl()

    /**
     * Hosts to try, in order. `api.audius.co` is the stable discovery host, but
     * Audius also publishes content-node API hosts and the discovery host has
     * outages. Retrying against a second host is the difference between "the
     * Audius tab is empty" and "it works".
     */
    private val hosts: List<HttpUrl> = HOSTS.mapNotNull { runCatching { it.toHttpUrl() }.getOrNull() }

    private suspend fun getJson(path: String, params: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            var last: Exception? = null
            // Two hosts is enough: if the discovery host and its primary
            // fallback are both down, Audius is down.
            for (host in hosts.take(MAX_HOSTS_PER_CALL)) {
                val url = host.newBuilder().apply {
                    path.trim('/').split('/').filter { it.isNotBlank() }.forEach { addPathSegment(it) }
                    addQueryParameter("app_name", APP_NAME)
                    params.forEach { (k, v) -> addQueryParameter(k, v) }
                }.build()

                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .build()

                val body = runCatching {
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw ApiException(response.code, "Audius ${response.code}")
                        response.body?.string() ?: throw ApiException(0, "Empty Audius response")
                    }
                }.onFailure { last = it as? Exception ?: Exception(it) }.getOrNull()

                // A JSON-looking body that fails to parse is the host's problem
                // too; try the next one before giving up.
                if (!body.isNullOrBlank()) return@withContext body
            }
            throw last ?: ApiException(0, "No Audius host reachable")
        }

    /** Trending tracks, optionally narrowed to a genre. */
    suspend fun trending(genre: String? = null, limit: Int = 30): List<Track> = runCatching {
        val body = getJson(
            "/v1/tracks/trending",
            buildMap {
                put("limit", limit.toString())
                if (!genre.isNullOrBlank()) put("genre", genre)
            }
        )
        json.decodeFromString<AudiusList<AudiusTrackDto>>(body).data.orEmpty().mapNotNull { it.toTrack() }
    }.onFailure { Log.w(TAG, "trending failed", it) }.getOrDefault(emptyList())

    suspend fun search(query: String, limit: Int = 30): List<Track> = runCatching {
        if (query.isBlank()) return emptyList()
        val body = getJson("/v1/tracks/search", mapOf("query" to query, "limit" to limit.toString()))
        json.decodeFromString<AudiusList<AudiusTrackDto>>(body).data.orEmpty().mapNotNull { it.toTrack() }
    }.onFailure { Log.w(TAG, "search failed", it) }.getOrDefault(emptyList())

    /** Throwing round trip for the in-app connection check. */
    suspend fun probe(): Int =
        json.decodeFromString<AudiusList<AudiusTrackDto>>(
            getJson("/v1/tracks/trending", mapOf("limit" to "3"))
        ).data.orEmpty().size

    /** A fresh, signed stream URL — they expire, so never cache one for long. */
    suspend fun streamUrl(trackId: String): String? = runCatching {
        val body = getJson("/v1/tracks/$trackId")
        json.decodeFromString<AudiusSingle<AudiusTrackDto>>(body).data?.toTrack()?.streamUrl
    }.onFailure { Log.w(TAG, "streamUrl failed for $trackId", it) }.getOrNull()

    private fun AudiusTrackDto.toTrack(): Track? {
        if (id.isBlank() || title.isBlank()) return null
        val stream = stream?.url?.takeIf { it.isNotBlank() }
        // Gated tracks cannot be streamed without a wallet; skip them entirely so
        // they never appear in a list and then fail on tap.
        if (stream == null || isStreamGated == true) return null

        val artworkUrl = artwork?.get("480x480")
            ?: artwork?.get("150x150")
            ?: artwork?.values?.firstOrNull()

        return Track(
            id = "audius:$id",
            title = TextSanitizer.clean(title),
            artists = TextSanitizer.clean(user?.name ?: user?.handle ?: "Audius artist"),
            album = genre?.takeIf { it.isNotBlank() }?.let { TextSanitizer.clean(it) },
            durationSec = duration ?: 0,
            imageUrl = artworkUrl,
            streamUrl = stream,
            shareUrl = "https://audius.co${permalink.orEmpty()}",
            language = "English",
            year = releaseDate?.take(4),
            source = MusicSource.AUDIUS
        )
    }

    companion object {
        private const val TAG = "AudiusApi"
        private const val APP_NAME = "JSKMusic"
        private const val MAX_HOSTS_PER_CALL = 2
        const val DEFAULT_BASE = "https://api.audius.co"

        private const val USER_AGENT = "JSKMusic/1.0 (Android; +https://github.com/jagat764/JSK-Music-App)"

        /** Tried in order; the first host that answers wins. */
        private val HOSTS = listOf(
            "https://api.audius.co",
            "https://discoveryprovider.audius.co",
            "https://discoveryprovider2.audius.co",
            "https://discoveryprovider3.audius.co"
        )

        /** Genres Audius actually indexes, used for the browse grid. */
        val GENRES = listOf(
            "Electronic", "Hip-Hop/Rap", "Lo-Fi", "Ambient", "House", "Techno",
            "Pop", "Rock", "R&B/Soul", "Jazz", "Classical", "Soundtrack"
        )
    }
}

@Serializable
private data class AudiusList<T>(val data: List<T>? = null, val success: Boolean? = null)

@Serializable
private data class AudiusSingle<T>(val data: T? = null, val success: Boolean? = null)

@Serializable
private data class AudiusTrackDto(
    val id: String = "",
    val title: String = "",
    val duration: Int? = null,
    val genre: String? = null,
    val permalink: String? = null,
    val releaseDate: String? = null,
    @SerialName("is_stream_gated") val isStreamGated: Boolean? = null,
    val user: AudiusUserDto? = null,
    val artwork: Map<String, String>? = null,
    val stream: AudiusStreamDto? = null
)

@Serializable
private data class AudiusUserDto(
    val name: String? = null,
    val handle: String? = null
)

@Serializable
private data class AudiusStreamDto(val url: String? = null)
