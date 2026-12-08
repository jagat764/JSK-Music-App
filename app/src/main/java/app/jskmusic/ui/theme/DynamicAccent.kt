package app.jskmusic.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult

/**
 * The accent colour currently in use, derived from the playing track's artwork.
 *
 * Exposed as a CompositionLocal rather than threaded through every screen: the
 * colour is genuinely global (it follows the player, not the screen), and adding
 * a parameter to forty composables to pass one colour would be worse.
 */
val LocalAccent = compositionLocalOf { JskColors.Accent }

/**
 * Extracts an accent from [url] and updates [LocalAccent].
 *
 * Deliberately cheap: the image is decoded at 48 px by Coil (already cached for
 * the UI, so this costs no extra download) and sampled on a coarse grid rather
 * than pixel by pixel. Anything larger would put real work on the main thread for
 * a decoration.
 */
@Composable
fun DynamicAccentProvider(
    url: String?,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    var accent by remember(url, enabled) {
        mutableStateOf(if (enabled) null else JskColors.Accent)
    }

    LaunchedEffect(url, enabled) {
        if (!enabled || url.isNullOrBlank()) {
            accent = null
            return@LaunchedEffect
        }
        // Decoding off the main thread: even at 48 px this touches disk and a
        // decoder, and doing that on the UI thread shows up as a jank frame.
        val picked = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { extractAccent(context, url) }.getOrNull()
        }
        accent = picked?.let { Color(it) }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalAccent provides (accent ?: JskColors.Accent)
    ) {
        content()
    }
}

/** Decodes a small version of [url] and returns an accent, or null. */
private suspend fun extractAccent(context: Context, url: String): Int? {
    val request = ImageRequest.Builder(context)
        .data(url)
        // 48 px is plenty to judge a cover's colour and keeps decode trivial.
        .size(48)
        .allowHardware(false) // hardware bitmaps cannot be read back
        .build()

    val result = context.imageLoader.execute(request)
    val bitmap = (result as? SuccessResult)?.drawable?.let {
        (it as? android.graphics.drawable.BitmapDrawable)?.bitmap
    } ?: return null

    val pixels = samplePixels(bitmap)
    val buckets = AlbumPalette.histogram(pixels)
    val picked = AlbumPalette.pick(buckets) ?: return null
    // Lift it so it is readable on black; an accent that disappears into the
    // background is worse than no accent at all.
    return AlbumPalette.legibleOnBlack(picked, minLightness = 0.58f)
}

/** Reads a coarse grid: every nth pixel, capped so huge images stay cheap. */
private fun samplePixels(bitmap: Bitmap): IntArray {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return IntArray(0)

    val step = maxOf(1, minOf(width, height) / 32)
    val out = ArrayList<Int>(1024)
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            runCatching { out.add(bitmap.getPixel(x, y)) }
            x += step
        }
        y += step
    }
    return out.toIntArray()
}
