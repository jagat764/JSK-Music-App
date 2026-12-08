package app.jskmusic.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dynamic theming is easy to get badly wrong: the naive "most common colour"
 * approach paints the whole app the colour of a grey sleeve. These tests pin the
 * qualities that make it look deliberate instead.
 */
class AlbumPaletteTest {

    @Test
    fun aVividCoverYieldsItsOwnColour() {
        // A red-dominant cover with some darker pixels around it.
        val buckets = mapOf(
            0xE03030 to 600,
            0x2A2A2A to 900,
            0x101010 to 300
        )
        val picked = AlbumPalette.pick(buckets)
        assertNotNull("a vivid cover should produce an accent", picked)
        val hsl = AlbumPalette.toHsl(picked!!)
        assertTrue("the accent should be warm/red", hsl.hue < 0.08f || hsl.hue > 0.92f)
    }

    @Test
    fun aGreyCoverLeavesTheThemeAlone() {
        // Nearly no saturation anywhere: returning a colour would tint the app
        // with mud, so the right answer is "no opinion".
        val buckets = mapOf(
            0x8A8A8A to 1200,
            0x555555 to 800,
            0x2B2B2B to 400
        )
        assertNull(AlbumPalette.pick(buckets))
    }

    @Test
    fun pureBlackAndWhiteAreNotAccents() {
        assertNull(AlbumPalette.pick(mapOf(0x000000 to 1000)))
        assertNull(AlbumPalette.pick(mapOf(0xFFFFFF to 1000)))
    }

    @Test
    fun theAppsOwnGreenIsDeprioritised() {
        // A cover that happens to be the app's accent should not "change" the
        // theme; a distinct colour in the same image should win.
        val appGreen = 0x1ED760
        val buckets = mapOf(appGreen to 900, 0x2E5BFF to 500)
        val picked = AlbumPalette.pick(buckets)
        assertNotNull(picked)
        assertTrue("expected the blue to win over our own green", picked!! != appGreen)
    }

    @Test
    fun emptyInputIsNull() {
        assertNull(AlbumPalette.pick(emptyMap()))
    }

    @Test
    fun quantisationGroupsSimilarPixels() {
        // Two nearly identical reds must land in the same bucket, or the
        // histogram is noise rather than a summary.
        val a = AlbumPalette.bucketKey(0xE03030)
        val b = AlbumPalette.bucketKey(0xE13131)
        assertEquals(a, b)
        // A clearly different colour must not.
        assertTrue(AlbumPalette.bucketKey(0x30E030) != a)
    }

    @Test
    fun histogramIgnoresTransparentPixels() {
        val pixels = intArrayOf(
            0xFFE03030.toInt(),
            0x00E03030,           // fully transparent: art padding
            0xFFE13131.toInt()
        )
        val histogram = AlbumPalette.histogram(pixels)
        assertEquals(2, histogram.values.sum())
    }

    @Test
    fun legibilityLiftKeepsTheHue() {
        // A dark navy accent would vanish on black; lifting it must not turn it
        // into white or shift it towards another colour family.
        val dark = 0x102040
        val lifted = AlbumPalette.legibleOnBlack(dark, minLightness = 0.6f)

        val before = AlbumPalette.toHsl(dark)
        val after = AlbumPalette.toHsl(lifted)

        assertTrue("must be brighter", after.lightness > before.lightness)
        assertTrue("must stay readable on black", after.lightness >= 0.59f)
        assertTrue("hue should be preserved", kotlin.math.abs(after.hue - before.hue) < 0.03f)
        assertTrue("must not become white", after.lightness < 0.95f)
    }

    @Test
    fun alreadyLegibleColoursAreLeftAlone() {
        val bright = 0x2E5BFF
        assertEquals(bright, AlbumPalette.legibleOnBlack(bright, minLightness = 0.3f))
    }

    @Test
    fun hslRoundTripsWithinOneStep() {
        // The conversion is used on both sides, so drift would compound.
        listOf(0xE03030, 0x1ED760, 0x2E5BFF, 0x8A8A8A).forEach { original ->
            val hsl = AlbumPalette.toHsl(original)
            val back = AlbumPalette.fromHsl(hsl.hue, hsl.saturation, hsl.lightness)
            val dr = kotlin.math.abs(((original shr 16) and 0xFF) - ((back shr 16) and 0xFF))
            val dg = kotlin.math.abs(((original shr 8) and 0xFF) - ((back shr 8) and 0xFF))
            val db = kotlin.math.abs((original and 0xFF) - (back and 0xFF))
            assertTrue("round trip drifted for ${original.toString(16)}: $dr/$dg/$db", dr <= 2 && dg <= 2 && db <= 2)
        }
    }
}
