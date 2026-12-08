package app.jskmusic.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User preferences. Backed by SharedPreferences so they survive restarts, and
 * exposed as a StateFlow so the playback engine, the cache and the UI all read
 * the same values.
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("jsk_settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    val current: AppSettings get() = _state.value

    private fun load(): AppSettings = AppSettings(
        audioQuality = AudioQuality.fromKey(prefs.getString(KEY_QUALITY, null)),
        autoplayRadio = prefs.getBoolean(KEY_AUTOPLAY, true),
        // Off by default: downloading is a deliberate action, not a side effect
        // of pressing play.
        offlineCache = prefs.getBoolean(KEY_OFFLINE, false),
        cacheLimitMb = prefs.getInt(KEY_CACHE_LIMIT, 300),
        // On by default with a gentle "Loudness" curve. Off-by-default meant the
        // effects section looked broken to anyone who never opened Settings.
        equalizerEnabled = prefs.getBoolean(KEY_EQ_ON, true),
        equalizerPreset = prefs.getString(KEY_EQ_PRESET, EqPreset.LOUDNESS.name)
            ?: EqPreset.LOUDNESS.name,
        equalizerBands = prefs.getString(KEY_EQ_BANDS, null)
            ?.split(",")
            ?.mapNotNull { it.toIntOrNull() }
            ?: EqPreset.LOUDNESS.gains,
        bassBoost = prefs.getInt(KEY_BASS, 300),
        spatialEnabled = prefs.getBoolean(KEY_SPATIAL, false),
        spatialIntensity = prefs.getInt(KEY_SPATIAL_LEVEL, 70),
        spatialOrbitSeconds = prefs.getInt(KEY_SPATIAL_ORBIT, 12),
        monoDownmix = prefs.getBoolean(KEY_MONO, false),
        volumeBoost = prefs.getInt(KEY_VOLUME_BOOST, 0),
        dynamicAccent = prefs.getBoolean(KEY_DYNAMIC_ACCENT, true),
        normalizeVolume = prefs.getBoolean(KEY_NORMALIZE, false),
        skipSilence = prefs.getBoolean(KEY_SKIP_SILENCE, false),
    )

    private fun commit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        _state.value = load()
    }

    fun setQuality(quality: AudioQuality) = commit { putString(KEY_QUALITY, quality.key) }

    fun setAutoplayRadio(enabled: Boolean) = commit { putBoolean(KEY_AUTOPLAY, enabled) }

    /** "Save songs automatically while they play". Off unless the user opts in. */
    fun setOfflineCache(enabled: Boolean) = commit { putBoolean(KEY_OFFLINE, enabled) }

    fun setCacheLimitMb(mb: Int) = commit { putInt(KEY_CACHE_LIMIT, mb) }

    fun setEqualizerEnabled(enabled: Boolean) = commit { putBoolean(KEY_EQ_ON, enabled) }

    fun setEqualizerPreset(preset: EqPreset) = commit {
        putString(KEY_EQ_PRESET, preset.name)
        putString(KEY_EQ_BANDS, preset.gains.joinToString(","))
    }

    fun setEqualizerBands(gains: List<Int>) = commit {
        putString(KEY_EQ_BANDS, gains.joinToString(","))
        putString(KEY_EQ_PRESET, if (gains == EqPreset.FLAT.gains) EqPreset.FLAT.name else "CUSTOM")
    }

    fun setBassBoost(strength: Int) = commit { putInt(KEY_BASS, strength.coerceIn(0, 1000)) }

    /** 8D audio on/off. Off means the audio pipeline is untouched. */
    fun setSpatialEnabled(enabled: Boolean) = commit { putBoolean(KEY_SPATIAL, enabled) }

    /** 0-100 strength of the 8D orbit. */
    fun setSpatialIntensity(percent: Int) =
        commit { putInt(KEY_SPATIAL_LEVEL, percent.coerceIn(0, 100)) }

    /** Seconds for one full orbit around the listener. */
    fun setSpatialOrbitSeconds(seconds: Int) =
        commit { putInt(KEY_SPATIAL_ORBIT, seconds.coerceIn(4, 30)) }

    /** Collapse stereo to mono (single earbud / hearing accessibility). */
    fun setMonoDownmix(enabled: Boolean) = commit { putBoolean(KEY_MONO, enabled) }

    fun setDynamicAccent(enabled: Boolean) = commit { putBoolean(KEY_DYNAMIC_ACCENT, enabled) }

    fun setNormalizeVolume(enabled: Boolean) = commit { putBoolean(KEY_NORMALIZE, enabled) }

    fun setSkipSilence(enabled: Boolean) = commit { putBoolean(KEY_SKIP_SILENCE, enabled) }

    /** Extra output headroom, 0-100 percent. */
    fun setVolumeBoost(percent: Int) =
        commit { putInt(KEY_VOLUME_BOOST, percent.coerceIn(0, 100)) }

    private companion object {
        const val KEY_QUALITY = "quality"
        const val KEY_DYNAMIC_ACCENT = "dynamic_accent"
        const val KEY_NORMALIZE = "normalize_volume"
        const val KEY_SKIP_SILENCE = "skip_silence"
        const val KEY_AUTOPLAY = "autoplay"
        const val KEY_OFFLINE = "offline"
        const val KEY_CACHE_LIMIT = "cache_limit"
        const val KEY_EQ_ON = "eq_on"
        const val KEY_EQ_PRESET = "eq_preset"
        const val KEY_EQ_BANDS = "eq_bands"
        const val KEY_BASS = "bass_boost"
        const val KEY_SPATIAL = "spatial_8d"
        const val KEY_SPATIAL_LEVEL = "spatial_level"
        const val KEY_SPATIAL_ORBIT = "spatial_orbit"
        const val KEY_MONO = "mono_downmix"
        const val KEY_VOLUME_BOOST = "volume_boost"
    }
}

data class AppSettings(
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val autoplayRadio: Boolean = true,
    /** Auto-save on play. Deliberately off: downloads are manual by default. */
    val offlineCache: Boolean = false,
    val cacheLimitMb: Int = 300,
    val equalizerEnabled: Boolean = true,
    val equalizerPreset: String = EqPreset.LOUDNESS.name,
    val equalizerBands: List<Int> = EqPreset.LOUDNESS.gains,
    /** Mild bass lift by default (0-1000), audible but not muddy. */
    val bassBoost: Int = 300,
    /** 8D audio. Off by default: it is a deliberate choice, not forced on anyone. */
    val spatialEnabled: Boolean = false,
    val spatialIntensity: Int = 70,
    val spatialOrbitSeconds: Int = 12,
    val monoDownmix: Boolean = false,
    val volumeBoost: Int = 0,
    /** Tint the app with the playing cover's colour. */
    val dynamicAccent: Boolean = true,
    /** Even out loudness between tracks. */
    val normalizeVolume: Boolean = false,
    /** Jump over long silent stretches (intros, outros, gaps). */
    val skipSilence: Boolean = false,
)

/** Stream bitrates offered by the API. */
enum class AudioQuality(val key: String, val label: String) {
    LOW("96kbps", "Low · 96 kbps"),
    MEDIUM("160kbps", "Medium · 160 kbps"),
    HIGH("320kbps", "High · 320 kbps");

    companion object {
        fun fromKey(key: String?): AudioQuality = entries.firstOrNull { it.key == key } ?: HIGH
    }
}

/** Five-band presets matching Android's built-in equalizer layout. */
enum class EqPreset(val label: String, val gains: List<Int>) {
    FLAT("Flat", listOf(0, 0, 0, 0, 0)),
    ACOUSTIC("Acoustic", listOf(300, 200, 0, 150, 250)),
    BASS_BOOST("Bass boost", listOf(600, 400, 100, 0, 0)),
    CLUB("Club", listOf(300, 150, 0, 150, 300)),
    DANCE("Dance", listOf(500, 250, 0, 250, 500)),
    TREBLE("Treble", listOf(0, 100, 200, 400, 600)),
    VOCAL("Vocal", listOf(200, 150, 100, 250, 400)),
    LOUDNESS("Loudness", listOf(600, 200, 0, -100, -200));

    companion object {
        fun byName(name: String?): EqPreset? = entries.firstOrNull { it.name == name }
    }
}
