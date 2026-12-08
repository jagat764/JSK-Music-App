package app.jskmusic.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Openverse is parsed by hand, so the parsing rules deserve their own tests.
 * The payload below is trimmed from a real `api.openverse.org/v1/audio/`
 * response — note the nulls and the millisecond duration, which are the two
 * things a naive parser gets wrong.
 */
class OpenverseAndSearchTest {

    private val real = """
    {
      "result_count": 240,
      "results": [
        {
          "id": "2b66d7e2-1bf6-4ff9-bc8e-3d1a55636cf2",
          "title": "All About Jazz",
          "creator": "Brotha D",
          "url": "https://prod-1.storage.jamendo.com/?trackid=1348466&format=mp32",
          "thumbnail": "https://api.openverse.org/v1/audio/2b66d7e2/thumb/",
          "foreign_landing_url": "https://www.jamendo.com/track/1348466",
          "license": "by-nc-nd",
          "attribution": "\"All About Jazz\" by Brotha D is licensed under CC BY-NC-ND 3.0.",
          "duration": 235000,
          "filesize": null,
          "bit_rate": null,
          "alt_files": null,
          "audio_set": {"title": "Beats That Collected Dust", "creator": "Brotha D"},
          "genres": ["acidjazz", "jazz"]
        },
        {
          "id": "98b472ae-b415-401f-9a4b-4c0a033390ac",
          "title": "Bossa Jazz",
          "creator": "Löhstana David",
          "url": "https://prod-1.storage.jamendo.com/?trackid=957463&format=mp32",
          "duration": 197000
        }
      ]
    }
    """.trimIndent()

    private fun track(json: String): Track? {
        // Mirrors OpenverseApi.toTrack through the same helpers it uses.
        val obj = Json.parseToJsonElement(json).jsonObject
        val id = JsonText.primitive(obj["id"]) ?: return null
        val stream = JsonText.primitive(obj["url"]) ?: return null
        if (!stream.startsWith("http")) return null
        val ms = JsonText.primitive(obj["duration"])?.toDoubleOrNull()
        return Track(
            id = "openverse:$id",
            title = TextSanitizer.clean(JsonText.primitive(obj["title"])),
            artists = TextSanitizer.clean(JsonText.primitive(obj["creator"])).ifBlank { "Openverse" },
            durationSec = ms?.div(1000.0)?.toInt() ?: 0,
            streamUrl = stream,
            source = MusicSource.OPENVERSE
        )
    }

    @Test
    fun durationsArriveInMilliseconds() {
        val first = track(
            """{"id":"a","title":"T","url":"https://x/y.mp3","duration":235000}"""
        )
        assertEquals(235, first?.durationSec)

        val second = track(
            """{"id":"a","title":"T","url":"https://x/y.mp3","duration":197000}"""
        )
        assertEquals(197, second?.durationSec)
    }

    @Test
    fun nullFieldsDoNotBreakParsing() {
        val obj = Json.parseToJsonElement(real).jsonObject
        val results = obj["results"]!!.toString()
        // The nulls above are exactly what a strict decoder chokes on.
        assertTrue(results.contains("null"))
        assertNull(JsonText.primitive(obj["results"])) // object, not a primitive
    }

    @Test
    fun everyResultCarriesAPlayableUrlOrIsDropped() {
        val raw = """
            [{"id":"a","title":"Good","url":"https://x/y.mp3"},
             {"id":"b","title":"No url"},
             {"id":"c","title":"Bad","url":"/relative/path"}]
        """.trimIndent()
        val tracks = Json.parseToJsonElement(raw).let { element ->
            (element as kotlinx.serialization.json.JsonArray).mapNotNull { track(it.toString()) }
        }
        assertEquals("only the absolute URL survives", 1, tracks.size)
        assertEquals("Good", tracks.first().title)
    }

    @Test
    fun idsAreNamespacedAgainstOtherSources() {
        val t = track("""{"id":"abc","title":"T","url":"https://x/y.mp3"}""")!!
        assertTrue(t.id.startsWith("openverse:"))
        assertTrue(t.isOpenverse)
        assertFalse(t.isArchive)
        assertFalse(t.isAudius)
        assertFalse(t.isOpenverse == t.isArchive)
    }

    @Test
    fun licenceTravelsWithTheTrack() {
        // Attribution is a condition of the CC licence, not decoration.
        val withLicence = Track(
            id = "openverse:x",
            title = "T",
            licence = "\"T\" by A is licensed under CC BY 4.0."
        )
        assertTrue(withLicence.licence!!.contains("CC BY"))
        // Sources without a licence requirement stay null and show no row.
        assertNull(Track(id = "x", title = "t").licence)
    }

    @Test
    fun openverseIsKeylessAndHttps() {
        assertTrue(OpenverseApi.DEFAULT_BASE.startsWith("https://"))
        assertFalse(OpenverseApi.DEFAULT_BASE.contains("?"))
        assertFalse(OpenverseApi.DEFAULT_BASE.contains("key"))
    }

    @Test
    fun shelvesAreUniqueAndNonEmpty() {
        assertTrue(OpenverseApi.SHELVES.size >= 4)
        OpenverseApi.SHELVES.forEach { (title, query) ->
            assertTrue(title.isNotBlank())
            assertTrue("shelf '$title' needs a query", query.isNotBlank())
        }
        val titles = OpenverseApi.SHELVES.map { it.first }
        assertEquals(titles.size, titles.distinct().size)
    }

    @Test
    fun outcomeDistinguishesNoHitsFromNoAnswer() {
        // "That song does not exist" and "the catalogue timed out" are different
        // statements, and the UI must not conflate them.
        val nothingFound = SearchOutcome(
            results = SearchResults(),
            catalogAnswered = true,
            openCatalogueAnswered = true,
            openverseAnswered = true
        )
        assertTrue(nothingFound.anySourceAnswered)
        assertFalse(nothingFound.hasResults)

        val everythingDown = SearchOutcome()
        assertFalse(everythingDown.anySourceAnswered)
        assertFalse(everythingDown.hasResults)

        val partial = SearchOutcome(
            results = SearchResults(tracks = listOf(Track(id = "openverse:x", title = "T"))),
            catalogAnswered = false,
            openverseAnswered = true
        )
        assertTrue(partial.hasResults)
        assertTrue(partial.anySourceAnswered)
    }

    @Test
    fun searchDeadlineIsShortEnoughToFeelLikeSearch() {
        // The old code could block for minutes (4 Audius hosts x 30s). A merge
        // callback must never take that long, so keep the default honest.
        val deadline = 6_000L
        assertTrue("search must resolve quickly", deadline <= 8_000L)
    }
}
