package app.jskmusic.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Neon-on-black, the way a music app should feel. */
object JskColors {
    val Accent = Color(0xFF1ED760)
    val AccentDim = Color(0xFF12B34B)
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF121212)
    val SurfaceHigh = Color(0xFF1C1C1E)
    val SurfaceHighest = Color(0xFF26262A)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3B3)
    val Divider = Color(0xFF232326)
    val Danger = Color(0xFFF15E6C)
}

/**
 * The scheme follows [accent], which follows the playing track's artwork.
 *
 * Built per accent rather than cached in one val: a dynamic accent that only
 * recolours our own components and leaves Material's (sliders, switches, ripples)
 * on the old green looks broken, not dynamic.
 */
private fun schemeFor(accent: Color) = darkColorScheme(
    primary = accent,
    onPrimary = Color.Black,
    primaryContainer = accent,
    onPrimaryContainer = Color.Black,
    secondary = accent.copy(alpha = 0.78f),
    onSecondary = Color.Black,
    background = JskColors.Background,
    onBackground = JskColors.TextPrimary,
    surface = JskColors.Surface,
    onSurface = JskColors.TextPrimary,
    surfaceVariant = JskColors.SurfaceHigh,
    onSurfaceVariant = JskColors.TextSecondary,
    surfaceContainer = JskColors.Surface,
    surfaceContainerHigh = JskColors.SurfaceHigh,
    surfaceContainerHighest = JskColors.SurfaceHighest,
    error = JskColors.Danger,
    outline = JskColors.Divider,
    outlineVariant = JskColors.Divider
)

private val JskTypography = Typography(
    displaySmall = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun JskMusicTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
    }
    val accent = LocalAccent.current
    MaterialTheme(
        colorScheme = schemeFor(accent),
        typography = JskTypography,
        content = content
    )
}
