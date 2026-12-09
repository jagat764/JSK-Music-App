package app.jskmusic.ui.screens

import app.jskmusic.data.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Which line is current" is the whole feature, and it is easy to get subtly
 * wrong in ways that only show up on a real song — a line that stays lit after it
 * has been sung, or a highlight that never appears during the intro.
 */
class LyricTrackerTest {

    private val lines = listOf(
        LyricLine(1_000, "first"),
        LyricLine(5_000, "second"),
        LyricLine(9_000, "third"),
        LyricLine(13_000, "fourth")
    )

    @Test
    fun beforeTheFirstLineNothingIsHighlighted() {
        assertEquals(-1, LyricTracker.activeIndex(lines, 0))
        assertEquals(-1, LyricTracker.activeIndex(lines, 999))
    }

    @Test
    fun exactlyOnATimestampThatLineIsCurrent() {
        assertEquals(0, LyricTracker.activeIndex(lines, 1_000))
        assertEquals(1, LyricTracker.activeIndex(lines, 5_000))
        assertEquals(3, LyricTracker.activeIndex(lines, 13_000))
    }

    @Test
    fun theLineStaysCurrentUntilTheNextOne() {
        assertEquals(0, LyricTracker.activeIndex(lines, 4_999))
        assertEquals(1, LyricTracker.activeIndex(lines, 8_999))
    }

    @Test
    fun aLongInstrumentalGapClearsTheHighlight() {
        // A 40-second solo between "second" and "third": the old logic would keep
        // "second" lit for the whole solo, which looks frozen.
        val withSolo = listOf(
            LyricLine(1_000, "first"),
            LyricLine(3_000, "second"),
            LyricLine(43_000, "third")
        )
        assertEquals(1, LyricTracker.activeIndex(withSolo, 3_000))
        // Still lit shortly after it is sung...
        assertEquals(1, LyricTracker.activeIndex(withSolo, 6_000))
        // ...but not twenty seconds into the solo.
        assertEquals(-1, LyricTracker.activeIndex(withSolo, 25_000))
    }

    @Test
    fun theLastLineDoesNotStayLitForever() {
        assertEquals(3, LyricTracker.activeIndex(lines, 14_000))
        // Well past the end of the song, nothing should be highlighted.
        assertEquals(-1, LyricTracker.activeIndex(lines, 40_000))
    }

    @Test
    fun emptyAndNegativeInputsAreSafe() {
        assertEquals(-1, LyricTracker.activeIndex(emptyList(), 5_000))
        assertEquals(-1, LyricTracker.activeIndex(lines, -500))
    }

    @Test
    fun scrollingKeepsTheActiveLineAboveCentre() {
        // 1000 px viewport, 100 px lines. Active line 2, sitting at y=200..300.
        val target = LyricTracker.scrollAnchor(
            lines = lines,
            activeIndex = 2,
            viewportPx = 1_000,
            lineHeights = { 100f }
        )
        assertEquals("should target the active item", 2, target.index)

        // LazyList's offset is a *forward scroll* offset: the item's top ends up
        // at -offset px. So a negative offset pushes the line down the screen.
        // Item 2 scrolled to the top would put its centre at 50 px, but we want it
        // at 36 % of 1000 = 360 px — i.e. 310 px lower.
        val lineCentreInViewport = 50 - target.offsetPx
        assertEquals(360f, lineCentreInViewport.toFloat(), 1f)
    }

    @Test
    fun theTaskAsksForUpcomingLinesToBeVisible() {
        // Whatever the bias, more than half the viewport must remain below the
        // active line, otherwise singing along means staring at the line you have
        // already finished.
        val target = LyricTracker.scrollAnchor(lines, 2, 1_000, lineHeights = { 100f })
        val activeLineCentre = 50 - target.offsetPx
        assertTrue("active line must sit in the upper part of the panel", activeLineCentre < 500)
    }

    @Test
    fun noActiveLineMeansNoScroll() {
        val target = LyricTracker.scrollAnchor(lines, -1, 1_000, lineHeights = { 100f })
        assertEquals(0, target.index)
        assertEquals(0, target.offsetPx)
    }

    @Test
    fun variableLineHeightsAreAccumulated() {
        // Heights differ (a long line wraps to two rows); the anchor must use the
        // measured heights, not assume every line is the same size.
        val heights = listOf(60f, 120f, 60f, 60f)
        val target = LyricTracker.scrollAnchor(
            lines = lines,
            activeIndex = 2,
            viewportPx = 1_000,
            lineHeights = { heights[it] }
        )
        assertEquals(2, target.index)
        // Above line 2: 60 + 120 = 180. Half of line 2 is 30. Target centre 360.
        assertEquals((30 - 360), target.offsetPx)
    }
}
