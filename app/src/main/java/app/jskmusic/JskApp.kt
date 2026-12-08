package app.jskmusic

import android.app.Application
import android.content.Context
import app.jskmusic.data.AudioDownloader
import app.jskmusic.data.HomeStore
import app.jskmusic.data.LibraryStore
import app.jskmusic.data.MusicApi
import app.jskmusic.data.QueueStore
import app.jskmusic.data.SourceHealth
import app.jskmusic.data.SearchHistory
import app.jskmusic.data.SettingsStore
import app.jskmusic.data.TrackCache
import app.jskmusic.playback.EqualizerController
import app.jskmusic.playback.PlayerController

/** Manual dependency holder — no DI framework needed for an app this size. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settings: SettingsStore by lazy { SettingsStore(appContext) }
    val cache: TrackCache by lazy { TrackCache(appContext, settings) }
    val downloader: AudioDownloader by lazy { AudioDownloader(cache, settings) }
    val api: MusicApi by lazy { MusicApi(appContext.cacheDir, settings, cache) }
    val health: SourceHealth by lazy { SourceHealth(api) }
    val queue: QueueStore by lazy { QueueStore(appContext) }
    val library: LibraryStore by lazy { LibraryStore(appContext) }
    val history: SearchHistory by lazy { SearchHistory(appContext) }
    val home: HomeStore by lazy { HomeStore(appContext, api) }
    val equalizer: EqualizerController by lazy { EqualizerController(settings) }

    /**
     * Application-lifetime scope for work that must outlive a screen — e.g. the
     * playback service following settings changes. Cancelled implicitly when the
     * process dies, which is exactly right.
     */
    val scope: kotlinx.coroutines.CoroutineScope by lazy {
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate
        )
    }
    val player: PlayerController by lazy {
        PlayerController(appContext, api, library, settings, cache, downloader, queue)
    }

    init {
        // Trim any cache that grew beyond the configured limit while the app
        // was in the background.
        cache.trimToLimit()
    }
}

class JskApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // First thing, so even an early failure is captured for bug reports.
        app.jskmusic.data.CrashLog.install(this)
        container = AppContainer(this)
    }
}
