package app.jskmusic.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.jskmusic.data.AudioDownloader
import app.jskmusic.data.LibraryStore
import app.jskmusic.data.MusicApi
import app.jskmusic.data.AppSettings
import app.jskmusic.data.SettingsStore
import app.jskmusic.data.QueueSnapshot
import app.jskmusic.data.QueueStore
import app.jskmusic.data.Track
import app.jskmusic.data.TrackCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single source of truth for playback. Connects to [PlaybackService] through a
 * MediaController, resolves playable URLs lazily (search results carry no audio
 * URL), and exposes a small immutable snapshot the Compose UI can observe.
 */
class PlayerController(
    private val context: Context,
    private val api: MusicApi,
    private val library: LibraryStore,
    private val settings: SettingsStore,
    private val cache: TrackCache,
    private val downloader: AudioDownloader,
    private val queueStore: QueueStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * 8D audio lives in the audio pipeline itself, so the controller keeps it in
     * step with Settings. Toggling it is instant and needs no re-prepare.
     */
    val spatial = SpatialAudioProcessor()

    private var controller: MediaController? = null
    @Volatile private var building: Boolean = false

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    /** Tracks keyed by media id so the player's item list can be shown as songs. */
    private val tracksById = HashMap<String, Track>()

    @Volatile private var queuedTracks: List<Track> = emptyList()
    @Volatile private var currentIndex: Int = -1
    @Volatile private var playbackSpeed: Float = 1f

    /** Incremented on every user-initiated play; stale jobs check it and bail. */
    @Volatile private var playToken: Int = 0

    /** Set once per failing item so a bad track is skipped, never retried. */
    @Volatile private var skippedAfterError: Boolean = false

    /** Guards the one-shot queue restore at startup. */
    @Volatile private var restored: Boolean = false

    private var resolveJob: Job? = null
    private var positionTicker: Job? = null
    private var sleepJob: Job? = null
    private var radioJob: Job? = null

    /** Every song id heard this session — radio never repeats these. */
    private val heardIds = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /**
     * ExoPlayer reports a fatal playback failure through the listener. If nothing
     * handles it the player parks in STATE_IDLE and the UI shows a dead spinner,
     * which reads as a crash. Surface it and fall back to the next playable item.
     */
    private val errorListener = object : Player.Listener {
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            Log.w(TAG, "Playback failed: ${error.errorCodeName}", error)
            _state.value = _state.value.copy(isLoading = false, error = PLAYBACK_FAILED)

            val c = controller ?: return
            // A broken item would otherwise be retried on every prepare(), which
            // is what made "next" appear to hang. Skip it once, then give up.
            if (!skippedAfterError) {
                skippedAfterError = true
                runCatching {
                    val next = c.currentMediaItemIndex + 1
                    if (next < c.mediaItemCount) c.seekTo(next, 0) else c.seekTo(0, 0)
                }
                return
            }

            // Every remaining item is broken (often a dead CDN or no network).
            // Stop cleanly instead of looping through the queue forever.
            runCatching { c.pause() }
            _state.value = _state.value.copy(
                isLoading = false,
                isPlaying = false,
                error = "No song in this queue could be played. Check your connection."
            )
        }

        override fun onPlayerErrorChanged(error: androidx.media3.common.PlaybackException?) {
            if (error == null) {
                skippedAfterError = false
                _state.value = _state.value.copy(error = null)
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncState(player)
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                player.currentMediaItem?.mediaId?.let { id ->
                    heardIds.add(id)
                    val seed = tracksById[id]
                    val session = controller
                    if (seed != null && session != null) maybeQueueRadio(session, seed)
                }
            }
        }
    }

    init {
        syncSpatial(settings.current)
        // Follow settings live, so toggling skip-silence or normalisation takes
        // effect on the next track without an app restart.
        scope.launch {
            settings.state.collect { config -> syncAudioPreferences(config) }
        }
    }

    /**
     * Applies volume normalisation.
     *
     * Skip-silence is *not* here: it exists on ExoPlayer but not on the
     * MediaController this class holds, so PlaybackService owns it instead.
     *
     * Re-applied on every settings change because the gain also has to be
     * restored after a service restart, which builds a fresh player.
     */
    fun syncAudioPreferences(config: AppSettings = settings.current) {
        val c = controller ?: return
        runCatching {
            c.volume = if (config.normalizeVolume) NORMALIZED_VOLUME else 1f
        }.onFailure { Log.w(TAG, "Could not apply audio preferences", it) }
    }

    /** Applies the current 8D settings to the processor. */
    fun syncSpatial(config: AppSettings = settings.current) {
        spatial.intensity = if (config.spatialEnabled) config.spatialIntensity / 100f else 0f
        spatial.orbitSeconds = config.spatialOrbitSeconds.toFloat().coerceIn(4f, 30f)
        // The 1–16 depth scale is derived from the existing 0–100 strength
        // setting, so nobody's saved preference changes meaning and no migration
        // is needed: 100 % stays the strongest the app has ever been.
        spatial.level = (1 + (config.spatialIntensity.coerceIn(0, 100) / 100f) * 15f).toInt()
    }

    /**
     * Drives [PlayerUiState.positionMs] while music is playing.
     *
     * Without this the position only changes on discrete player events — a
     * pause, a skip, a seek. During steady playback it is frozen, which the
     * lyrics sheet reads directly, so a highlighted line would sit still for the
     * whole verse and then jump. 200 ms is smooth enough for a line highlight and
     * for a 500 ms-throttled progress bar, and cheap enough to run indefinitely.
     */
    private fun startPositionTicker() {
        if (positionTicker?.isActive == true) return
        positionTicker = scope.launch {
            while (true) {
                val c = controller
                if (c != null && c.isPlaying) {
                    val position = runCatching { c.currentPosition }.getOrNull()
                    if (position != null) {
                        val current = _state.value
                        // Ignore the tick if the player is mid-transition and
                        // reports a position from the outgoing track.
                        if (current.isPlaying) {
                            _state.value = current.copy(positionMs = position.coerceAtLeast(0))
                        }
                    }
                }
                delay(POSITION_TICK_MS)
            }
        }
    }

    fun start() {
        if (controller != null || building) return
        building = true
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.onSuccess { mediaController ->
                controller = mediaController
                mediaController.addListener(listener)
                mediaController.addListener(errorListener)
                syncState(mediaController)
                syncAudioPreferences(settings.current)
                startPositionTicker()
            }.onFailure { Log.e(TAG, "Controller connection failed", it) }
            building = false
        }, ContextCompat.getMainExecutor(context))
    }

    /** Writes the current queue so it survives the process being killed. */
    private fun persistQueue() {
        val snapshot = _state.value
        val tracks = queuedTracks
        if (tracks.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                queueStore.save(
                    QueueSnapshot(
                        tracks = tracks,
                        index = currentIndex.coerceAtLeast(0),
                        positionMs = snapshot.positionMs,
                        shuffle = snapshot.shuffle,
                        savedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    /**
     * Brings back the last queue after the process was killed.
     *
     * Runs once per app start, and only if nothing is already playing — the
     * service can still be alive with the queue intact, in which case restoring
     * would fight it.
     */
    fun restoreQueueIfNeeded() {
        if (restored) return
        restored = true
        val saved = queueStore.load() ?: return
        if (saved.isStale(System.currentTimeMillis())) {
            queueStore.clear()
            return
        }
        if (_state.value.current != null || queuedTracks.isNotEmpty()) return

        queuedTracks = saved.tracks
        currentIndex = saved.index.coerceIn(0, saved.tracks.lastIndex)
        _state.value = _state.value.copy(
            current = saved.tracks[currentIndex],
            currentIndex = currentIndex,
            queue = saved.tracks,
            shuffle = saved.shuffle,
            positionMs = saved.positionMs,
            durationMs = saved.tracks[currentIndex].durationMs,
            isPlaying = false,
            // Deliberately paused: resuming audio by itself after a restart is a
            // surprise, and on Android 12+ it would also be a background-start
            // violation.
            isLoading = false
        )
    }

    fun release() {
        persistQueue()
        resolveJob?.cancel()
        sleepJob?.cancel()
        controller?.removeListener(listener)
        controller?.removeListener(errorListener)
        controller?.release()
        controller = null
    }

    // ---------------------------------------------------------------- commands

    fun playTracks(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        queuedTracks = tracks
        currentIndex = startIndex.coerceIn(0, tracks.lastIndex)
        heardIds.clear()
        heardIds.addAll(tracks.map { it.id })
        radioJob?.cancel()
        radioJob = null
        playToken++
        skippedAfterError = false

        val c = controller
        if (c == null) {
            // The service connection is still being established; show the song
            // immediately and prepare as soon as the controller arrives.
            _state.value = _state.value.copy(
                current = tracks[currentIndex],
                currentIndex = currentIndex,
                queue = tracks,
                isPlaying = false,
                isLoading = true,
                shuffle = shuffle,
                error = null
            )
            start()
            scope.launch {
                val connected = awaitController()
                if (connected != null) {
                    connected.shuffleModeEnabled = shuffle
                    prepareQueue(connected, currentIndex)
                }
            }
            return
        }
        c.shuffleModeEnabled = shuffle
        prepareQueue(c, currentIndex)
        persistQueue()
    }

    /**
     * Play [track] as part of [list], using the index captured with the tap.
     *
     * Rows used to compute `list.indexOf(track)` at click time against a list that
     * might have been replaced by a recomposition (a language tab switch, a new
     * search, a refreshed shelf). The index then belonged to a different list and
     * the wrong song started — which reads as "the button is stuck".
     */
    fun playAt(list: List<Track>, index: Int) {
        if (list.isEmpty()) return
        playTracks(list, index.coerceIn(0, list.lastIndex))
    }

    fun play(track: Track) {
        val c = controller
        val existing = queuedTracks.indexOfFirst { it.id == track.id }
        if (existing >= 0 && c != null && existing < c.mediaItemCount) {
            currentIndex = existing
            c.seekToDefaultPosition(existing)
            if (c.playbackState == Player.STATE_IDLE) prepareQueue(c, existing)
            else c.play()
            return
        }
        playTracks(listOf(track))
    }

    fun togglePlayPause() {
        val c = controller ?: return
        when {
            c.playbackState == Player.STATE_IDLE -> prepareQueue(c, currentIndex.coerceAtLeast(0))
            c.isPlaying -> c.pause()
            else -> c.play()
        }
        syncState(c)
    }

    fun next() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val atEnd = c.currentMediaItemIndex >= c.mediaItemCount - 1
        if (atEnd && c.repeatMode == Player.REPEAT_MODE_OFF) {
            // Reaching the end with no autoplay queued used to make "next" a no-op.
            val seed = _state.value.current ?: queuedTracks.lastOrNull()
            if (seed != null && settings.current.autoplayRadio) {
                radioJob?.cancel()
                radioJob = null
                queueMoreLike(seed)
                _state.value = _state.value.copy(isLoading = true)
                return
            }
            runCatching { c.pause() }
            runCatching { c.seekTo(0, 0) }
            return
        }
        runCatching { c.seekToNextMediaItem() }
    }

    /** Appends radio picks for [seed] behind the current queue. */
    private fun queueMoreLike(seed: Track) {
        val token = playToken
        val c = controller ?: return
        radioJob = scope.launch {
            val picks = withContext(Dispatchers.IO) { api.radio(seed.id, heardIds) }
            if (picks.isEmpty() || token != playToken) {
                _state.value = _state.value.copy(isLoading = false)
                return@launch
            }
            val urls = withContext(Dispatchers.IO) { api.resolveStreams(picks) }
            val items = picks.mapNotNull { track ->
                urls[track.id]?.let { url ->
                    tracksById[track.id] = track
                    heardIds.add(track.id)
                    buildMediaItem(track, url)
                }
            }
            if (items.isEmpty()) {
                _state.value = _state.value.copy(isLoading = false)
                return@launch
            }
            runCatching {
                c.addMediaItems(items)
                c.seekToNextMediaItem()
                c.prepare()
                c.playWhenReady = true
            }
            _state.value = _state.value.copy(
                isLoading = false,
                queue = queuedTracks + picks,
                radioActive = true
            )
        }
    }

    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 3_000) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0))
        _state.value = _state.value.copy(positionMs = positionMs)
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        _state.value = _state.value.copy(shuffle = c.shuffleModeEnabled)
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _state.value = _state.value.copy(repeat = c.repeatMode)
    }

    /** Appends a song to the end of the active queue. */
    fun addToQueue(track: Track) {
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            // Nothing playing yet: "add to queue" should just start the song.
            play(track)
            return
        }
        queuedTracks = queuedTracks + track
        tracksById[track.id] = track
        _state.value = _state.value.copy(queue = queuedTracks)
        scope.launch {
            val url = withContext(Dispatchers.IO) { api.resolveStream(track) } ?: return@launch
            runCatching { c.addMediaItem(buildMediaItem(track, url)) }
        }
    }

    /** Queues a song to play right after the current one. */
    fun playNextInQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            play(track)
            return
        }
        val insertAt = (c.currentMediaItemIndex + 1).coerceAtLeast(0)
        queuedTracks = queuedTracks.toMutableList().apply {
            val index = (currentIndex + 1).coerceIn(0, size)
            add(index, track)
        }
        tracksById[track.id] = track
        _state.value = _state.value.copy(queue = queuedTracks)
        scope.launch {
            val url = withContext(Dispatchers.IO) { api.resolveStream(track) } ?: return@launch
            runCatching { c.addMediaItem(insertAt, buildMediaItem(track, url)) }
        }
    }

    /** 0.5x – 2x, applied to the active player and remembered for the next queue. */
    /** Quick toggle used by the player screen's 8D button. */
    fun toggleSpatial(): Boolean {
        val next = !settings.current.spatialEnabled
        settings.setSpatialEnabled(next)
        syncSpatial()
        return next
    }

    fun setSpeed(speed: Float) {
        playbackSpeed = speed.coerceIn(0.5f, 2f)
        controller?.setPlaybackSpeed(playbackSpeed)
        _state.value = _state.value.copy(speed = playbackSpeed)
    }

    /**
     * Start a "song radio": the seed first, then similar tracks that keep
     * flowing. This is the endless-play feature other apps gate behind premium.
     */
    fun startRadio(seed: Track) {
        // Radio used to seed the player and then immediately rebuild it a second
        // time when the picks arrived. That double swap is what made the app fall
        // over on a cold start. Now the seed is shown instantly, and the player
        // gets exactly one queue once the picks are resolved.
        val token = ++playToken
        resolveJob?.cancel()
        radioJob?.cancel()
        radioJob = null

        queuedTracks = listOf(seed)
        currentIndex = 0
        heardIds.clear()
        heardIds.add(seed.id)
        _state.value = _state.value.copy(
            current = seed,
            currentIndex = 0,
            queue = listOf(seed),
            isPlaying = false,
            isLoading = true,
            shuffle = false,
            error = null,
            radioActive = true
        )

        resolveJob = scope.launch {
            val (seedUrl, picks, urls) = withContext(Dispatchers.IO) {
                val seedUrl = api.resolveStream(seed)
                val picks = api.radio(seed.id, setOf(seed.id), 20)
                Triple(seedUrl, picks, api.resolveStreams(picks))
            }
            if (token != playToken) return@launch

            val playable = picks.mapNotNull { track -> urls[track.id]?.let { track to it } }
            if (seedUrl == null && playable.isEmpty()) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = "Radio is unavailable right now. Check your connection.",
                    radioActive = false
                )
                return@launch
            }

            playable.forEach { (track, url) ->
                tracksById[track.id] = track
                heardIds.add(track.id)
                downloader.prefetch(track, url)
            }

            val queue = listOf(seed) + playable.map { it.first }
            queuedTracks = queue
            _state.value = _state.value.copy(queue = queue, radioActive = true)

            val c = controller ?: awaitController()
            if (c == null || token != playToken) return@launch

            runCatching {
                if (c.isPlaying) c.pause()
                c.clearMediaItems()
                val items = listOfNotNull(seedUrl?.let { buildMediaItem(seed, it) }) +
                    playable.map { (track, url) -> buildMediaItem(track, url) }
                c.addMediaItems(items)
                c.prepare()
                c.seekTo(0, 0)
                c.setPlaybackSpeed(playbackSpeed)
                syncAudioPreferences(settings.current)
                c.playWhenReady = true
                library.addRecent(seed)
                syncState(c)
            }.onFailure {
                Log.w(TAG, "Radio start failed", it)
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = "Radio could not start. Please try again."
                )
            }
        }
    }

    fun sleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.value = _state.value.copy(sleepTimerEndsAt = 0L)
            return
        }
        _state.value = _state.value.copy(
            sleepTimerEndsAt = System.currentTimeMillis() + minutes * 60_000L
        )
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            controller?.pause()
            _state.value = _state.value.copy(sleepTimerEndsAt = 0L)
        }
    }

    // ---------------------------------------------------------------- internals

    private suspend fun awaitController(): MediaController? {
        repeat(50) {
            controller?.let { return it }
            start()
            delay(100)
        }
        return controller
    }

    /**
     * Autoplay radio: when the queue has three or fewer tracks left, pull
     * suggestions for the current song and append them. Turn it off in Settings
     * for strict album listening.
     */
    private fun maybeQueueRadio(c: MediaController, seed: Track) {
        if (!settings.current.autoplayRadio) return
        if (radioJob?.isActive == true) return
        val remaining = c.mediaItemCount - c.currentMediaItemIndex
        if (remaining > 3) return

        val token = playToken
        radioJob = scope.launch {
            val suggestion = withContext(Dispatchers.IO) {
                api.radio(seed.id, heardIds)
            }
            // If the user started another album/radio meanwhile, drop these picks
            // instead of appending them to an unrelated queue.
            if (suggestion.isEmpty() || token != playToken) return@launch

            val urls = withContext(Dispatchers.IO) { api.resolveStreams(suggestion) }
            suggestion.forEach { track ->
                val url = urls[track.id] ?: return@forEach
                tracksById[track.id] = track
                queuedTracks = queuedTracks + track
                runCatching { c.addMediaItem(buildMediaItem(track, url)) }
                downloader.prefetch(track, url)
            }
            _state.value = _state.value.copy(queue = queuedTracks, radioActive = true)
            // One shot per track change; onEvents will call us again if needed.
        }
    }

    /** Number of songs available offline, for the Library/Downloads screen. */
    fun cachedCount(): Int = cache.cachedIds.value.size

    fun cachedBytes(): Long = cache.totalBytes()

    /** Explicit download (used by the ⋮ menu); returns true when the file landed. */
    suspend fun download(track: Track): Boolean {
        val url = cache.localUri(track.id)
            ?: api.resolveStream(track)
            ?: return false
        if (url.startsWith("file:")) return true
        val file = downloader.downloadNow(track, url)
        cache.refresh()
        return file != null
    }

    /**
     * Resolves the whole queue in batched requests (one call per 20 songs), then
     * loads it into the player and seeks to [index]. Resolving up front means
     * next/previous always have a real URL, so skipping never hits a 404.
     */
    private fun prepareQueue(c: MediaController, index: Int) {
        val snapshot = queuedTracks
        if (snapshot.isEmpty()) return
        val safeIndex = index.coerceIn(0, snapshot.lastIndex)
        _state.value = _state.value.copy(
            isLoading = true,
            current = snapshot[safeIndex],
            currentIndex = safeIndex,
            queue = snapshot,
            error = null
        )
        val token = ++playToken

        resolveJob?.cancel()
        resolveJob = scope.launch {
            val urls = withContext(Dispatchers.IO) { api.resolveStreams(snapshot) }
            // A newer play request may have landed while we were resolving; if so
            // this queue is stale and must not touch the player.
            if (token != playToken) return@launch
            val playable = snapshot.mapNotNull { track -> urls[track.id]?.let { track to it } }
            if (playable.isEmpty()) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = "Couldn't load \"${snapshot[safeIndex].title}\". Check your connection."
                )
                return@launch
            }

            playable.forEach { (track, url) ->
                tracksById[track.id] = track
                heardIds.add(track.id)
                // Auto-saving is opt-in; by default the user taps download.
                if (settings.current.offlineCache && !url.startsWith("file:")) {
                    downloader.prefetch(track, url)
                }
            }
            val playIndex = playable.indexOfFirst { it.first.id == snapshot[safeIndex].id }
                .coerceAtLeast(0)

            runCatching {
                // Pause first: clearing a queue mid-playback makes some devices
                // throw inside the audio pipeline.
                if (c.isPlaying) c.pause()
                c.clearMediaItems()
                c.addMediaItems(playable.map { (track, url) -> buildMediaItem(track, url) })
                c.prepare()
                c.seekTo(playIndex, 0)
                c.setPlaybackSpeed(playbackSpeed)
                syncAudioPreferences(settings.current)
                c.playWhenReady = true
                playable[playIndex].first.let { library.addRecent(it) }
                currentIndex = playIndex
                syncState(c)
                maybeQueueRadio(c, playable[playIndex].first)
            }.onFailure {
                Log.w(TAG, "Queue preparation failed", it)
                _state.value = _state.value.copy(isLoading = false, error = "Playback error")
            }
        }
    }

    private fun syncState(c: Player) {
        runCatching { syncStateUnsafe(c) }
            .onFailure { Log.w(TAG, "State sync skipped", it) }
    }

    private fun syncStateUnsafe(c: Player) {
        // Mirror the player's own item list so the queue sheet never drifts.
        val items = (0 until c.mediaItemCount).mapNotNull { i ->
            tracksById[c.getMediaItemAt(i).mediaId]
        }
        if (items.isNotEmpty()) queuedTracks = items

        val index = c.currentMediaItemIndex
        if (index >= 0) currentIndex = index
        // `items` can legitimately be shorter than the player's list when ExoPlayer
        // reports an item before we have mapped its id; never fall back to null
        // over an existing track, and never let the index escape the list.
        val safeQueuedIndex = currentIndex.coerceIn(0, queuedTracks.lastIndex.coerceAtLeast(0))
        val current = items.getOrNull(index)
            ?: queuedTracks.getOrNull(safeQueuedIndex)
            ?: _state.value.current

        _state.value = _state.value.copy(
            queue = items.ifEmpty { queuedTracks },
            currentIndex = currentIndex,
            current = current,
            isPlaying = c.isPlaying,
            isLoading = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: current?.durationMs ?: 0L,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            error = null
        )
    }

    private fun buildMediaItem(track: Track, url: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artists)
            .setAlbumTitle(track.album)
            .setArtworkUri(track.imageUrl?.let { Uri.parse(it) })
            .setIsPlayable(true)
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(url)
            .setMediaMetadata(metadata)
            .build()
    }

    private companion object {
        const val TAG = "PlayerController"

        /**
         * Gain used by the simple normaliser.
         *
         * Deliberately a single fixed attenuation rather than per-track
         * measurement: calculating real loudness (EBU R128) would mean decoding
         * each file twice, which is far too expensive for a lite app. A modest
         * 0.87 trims the loudest masters and makes quiet tracks feel closer
         * without ever clipping — honest about being an approximation.
         */
        const val NORMALIZED_VOLUME = 0.87f

        /** How often the UI position is refreshed while playing. */
        const val POSITION_TICK_MS = 200L
        const val PLAYBACK_FAILED = "This song could not be played. Skipping…"
    }
}

data class PlayerUiState(
    val current: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeat: Int = 0,
    val sleepTimerEndsAt: Long = 0L,
    val error: String? = null,
    val radioActive: Boolean = false,
    val speed: Float = 1f
)
