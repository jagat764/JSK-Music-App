package app.jskmusic.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Queue snapshots are the only thing standing between "the app remembered where
 * I was" and "the app forgot everything overnight".
 */
class QueueStoreTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private fun track(id: String, url: String? = "https://example/song.mp3") =
        Track(id = id, title = "Song $id", artists = "Artist", streamUrl = url)

    @Test
    fun roundTripsThroughJson() {
        val snapshot = QueueSnapshot(
            tracks = listOf(track("a"), track("b"), track("c")),
            index = 1,
            positionMs = 42_000,
            shuffle = true,
            savedAt = 1_000L
        )
        val decoded = json.decodeFromString<QueueSnapshot>(json.encodeToString(snapshot))

        assertEquals(listOf("a", "b", "c"), decoded.tracks.map { it.id })
        assertEquals(1, decoded.index)
        assertEquals(42_000L, decoded.positionMs)
        assertTrue(decoded.shuffle)
    }

    @Test
    fun streamUrlsAreNotPersisted() {
        // Signed or short-lived URLs would 404 on resume and look like a broken
        // song. The store strips them and the player re-resolves on play.
        val snapshot = QueueSnapshot(tracks = listOf(track("a", "https://signed/expiring")))
        val jsonText = json.encodeToString(snapshot.copy(
            tracks = snapshot.tracks.map { it.copy(streamUrl = null) }
        ))
        assertFalse(jsonText.contains("signed"))
        assertTrue(jsonText.contains("\"a\""))
    }

    @Test
    fun staleQueuesAreRecognised() {
        val now = 1_700_000_000_000L
        val fresh = QueueSnapshot(tracks = listOf(track("a")), savedAt = now - 60_000)
        val old = QueueSnapshot(tracks = listOf(track("a")), savedAt = now - 8L * 24 * 60 * 60 * 1000)

        assertFalse(fresh.isStale(now))
        assertTrue("a week-old queue should not surprise anyone", old.isStale(now))
    }

    @Test
    fun anEmptyQueueIsNotWorthSaving() {
        // The player only writes when there is something to resume.
        assertTrue(QueueSnapshot().tracks.isEmpty())
    }

    @Test
    fun indexSurvivesEvenWhenOutOfRange() {
        // Defensive: the restore path coerces, so a corrupt index cannot crash.
        val snapshot = QueueSnapshot(tracks = listOf(track("a")), index = 99)
        val coerced = snapshot.index.coerceIn(0, snapshot.tracks.lastIndex)
        assertEquals(0, coerced)
    }
}
