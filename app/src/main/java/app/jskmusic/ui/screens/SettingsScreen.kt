package app.jskmusic.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jskmusic.BuildConfig
import app.jskmusic.ui.components.copyToClipboard
import app.jskmusic.data.CrashLog
import app.jskmusic.data.AudioQuality
import app.jskmusic.data.SourceHealth
import app.jskmusic.data.EqPreset
import app.jskmusic.ui.LocalAppContainer
import app.jskmusic.ui.components.BackBar
import app.jskmusic.ui.components.Chip
import app.jskmusic.ui.theme.JskColors

private val bandLabels = listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val settings = container.settings
    val equalizer = container.equalizer
    val cache = container.cache
    val state by settings.state.collectAsStateWithLifecycle()
    val cachedIds by cache.cachedIds.collectAsStateWithLifecycle()
    val downloading by cache.downloading.collectAsStateWithLifecycle()
    val cacheSize by cache.sizeBytes.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var confirmClear by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var health by remember { mutableStateOf<List<SourceHealth.Result>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF17233A), JskColors.Background), endY = 800f)
            ),
        contentPadding = PaddingValues(bottom = 40.dp)
    ) {
        item { BackBar(onBack) }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(
                    "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = JskColors.TextPrimary
                )
                Text(
                    "Everything here is free — that is the whole point.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JskColors.TextSecondary
                )
            }
        }

        // ------------------------------------------------------ audio quality
        item {
            SettingsSection(title = "Streaming quality", icon = Icons.Rounded.HighQuality) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioQuality.entries.forEach { quality ->
                        Chip(
                            label = quality.label.substringBefore(" ·"),
                            selected = state.audioQuality == quality
                        ) { settings.setQuality(quality) }
                    }
                }
                SettingsHint(
                    "Higher bitrate uses more data. Cached songs keep the quality " +
                        "they were downloaded with."
                )
            }
        }

        // ------------------------------------------------------ autoplay
        item {
            SettingsSection(title = "Autoplay", icon = Icons.Rounded.Speed) {
                SettingsToggle(
                    title = "Autoplay radio",
                    subtitle = "Keep the music going with similar songs when the queue runs out",
                    checked = state.autoplayRadio,
                    onCheckedChange = { settings.setAutoplayRadio(it) }
                )
            }
        }

        // ------------------------------------------------------ sound
        item {
            SettingsSection(title = "Sound", icon = Icons.AutoMirrored.Rounded.VolumeUp) {
                SettingsToggle(
                    title = "Skip silence",
                    subtitle = "Jump over long silent stretches in a track",
                    checked = state.skipSilence,
                    onCheckedChange = { settings.setSkipSilence(it) }
                )
                Spacer(Modifier.height(10.dp))
                SettingsToggle(
                    title = "Even out volume",
                    subtitle = "Trims the loudest tracks so quiet ones are not lost. " +
                        "An approximation, not measured loudness",
                    checked = state.normalizeVolume,
                    onCheckedChange = { settings.setNormalizeVolume(it) }
                )
                Spacer(Modifier.height(10.dp))
                SettingsToggle(
                    title = "Colour from artwork",
                    subtitle = "Tint the app with the playing cover's colour",
                    checked = state.dynamicAccent,
                    onCheckedChange = { settings.setDynamicAccent(it) }
                )
            }
        }

        // ------------------------------------------------------ equalizer
        item {
            SettingsSection(title = "Equalizer", icon = Icons.Rounded.GraphicEq) {
                StatRow(
                    "Status",
                    when {
                        !state.equalizerEnabled -> "Off"
                        equalizer.attachedSession > 0 -> "Active · ${equalizer.bandCount} bands"
                        else -> "Waiting for playback"
                    }
                )
                Text(
                    "Audio effects attach to the running audio session, so they take " +
                        "effect once a song is playing.",
                    style = MaterialTheme.typography.labelSmall,
                    color = JskColors.TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                SettingsToggle(
                    title = "Enable equalizer",
                    subtitle = "Tune the sound to your headphones",
                    checked = state.equalizerEnabled,
                    onCheckedChange = {
                        settings.setEqualizerEnabled(it)
                        equalizer.apply(settings.current)
                    }
                )
                if (state.equalizerEnabled) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Presets",
                        style = MaterialTheme.typography.labelLarge,
                        color = JskColors.TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(EqPreset.entries.toList()) { preset ->
                            Chip(
                                label = preset.label,
                                selected = state.equalizerPreset == preset.name
                            ) {
                                settings.setEqualizerPreset(preset)
                                equalizer.apply(settings.current)
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    val bands = state.equalizerBands
                    bands.forEachIndexed { index, gain ->
                        val label = bandLabels.getOrNull(
                            (index * bandLabels.size) / bands.size.coerceAtLeast(1)
                        ) ?: ""
                        BandSlider(
                            label = label,
                            gain = gain,
                            onChange = { newGain ->
                                val updated = bands.toMutableList().apply { this[index] = newGain }
                                settings.setEqualizerBands(updated)
                                equalizer.apply(settings.current)
                            }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Bass boost",
                            style = MaterialTheme.typography.labelLarge,
                            color = JskColors.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${state.bassBoost / 10}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = JskColors.Accent
                        )
                    }
                    Slider(
                        value = state.bassBoost / 1000f,
                        onValueChange = {
                            settings.setBassBoost((it * 1000).toInt())
                            equalizer.apply(settings.current)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = JskColors.Accent,
                            activeTrackColor = JskColors.Accent,
                            inactiveTrackColor = JskColors.SurfaceHighest
                        )
                    )
                }
            }
        }

        // ------------------------------------------------------ offline
        item {
            SettingsSection(title = "Offline & storage", icon = Icons.Rounded.DownloadDone) {
                // Downloads are manual by default: you tap the arrow on a song (or
                // its ⋮ menu) and nothing else is saved behind your back. This
                // switch is the opt-in for the old auto-saving behaviour.
                SettingsToggle(
                    title = "Auto-save songs while playing",
                    subtitle = "Off by default. When off, only songs you download yourself " +
                        "are saved — nothing is stored in the background.",
                    checked = state.offlineCache,
                    onCheckedChange = { settings.setOfflineCache(it) }
                )
                Spacer(Modifier.height(12.dp))
                StatRow(
                    label = "Songs available offline",
                    value = "${cachedIds.size}${if (downloading.isNotEmpty()) " (+${downloading.size} downloading)" else ""}"
                )
                StatRow(label = "Cache size", value = formatBytes(cacheSize))
                Spacer(Modifier.height(8.dp))
                Text(
                    "Keep cache under",
                    style = MaterialTheme.typography.labelLarge,
                    color = JskColors.TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(200, 300, 500, 1000).forEach { mb ->
                        Chip(
                            label = if (mb >= 1000) "1 GB" else "$mb MB",
                            selected = state.cacheLimitMb == mb
                        ) {
                            settings.setCacheLimitMb(mb)
                            cache.trimToLimit()
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = JskColors.Danger,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { confirmClear = !confirmClear }) {
                        Text(
                            if (confirmClear) "Tap again to clear ${formatBytes(cacheSize)}" else "Clear cache",
                            color = JskColors.Danger,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                if (confirmClear) {
                    TextButton(onClick = {
                        cache.clear()
                        confirmClear = false
                    }) {
                        Text("Yes, delete all downloads", color = JskColors.Danger)
                    }
                }
            }
        }

        // ------------------------------------------------------ diagnostics
        if (CrashLog.hasCrash()) {
            item {
                SettingsSection(title = "Last crash report", icon = Icons.Rounded.BugReport) {
                    Text(
                        "Captured on this device. Share it and the bug can be fixed properly.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = JskColors.TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(JskColors.SurfaceHigh)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = CrashLog.read(),
                            color = JskColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { copyToClipboard(context, CrashLog.read(), "JSK Music crash report") }) {
                        Text("Copy", color = JskColors.Accent)
                    }
                    TextButton(onClick = { CrashLog.clear() }) {
                        Text("Clear", color = JskColors.TextSecondary)
                    }
                }
            }
        }

        // ------------------------------------------------------ sources
        item {
            SettingsSection(title = "Music sources", icon = Icons.Rounded.Cloud) {
                Text(
                    "One catalogue and one lyrics service, both free and with no " +
                        "login. If either is slow, run a check — it reports what " +
                        "actually went wrong instead of guessing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JskColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = {
                        if (!checking) {
                            checking = true
                            scope.launch {
                                health = container.health.checkAll()
                                checking = false
                            }
                        }
                    },
                    enabled = !checking
                ) {
                    Text(
                        if (checking) "Checking…" else "Check API connections",
                        color = JskColors.Accent
                    )
                }
                health.forEach { result ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        val colour = when (result.status) {
                            SourceHealth.Result.Status.OK -> Color(0xFF4CD964)
                            SourceHealth.Result.Status.TIMED_OUT -> Color(0xFFFFB020)
                            SourceHealth.Result.Status.FAILED -> Color(0xFFFF5A5A)
                        }
                        Box(
                            Modifier
                                .padding(top = 5.dp, end = 8.dp)
                                .size(8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(colour)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                result.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = JskColors.TextPrimary
                            )
                            Text(
                                result.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = JskColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // ------------------------------------------------------ about
        item {
            SettingsSection(title = "About", icon = Icons.Rounded.LibraryMusic) {
                StatRow("Version", BuildConfig.VERSION_NAME)
                StatRow("Catalogue", "JioSaavn (Indian music)")
                StatRow("Login required", "No")
                StatRow("Premium tier", "There isn't one")
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { copyToClipboard(context, CrashLog.diagnostics(context), "JSK Music diagnostics") }) {
                    Text("Copy device diagnostics", color = JskColors.Accent)
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Language,
                        contentDescription = null,
                        tint = JskColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Unofficial client. Music and artwork belong to JioSaavn and the " +
                            "respective rights holders; for personal use.",
                        style = MaterialTheme.typography.labelSmall,
                        color = JskColors.TextSecondary
                    )
                }
            }
        }

        item {
            Text(
                "Made with Kotlin, Compose and Media3",
                style = MaterialTheme.typography.labelSmall,
                color = JskColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
            )
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(JskColors.Surface)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = JskColors.Accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = JskColors.TextPrimary,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SettingsToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = JskColors.TextPrimary
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = JskColors.TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = JskColors.Accent,
                uncheckedThumbColor = JskColors.TextSecondary,
                uncheckedTrackColor = JskColors.SurfaceHighest
            )
        )
    }
}

@Composable
private fun SettingsHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = JskColors.TextSecondary,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = JskColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
            color = JskColors.TextPrimary
        )
    }
}

@Composable
private fun BandSlider(label: String, gain: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = JskColors.TextSecondary,
            modifier = Modifier.width(52.dp),
            fontSize = 10.sp
        )
        Slider(
            value = gain.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = -1200f..1200f,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = JskColors.Accent,
                activeTrackColor = JskColors.Accent,
                inactiveTrackColor = JskColors.SurfaceHighest
            )
        )
        Text(
            text = "${gain / 100} dB",
            style = MaterialTheme.typography.labelMedium,
            color = JskColors.TextSecondary,
            modifier = Modifier
                .width(44.dp)
                .padding(start = 6.dp),
            fontSize = 10.sp
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
