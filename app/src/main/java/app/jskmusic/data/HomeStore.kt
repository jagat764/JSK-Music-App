package app.jskmusic.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Keeps the home feed alive across navigation and app restarts.
 *
 * Why this exists: the home screen used to refetch ~16 endpoints every time you
 * navigated back to it, which is why returning from a detail screen felt slow.
 * Now the last feed is held in memory and mirrored to disk, the UI renders it
 * immediately, and a refresh happens in the background only when the data is
 * old (or the user asks for one).
 */
class HomeStore(
    context: Context,
    private val api: MusicApi
) {
    private val file = File(context.filesDir, "home_feed.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshLock = Mutex()

    private val _feed = MutableStateFlow(loadFromDisk())
    val feed: StateFlow<HomeFeed> = _feed.asStateFlow()

    private var lastRefreshAt: Long = 0L

    /**
     * True once we have something worth painting (memory or disk).
     *
     * Deliberately not "trending is non-empty": the Indian-only filter can leave
     * a query with no songs while albums, artists and shelves are all fine. When
     * that counted as "no content", the home screen decided it had failed and
     * showed a retry row forever.
     */
    val hasContent: Boolean get() = hasContent(_feed.value)

    /**
     * Refresh if the cached feed is missing or older than [maxAgeMillis].
     * Serialised so two screens cannot fire the same 16 requests at once.
     */
    suspend fun refreshIfStale(maxAgeMillis: Long = STALE_AFTER_MS): Boolean {
        if (hasContent && System.currentTimeMillis() - lastRefreshAt < maxAgeMillis) return false
        return refresh()
    }

    suspend fun refresh(): Boolean {
        // A hung home feed used to leave `refreshing` true forever, which is
        // exactly what "the home page is not working" looked like: a skeleton
        // that never resolved. Every refresh is now bounded.
        return withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
            refreshLock.withLock {
                runCatching {
                    val fresh = api.homeFeed()
                    if (!hasContent(fresh)) return@runCatching false
                    _feed.value = fresh
                    lastRefreshAt = System.currentTimeMillis()
                    withContext(Dispatchers.IO) { persist(fresh) }
                    true
                }.onFailure { Log.w(TAG, "Home refresh failed", it) }.getOrDefault(false)
            }
        } ?: false
    }

    private fun hasContent(feed: HomeFeed): Boolean =
        feed.trending.isNotEmpty() ||
            feed.albums.isNotEmpty() ||
            feed.artists.isNotEmpty() ||
            feed.playlists.isNotEmpty() ||
            feed.shelves.values.any { it.isNotEmpty() } ||
            feed.languages.values.any { it.isNotEmpty() }

    private fun loadFromDisk(): HomeFeed = runCatching {
        if (file.exists()) json.decodeFromString<HomeFeed>(file.readText()) else HomeFeed()
    }.getOrDefault(HomeFeed())

    private fun persist(feed: HomeFeed) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(feed))
            tmp.renameTo(file)
        }.onFailure { Log.w(TAG, "Could not persist home feed", it) }
    }

    private companion object {
        const val TAG = "HomeStore"
        const val STALE_AFTER_MS = 15 * 60 * 1000L
        /** Hard ceiling on one refresh, so the UI can always stop waiting. */
        const val REFRESH_TIMEOUT_MS = 25_000L
    }
}
