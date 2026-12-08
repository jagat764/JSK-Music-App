package app.jskmusic.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Derives a usable accent colour from album artwork.
 *
 * Picking "the dominant colour" is the obvious approach and the one that looks
 * worst: covers are usually mid-grey or washed-out, so the result is mud. This
 * scores candidate colours instead and insists on three things:
 *
 *  1. **Enough saturation** to read as a colour at all.
 *  2. **Enough brightness** to be legible on a black background.
 *  3. **Distance from the default accent**, so a grey cover simply leaves the
 *     theme alone rather than tinting everything beige.
 *
 * If nothing qualifies the caller gets null and the app keeps its own green,
 * which is a deliberate, common outcome rather than a fallback failure.
 *
 * All maths here is plain Kotlin (no Android or Compose types) so it can be
 * tested without a device.
 */
object AlbumPalette {

    /** A colour that survived the scoring, with its original weight. */
    data class Swatch(val rgb: Int, val population: Int)

    /** Saturation and brightness floors, in HSL terms (0..1). */
    private const val MIN_SATURATION = 0.28f
    private const val MIN_LIGHTNESS = 0.30f
    private const val MAX_LIGHTNESS = 0.82f

    /** The app's own accent: a cover too close to it gains nothing. */
    private const val DEFAULT_ACCENT = 0x1ED760

    /**
     * Picks the best accent from a histogram of quantised colours.
     *
     * @param buckets colour -> pixel count, already quantised (e.g. to 5 bits
     *   per channel). Quantised histograms are what a real extractor produces.
     */
    fun pick(buckets: Map<Int, Int>): Int? {
        if (buckets.isEmpty()) return null

        val scored = buckets.mapNotNull { (rgb, population) ->
            val hsl = toHsl(rgb)
            if (hsl.saturation < MIN_SATURATION) return@mapNotNull null
            if (hsl.lightness < MIN_LIGHTNESS || hsl.lightness > MAX_LIGHTNESS) return@mapNotNull null

            // Favour well-populated buckets, but not so much that a huge dull
            // area outranks a smaller vivid one.
            var score = population.toFloat().pow(0.65f)

            // Prefer a mid lightness: pure white or near-black areas are usually
            // backgrounds and text, not the colour of the cover.
            val midpoint = (MIN_LIGHTNESS + MAX_LIGHTNESS) / 2f
            score *= 1f - abs(hsl.lightness - midpoint) * 1.4f

            // Vivid colours read as "the cover's colour"; muted ones do not.
            score *= 0.5f + hsl.saturation * 0.9f

            // Do not repaint the app in its own colour.
            if (hueDistance(rgb, DEFAULT_ACCENT) < 0.06f) score *= 0.25f

            Swatch(rgb, (score * 1000).toInt())
        }

        val best = scored.maxByOrNull { it.population } ?: return null
        // Refuse near-greys deterministically: they pass saturation only by noise.
        return if (saturationOf(best.rgb) < MIN_SATURATION) null else best.rgb
    }

    /** Reads a single ARGB pixel, ignoring alpha. Kept for the extractor. */
    fun fromPixel(argb: Int): Int = argb and 0xFFFFFF

    /**
     * Quantises a pixel to a coarse bucket key (5 bits per channel).
     *
     * Coarse on purpose: exact colours from a photo are almost all unique, so a
     * histogram of raw pixels says nothing about which colour dominates.
     */
    fun bucketKey(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val qr = (r shr 3) shl 3
        val qg = (g shr 3) shl 3
        val qb = (b shr 3) shl 3
        return (qr shl 16) or (qg shl 8) or qb
    }

    /** Builds a histogram from raw pixels, ignoring transparent ones. */
    fun histogram(pixels: IntArray): Map<Int, Int> {
        val counts = HashMap<Int, Int>()
        pixels.forEach { pixel ->
            if ((pixel ushr 24) < 0x40) return@forEach // mostly transparent
            val key = bucketKey(pixel)
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts
    }

    /**
     * Nudges a colour brighter until it is legible on black, keeping its hue.
     *
     * A cover's own colour is often too dark to use as text or an icon tint; this
     * lifts lightness without turning it into white.
     */
    fun legibleOnBlack(rgb: Int, minLightness: Float = 0.55f): Int {
        var hsl = toHsl(rgb)
        if (hsl.lightness >= minLightness) return rgb
        hsl = hsl.copy(lightness = minLightness)
        return fromHsl(hsl.hue, hsl.saturation, hsl.lightness)
    }

    // ------------------------------------------------------------------ colour

    data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

    fun toHsl(rgb: Int): Hsl {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val lightness = (maxC + minC) / 2f

        if (maxC == minC) return Hsl(0f, 0f, lightness)

        val delta = maxC - minC
        val saturation = if (lightness > 0.5f) {
            delta / (2f - maxC - minC)
        } else {
            delta / (maxC + minC)
        }
        val hue = when (maxC) {
            r -> ((g - b) / delta + (if (g < b) 6f else 0f)) / 6f
            g -> ((b - r) / delta + 2f) / 6f
            else -> ((r - g) / delta + 4f) / 6f
        }
        return Hsl(hue, saturation.coerceIn(0f, 1f), lightness.coerceIn(0f, 1f))
    }

    fun fromHsl(hue: Float, saturation: Float, lightness: Float): Int {
        if (saturation <= 0f) {
            val v = (lightness * 255f).toInt().coerceIn(0, 255)
            return (v shl 16) or (v shl 8) or v
        }
        val q = if (lightness < 0.5f) {
            lightness * (1f + saturation)
        } else {
            lightness + saturation - lightness * saturation
        }
        val p = 2f * lightness - q
        fun channel(t: Float): Int {
            var tt = t
            if (tt < 0f) tt += 1f
            if (tt > 1f) tt -= 1f
            val value = when {
                tt < 1f / 6f -> p + (q - p) * 6f * tt
                tt < 0.5f -> q
                tt < 2f / 3f -> p + (q - p) * (2f / 3f - tt) * 6f
                else -> p
            }
            return (value * 255f).toInt().coerceIn(0, 255)
        }
        val r = channel(hue + 1f / 3f)
        val g = channel(hue)
        val b = channel(hue - 1f / 3f)
        return (r shl 16) or (g shl 8) or b
    }

    private fun saturationOf(rgb: Int): Float = toHsl(rgb).saturation

    /** Circular distance between two hues, 0 (same) .. 0.5 (opposite). */
    private fun hueDistance(a: Int, b: Int): Float {
        val ha = toHsl(a).hue
        val hb = toHsl(b).hue
        val d = abs(ha - hb)
        return min(d, 1f - d)
    }
}
