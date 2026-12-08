package app.jskmusic.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Openverse — openly licensed audio from around the web.
 *
 * This is the best-behaved source in the app: **one** keyless request returns
 * fully playable MP3 URLs, cover art, durations and licence attribution. No host
 * discovery, no per-track re-minting, no signed links that expire. The catalogue
 * is Creative Commons and public-domain audio (Jamendo, Freesound and friends),
 * so it is unambiguously legal to stream.
 *
 * Because every result must carry attribution to satisfy the licences, the
 * attribution string is kept on the track and shown in the player's info sheet.
 */
class OpenverseApi(
    private val baseUrl: String = DEFAULT_BASE
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val base = baseUrl.trimEnd('/').toHttpUrl()

    private suspend fun getJson(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ApiException(response.code, "Openverse ${response.code}")
            response.body?.string() ?: throw ApiException(0, "Empty Openverse response")
        }
    }

    /**
     * Search the audio index.
     *
     * Parsed by hand rather than by data class: Openverse returns `null` for
     * plenty of fields (`filesize`, `bit_rate`, `alt_files`) and different types
     * for others, and a strict decoder turns one odd row into an empty screen.
     */
    suspend fun search(query: String, limit: Int = 20, page: Int = 1): List<Track> = runCatching {
        if (query.isBlank()) return emptyList()

        val url = base.newBuilder()
            .addPathSegments("v1/audio/")
            .addQueryParameter("q", query.trim())
            .addQueryParameter("page_size", limit.coerceIn(1, 50).toString())
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
            // Only music, not speech or sound effects.
            .addQueryParameter("category", "music")
            .build()
            .toString()

        val root = json.parseToJsonElement(getJson(url)).jsonObject
        root["results"]?.jsonArray.orEmpty()
            .mapNotNull { runCatching { it.jsonObject.toTrack() }.getOrNull() }
            .distinctBy { it.id }
    }.onFailure { Log.w(TAG, "search failed for '$query'", it) }
        .getOrDefault(emptyList())

    /** Throwing round trip for the in-app source check. */
    suspend fun probe(): Int {
        val url = base.newBuilder()
            .addPathSegments("v1/audio/")
            .addQueryParameter("q", "jazz")
            .addQueryParameter("page_size", "3")
            .build()
            .toString()
        return json.parseToJsonElement(getJson(url)).jsonObject["results"]?.jsonArray?.size ?: 0
    }

    private fun JsonObject.toTrack(): Track? {
        val id = str("id") ?: return null
        val title = TextSanitizer.clean(str("title")).ifBlank { return null }
        // A result with no playable URL (a landing page, a broken provider) would
        // show a row that fails on tap; drop it here instead.
        val stream = str("url") ?: return null
        if (!stream.startsWith("http")) return null

        val creator = TextSanitizer.clean(str("creator")).ifBlank { "Openverse" }
        val album = (this["audio_set"] as? JsonObject)?.let {
            TextSanitizer.clean(it.str("title"))
        }?.takeIf { it.isNotBlank() }

        // Durations are milliseconds here, not seconds.
        val durationMs = str("duration")?.toDoubleOrNull()
        val seconds = durationMs?.div(1000.0)?.toInt() ?: 0

        val thumb = str("thumbnail")
        return Track(
            id = "openverse:$id",
            title = title,
            artists = creator,
            album = album,
            durationSec = seconds,
            imageUrl = thumb,
            streamUrl = stream,
            shareUrl = str("foreign_landing_url") ?: str("detail_url"),
            language = "English",
            source = MusicSource.OPENVERSE,
            // Kept for the licence notice; Openverse content is CC or PD and
            // attribution is a condition of use, not a nicety.
            licence = str("attribution") ?: str("license")
        )
    }

    private fun JsonObject.str(key: String): String? = JsonText.primitive(this[key])

    companion object {
        private const val TAG = "OpenverseApi"
        const val DEFAULT_BASE = "https://api.openverse.org"
        private const val USER_AGENT = "JSKMusic/1.0 (Android; +https://github.com/jagat764/JSK-Music-App)"

        /** Well-stocked shelves; each maps to a search that reliably returns music. */
        val SHELVES = listOf(
            "Jazz" to "jazz",
            "Lo-Fi & Chill" to "chill instrumental",
            "Classical" to "classical",
            "Electronic" to "electronic",
            "Acoustic" to "acoustic guitar",
            "World" to "world music"
        )
    }
}
