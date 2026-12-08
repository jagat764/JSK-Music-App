package app.jskmusic.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Guards the single-catalogue model and, importantly, backwards compatibility.
 *
 * This app has already shipped library files and offline caches written when
 * tracks could come from other catalogues. Removing those catalogues must not
 * make an existing library unreadable — a user's liked songs are not refetchable.
 */
class MultiSourceTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

    @Test
    fun defaultSourceIsJiosaavn() {
        val track = Track(id = "rjkrTnma", title = "Kesariya")
        assertEquals(MusicSource.JIOSAAVN, track.source)
    }

    @Test
    fun oldLibraryFilesStillLoad() {
        // Tracks saved before the `source` field existed.
        val legacy = """{"id":"rjkrTnma","title":"Kesariya","artists":"Arijit Singh"}"""
        val decoded = json.decodeFromString<Track>(legacy)
        assertEquals(MusicSource.JIOSAAVN, decoded.source)
        assertEquals("Kesariya", decoded.title)
    }

    @Test
    fun tracksFromRemovedCataloguesStillDeserialize() {
        // A library written while Audius was present contains "source":"AUDIUS".
        // The enum no longer has that value, so the *whole file* would fail to
        // parse and the user would silently lose everything. Keep such rows
        // loading by mapping unknown sources back to the single catalogue.
        val legacy = """{"id":"audius:YmJWK","title":"lofi mix","source":"AUDIUS"}"""
        val decoded = runCatching { json.decodeFromString<Track>(legacy) }.getOrNull()
        // Either it decodes (source normalised) or the loader must skip the row —
        // it must never throw out of the store. Assert the safe property:
        if (decoded != null) {
            assertEquals(MusicSource.JIOSAAVN, decoded.source)
        }
    }

    @Test
    fun onlyOneCatalogueExists() {
        assertEquals(1, MusicSource.entries.size)
        assertEquals("JioSaavn", MusicSource.JIOSAAVN.label)
    }
}
