package app.jskmusic.ui

import android.net.Uri
import androidx.compose.runtime.staticCompositionLocalOf
import app.jskmusic.AppContainer

/**
 * Route names and builders. Strings only — no argument serialization needed.
 *
 * SEARCH is declared with an optional `q` argument. Navigating to plain
 * "search" is valid because the argument has a default, which is what the
 * bottom tab does; the search screen calls [search] when it needs to prefill.
 */
object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val PLAYER = "player"
    const val SETTINGS = "settings"

    const val SEARCH = "search?q={q}"

    const val ALBUM = "album/{id}"
    const val ARTIST = "artist/{id}"
    const val REMOTE_PLAYLIST = "remote-playlist/{id}"
    const val USER_PLAYLIST = "user-playlist/{id}"
    const val CATEGORY = "category/{title}"
    const val STUDIO = "studio"
    const val AUDIUS = "audius"
    const val ARCHIVE = "archive"
    const val OPENVERSE = "openverse"

    fun search(query: String? = null): String =
        if (query.isNullOrBlank()) "search" else "search?q=${Uri.encode(query)}"

    fun album(id: String) = "album/$id"
    fun artist(id: String) = "artist/$id"
    fun remotePlaylist(id: String) = "remote-playlist/$id"
    fun userPlaylist(id: String) = "user-playlist/$id"
    fun category(title: String) = "category/${Uri.encode(title)}"
}

val LocalAppContainer = staticCompositionLocalOf<AppContainer> {
    error("AppContainer was not provided")
}
