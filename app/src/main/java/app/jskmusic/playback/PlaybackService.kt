package app.jskmusic.playback

import android.content.Intent
import android.util.Log
import app.jskmusic.JskApp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.launch

/**
 * Background playback with a Media3 session so the system media notification,
 * lock-screen controls, Bluetooth buttons and Android Auto all work.
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    /** Android equalizer + bass boost attached to the audio session. */
    private val equalizerController: EqualizerController by lazy {
        (application as JskApp).container.equalizer
    }

    override fun onCreate() {
        super.onCreate()
        // The 8D processor is always part of the chain, because Media3 skips an
        // *inactive* processor entirely and toggling must not need a restart.
        // When 8D is off the processor copies its input byte for byte, so the
        // audio path is equivalent to stock ExoPlayer.
        val container = (application as JskApp).container
        val builder = ExoPlayer.Builder(this)
            .setRenderersFactory(JskRenderersFactory(this, container.player.spatial))
        val exoPlayer = builder
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exoPlayer.repeatMode = Player.REPEAT_MODE_OFF

        // Skip-silence only exists on ExoPlayer (not on the MediaController the
        // UI talks to), so the service owns it and follows settings itself. A
        // custom command across the session would be more code for the same
        // result, and would not survive a service restart.
        exoPlayer.skipSilenceEnabled = container.settings.current.skipSilence
        container.scope.launch {
            container.settings.state.collect { config ->
                runCatching { exoPlayer.skipSilenceEnabled = config.skipSilence }
            }
        }

        // Attach DSP once the audio session exists, then keep it in sync with
        // whatever the user changes in Settings. `audioSessionId` is an
        // ExoPlayer API, not part of the Player interface.
        exoPlayer.addListener(object : Player.Listener {
            override fun onEvents(ignored: Player, events: Player.Events) {
                runCatching { equalizerController.attach(exoPlayer.audioSessionId) }
            }
        })

        // A device that refuses the session (rare DSP/session conflicts) must not
        // take the whole process down; playback simply stays unavailable.
        //
        // The watchdog watches for a *burst* of failures and, if one happens,
        // permanently disables the 8D stage. Safer than shipping an effect that
        // can silence the app: with the effect off the audio path is stock
        // ExoPlayer. A single bad track does not trip it.
        exoPlayer.addListener(object : Player.Listener {
            private val watchdog = PlaybackWatchdog(threshold = 3)

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (watchdog.recordFailure(System.currentTimeMillis())) {
                    Log.w("PlaybackService", "Disabling 8D after ${watchdog.failureCount} failures")
                    container.player.spatial.emergencyDisable()
                    container.settings.setSpatialEnabled(false)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Audio actually coming out means the burst is over.
                if (isPlaying) watchdog.recordSuccess()
            }
        })

        mediaSession = runCatching {
            MediaSession.Builder(this, exoPlayer)
                .setSessionActivity(openAppIntent())
                .build()
        }.onFailure { Log.e("PlaybackService", "MediaSession creation failed", it) }.getOrNull()
    }

    /**
     * Where the system should send the user when they tap the media notification,
     * the lock-screen controls or the "open app" header. Pointing this at our own
     * activity is what stops Android from resolving a stray browser intent.
     */
    private fun openAppIntent(): android.app.PendingIntent {
        val intent = Intent(this, app.jskmusic.MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_APP_MUSIC)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return android.app.PendingIntent.getActivity(
            this,
            0,
            intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.isPlaying || player.mediaItemCount == 0) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        equalizerController.release()
        super.onDestroy()
    }
}
