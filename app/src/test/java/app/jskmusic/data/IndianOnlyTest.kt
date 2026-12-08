package app.jskmusic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The catalogue is Indian-only now, so this filter is the thing standing between
 * "Indian music app" and "whatever the upstream chart happens to contain".
 */
class IndianOnlyTest {

    private fun track(
        language: String? = null,
        artists: String = "",
        album: String? = null,
        title: String = ""
    ) = Track(id = "x\${title.hashCode()}", title = title, artists = artists, album = album, language = language)

    @Test
    fun indianLanguageTagsAreKept() {
        listOf("Hindi", "Punjabi", "Tamil", "Telugu", "Bhojpuri", "Kannada", "Malayalam", "Marathi")
            .forEach { tag ->
                assertTrue("$tag should be kept", IndianOnly.keeps(track(language = tag)))
            }
    }

    @Test
    fun clearlyForeignTagsAreDropped() {
        listOf("English", "Spanish", "Korean", "Japanese", "French", "Portuguese")
            .forEach { tag ->
                assertFalse("$tag should be dropped", IndianOnly.keeps(track(language = tag)))
            }
    }

    @Test
    fun caseDoesNotMatter() {
        assertTrue(IndianOnly.keeps(track(language = "hINdi")))
        assertFalse(IndianOnly.keeps(track(language = "ENGLISH")))
    }

    @Test
    fun untaggedFilmSongsSurviveOnTheirCredits() {
        // Plenty of older film songs come back with no language field at all.
        assertTrue(IndianOnly.keeps(track(artists = "Arijit Singh", album = "Brahmastra")))
        assertTrue(IndianOnly.keeps(track(artists = "Pritam, Arijit Singh")))
        assertTrue(IndianOnly.keeps(track(title = "Kesariya", artists = "Pritam")))
        assertTrue(IndianOnly.keeps(track(album = "T-Series Bollywood Hits")))
    }

    @Test
    fun untaggedForeignTracksAreDropped() {
        assertFalse(IndianOnly.keeps(track(artists = "Ed Sheeran", album = "Divide")))
        assertFalse(IndianOnly.keeps(track(artists = "Taylor Swift")))
        assertFalse(IndianOnly.keeps(track()))
    }

    @Test
    fun punctuationNeverDecidesWhetherASongIsIndian() {
        // Credits arrive as "A.R. Rahman", "A R Rahman" and "AR Rahman"; all of
        // them are the same person and all of them are Indian.
        assertTrue(IndianOnly.keeps(track(artists = "A.R. Rahman")))
        assertTrue(IndianOnly.keeps(track(artists = "A R Rahman")))
        assertTrue(IndianOnly.keeps(track(album = "T-Series Bollywood Hits")))
        assertTrue(IndianOnly.keeps(track(album = "T Series Hits")))
    }

    @Test
    fun anEnglishTaggedIndianTrackIsStillKept() {
        // English-language Indian music exists; the credit line wins over the tag.
        assertTrue(IndianOnly.keeps(track(language = "English", artists = "A.R. Rahman")))
        assertTrue(
            IndianOnly.keeps(track(language = "English", album = "Bollywood Unplugged"))
        )
        // ...but a plain English pop song stays out.
        assertFalse(IndianOnly.keeps(track(language = "English", artists = "Adele")))
    }

    @Test
    fun filteringAListKeepsOrderAndDropsOnlyForeign() {
        val mixed = listOf(
            track(language = "Hindi", title = "A"),
            track(language = "English", artists = "Ed Sheeran", title = "B"),
            track(language = "Punjabi", title = "C"),
            track(language = "Korean", title = "D"),
            track(language = "Tamil", title = "E")
        )
        val kept = IndianOnly.filter(mixed)
        assertEquals(listOf("A", "C", "E"), kept.map { it.title })
    }

    @Test
    fun languagesListNeverOffersEnglish() {
        assertFalse("English must not be offered as a filter", IndianOnly.LANGUAGES.contains("English"))
        assertTrue(IndianOnly.LANGUAGES.contains("Hindi"))
        assertTrue(IndianOnly.LANGUAGES.contains("Bhojpuri"))
    }
}
