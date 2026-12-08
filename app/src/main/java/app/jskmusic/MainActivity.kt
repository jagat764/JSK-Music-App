package app.jskmusic

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jskmusic.ui.JskRoot
import app.jskmusic.ui.Routes
import app.jskmusic.ui.theme.DynamicAccentProvider
import app.jskmusic.ui.theme.JskMusicTheme

class MainActivity : ComponentActivity() {

    /** Set when a shortcut asks for a destination while the app is already open. */
    private val pendingRoute = androidx.compose.runtime.mutableStateOf<String?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as JskApp).container
        container.player.start()
        // Bring back the last queue if the process was killed while playing.
        // Paused on restore, never auto-playing.
        container.player.restoreQueueIfNeeded()

        askForNotificationPermission()

        // A launcher shortcut (or a jskmusic:// link) decides where to land.
        val startRoute = routeFor(intent?.action ?: intent?.dataString)

        setContent {
            // Watching the player here (tiny, two values) keeps the accent in one
            // place instead of threading a colour through every screen.
            val state by container.player.state.collectAsStateWithLifecycle()
            val settingsState by container.settings.state.collectAsStateWithLifecycle()
            val playingArtwork = state.current?.imageUrl
            val dynamicAccent = settingsState.dynamicAccent

            // The accent follows the playing track's artwork. Wrapped around the
            // theme (not inside it) because the theme reads the accent to build
            // its colour scheme.
            DynamicAccentProvider(
                url = playingArtwork,
                enabled = dynamicAccent
            ) {
            JskMusicTheme {
                JskRoot(
                    container = container,
                    startRoute = startRoute,
                    externalRoute = pendingRoute
                )
            }
            }
        }
    }

    /**
     * `singleTask` means a shortcut tapped while the app is already running does
     * not create a new activity — it re-delivers the intent here. Without this
     * the shortcut silently did nothing, which is worse than not having one.
     */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeFor(intent.action ?: intent.dataString)?.let { pendingRoute.value = it }
    }

    /**
     * Maps a shortcut action or deep link onto an app route.
     *
     * Both forms are accepted: the static shortcuts in res/xml/shortcuts.xml send
     * an action, and `jskmusic://search` style links arrive as a data URI.
     * Anything unrecognised lands on Home rather than on a blank screen.
     */
    private fun routeFor(key: String?): String? = when {
        key == null -> null
        key.contains("SEARCH", ignoreCase = true) -> Routes.SEARCH
        key.contains("LIBRARY", ignoreCase = true) -> Routes.LIBRARY
        key.contains("STUDIO", ignoreCase = true) -> Routes.STUDIO
        key.contains("search", ignoreCase = true) -> Routes.SEARCH
        key.contains("library", ignoreCase = true) -> Routes.LIBRARY
        key.contains("studio", ignoreCase = true) -> Routes.STUDIO
        else -> null
    }

    private fun askForNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            (application as JskApp).container.player.release()
        }
        super.onDestroy()
    }
}
