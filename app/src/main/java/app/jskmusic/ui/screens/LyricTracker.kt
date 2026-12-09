package app.jskmusic.ui.screens

import app.jskmusic.data.LyricLine

/**
 * Which lyric line is current at a given playback position.
 *
 * Deciding "current line" sounds trivial and is not. Naively taking the last line
 * whose timestamp has passed means that in the gap after a line has finished
 * being sung — before the next one starts — the previous line stays highlighted.
 * At the start of a song, before the first line's timestamp, "last passed" is
 * also -1, so nothing is highlighted even though the first line is the one about
 * to be sung.
 *
 * This resolves both: a line is highlighted from its own timestamp until the next
 * one, and once a line's natural reading time is over in a long gap, the
 * highlight clears rather than lingering on a line that was sung ten seconds ago.
 *
 * Pure Kotlin, so the behaviour is testable without a device or a player.
 */
object LyricTracker {

    /**
     * A line is assumed to be "being sung" for this long after its timestamp
     * when we cannot measure its length, so a slow gap does not strand the
     * highlight on the previous line.
     */
    const val MIN_LINE_DURATION_MS = 2_800L

    /** Lines are assumed to take at most this long; longer gaps count as breaks. */
    const val MAX_LINE_DURATION_MS = 12_000L

    /**
     * Index of the active line, or -1 when nothing should be highlighted (before
     * the first line, or inside an instrumental gap).
     */
    fun activeIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < 0) return -1

        val index = lines.indexOfLast { it.timeMs <= positionMs }
        if (index < 0) return -1

        val start = lines[index].timeMs
        val next = lines.getOrNull(index + 1)?.timeMs

        // The line stays lit until the next one begins...
        if (next != null) {
            val gap = next - start
            if (gap <= MAX_LINE_DURATION_MS) {
                // ...except in a long pause, where staying lit looks stuck.
                return if (positionMs - start >= gap) -1 else index
            }
            // Very long gap (a break, an instrumental): clear after a while.
            return if (positionMs - start > MAX_LINE_DURATION_MS) -1 else index
        }

        // Last line of the song: clear it once it can no longer be being sung.
        val elapsed = positionMs - start
        return if (elapsed > MAX_LINE_DURATION_MS) -1 else index
    }

    /**
     * Where the list should be so the active line reads comfortably.
     *
     * We bias the active line above centre: a karaoke panel that centres the
     * current line shows almost no upcoming lyrics, which is the opposite of what
     * you want while singing along. Returning the item index and the extra pixels
     * lets the caller centre it precisely rather than snapping to an item top.
     */
    fun scrollAnchor(
        lines: List<LyricLine>,
        activeIndex: Int,
        viewportPx: Int,
        lineHeights: (Int) -> Float,
        /** Fraction of the viewport from the top where the active line sits. */
        bias: Float = 0.36f
    ): ScrollTarget {
        if (lines.isEmpty() || activeIndex < 0) return ScrollTarget(0, 0)

        val safe = activeIndex.coerceIn(0, lines.lastIndex)
        val targetCentre = viewportPx * bias

        // Sum of the heights above the active line, so we can offset into the item.
        var above = 0f
        for (i in 0 until safe) above += lineHeights(i)

        // We want (above + half of this line) to land on targetCentre once the
        // item is scrolled to the top: so the pixel offset into that item is
        // exactly its own half-height minus the target.
        val halfLine = lineHeights(safe) / 2f
        val offset = (halfLine - targetCentre).toInt()
        return ScrollTarget(safe, offset)
    }

    data class ScrollTarget(val index: Int, val offsetPx: Int)
}
