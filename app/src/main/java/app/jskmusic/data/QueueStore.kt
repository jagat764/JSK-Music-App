package app.jskmusic.data

import android.content.Context
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Remembers the queue across process death.
 *
 * Android kills background apps freely, and a media service is a prime target.
 * Without this, being away from the phone for a while meant the queue, the
 * position and what was playing were all gone — the player reopened empty even
 * though the app had been playing a minute earlier.
 *
 * Only track metadata and a position are stored. Stream URLs are deliberately
 * **not** persisted: they are signed or time-limited for some sources, so a
 * stale one would fail on resume and look like a broken file. The URL is
 * re-resolved when playback resumes.
 */
class QueueStore(context: Context) {

    private val file = File(context.filesDir, "queue.json")

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Synchronized
    fun save(snapshot: QueueSnapshot) {
        runCatching {
            if (snapshot.tracks.isEmpty()) {
                file.delete()
                return
            }
            // Trim long queues: nobody resumes a 500-song radio session from the
            // exact position, and a big file is slow to write on the main thread.
            val trimmed = snapshot.copy(
                tracks = snapshot.tracks
                    .take(MAX_TRACKS)
                    .map { it.copy(streamUrl = null) }
            )
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(trimmed))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(trimmed))
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "Could not save the queue", it) }
    }

    @Synchronized
    fun load(): QueueSnapshot? = runCatching {
        if (!file.exists()) return null
        json.decodeFromString<QueueSnapshot>(file.readText())
            .takeIf { it.tracks.isNotEmpty() }
    }.onFailure { Log.w(TAG, "Could not read the queue", it) }
        .getOrNull()

    @Synchronized
    fun clear() {
        runCatching { file.delete() }
    }

    private companion object {
        const val TAG = "QueueStore"
        const val MAX_TRACKS = 200
    }
}

@Serializable
data class QueueSnapshot(
    val tracks: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0L,
    val shuffle: Boolean = false,
    /** Wall clock, so an ancient queue can be ignored on restore. */
    val savedAt: Long = 0L
) {
    fun isStale(nowMs: Long): Boolean = nowMs - savedAt > MAX_AGE_MS

    private companion object {
        /** A week: long enough to be useful, old enough to not surprise anyone. */
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    }
}
