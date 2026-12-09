# JSK Music 🎵

A free, no-login, full-featured music app for Android — built with **Kotlin + Jetpack Compose + Media3**.
Streams the JioSaavn catalogue through the [saavn API](https://saavnx.vercel.app/docs). No accounts, no
subscriptions, no paywalls: every feature is available to everyone.

<p align="center">
  <img src="assets/branding/app_icon.png" width="120" alt="JSK Music icon"/>
</p>

---

## What it does

| Area | Features |
| --- | --- |
| **Playback** | Play/pause, next/previous, seek, shuffle, repeat (off → all → one), sleep timer, up-next queue |
| **Background** | Media3 `MediaSessionService` → notification, lock-screen controls, Bluetooth/headset buttons, Android Auto, audio focus, becoming-noisy handling |
| **Queue survives** | The queue, position and shuffle state are written to disk, so being killed in the background no longer loses what you were playing. Restores **paused** — never auto-starts — and old signed stream URLs are re-resolved instead of replayed |
| **Launcher shortcuts** | Long-press the icon for Search, Library and Studio; also works through `jskmusic://` links |
| **Instant home** | The home feed is cached in memory and on disk, so returning from a song or album paints immediately instead of refetching; pull down to refresh |
| **Discovery** | Trending shelf, curated mood shelves (Bollywood, Lo-Fi, Punjabi, Indie, 90s, Tamil…), popular albums, artists for you, playlists, "jump back in" recents |
| **Search** | Debounced global search across songs, artists, albums and playlists, with browse chips |
| **Artist pages** | Photo, follower count, verified badge, bio, popular tracks, discography |
| **Album pages** | Full track list, total runtime, play + shuffle |
| **Library (on-device)** | Liked songs, recently played, user-created playlists (create / add / remove) — stored in a local JSON file, no server |
| **Offline** | Songs are cached to disk as you play them; animated download button in every ⋮ menu and on every album/playlist row (ring while fetching, pop-in check when done); cache size limit + one-tap clear; Offline tab in Library |
| **8D audio** | A real spatialiser in the audio pipeline with four cues: Haas delay, equal-power per-ear gain, **head-shadow filtering** (the far ear loses treble, as a real head would) and **early reflections** at 4–13 ms for a sense of walls. 1–16 depth plus orbit speed, toggle from the player, any song's ⋮ menu, or the Studio |
| **Studio** | One screen for live sound shaping — 8D, five-band equaliser with presets, bass, mono downmix for single-earbud listening, and output gain with soft limiting |
| **Sound extras** | **Skip silence** (jumps long silent stretches), **even-out volume** (fixed, honest trimming rather than a fake loudness meter), and **artwork theming** — the app's accent is derived from the playing cover, with a legibility lift so it never disappears into the black background. A grey cover leaves the theme alone instead of painting the app mud |
| **Lyrics** | Synced lyrics from LRCLIB with a live highlight that follows the track — the player reports its position continuously, so lines advance while the song plays rather than only when you pause or seek. The active line sits above centre so upcoming lines are visible, distant lines fade and scale back, tapping a line seeks there, and dragging pauses the auto-follow until the song moves on |
| **Indian music only** | One catalogue (JioSaavn) filtered to Indian material — Hindi, Punjabi, Tamil, Telugu, Bhojpuri, Kannada, Malayalam and more. Foreign tracks are dropped at the data layer, so no screen or autoplay path can leak one in |
| **Fast, bounded search** | A single request with a hard 8-second ceiling, so the spinner can never hang indefinitely |
| **Lyrics** | Time-synced lyrics from [LRCLIB](https://lrclib.net) in the player: the current line highlights and follows the song, or the text is plain and scrollable when the database has no timings |
| **Equalizer** | Real 5-band Android equalizer with 8 presets, bass boost and per-band sliders (Settings) |
| **Autoplay radio** | Endless playback: similar songs are queued automatically when the queue runs out, plus a manual "Start song radio" per track |
| **Speed & sharing** | 0.5x–2x playback speed, share a real song link (not just text) |
| **Track info sheet** | Long-press any song for artwork, credits, language, year, duration, offline state and every action in one place |
| **Player screen** | Full-screen artwork, scrubbing, share, queue sheet, sleep timer |
| **Design** | Dark neon theme, animated playing bars on the active track and mini-player, press-spring buttons and artwork, gradient heroes, cross-fading screen transitions, mini-player docked above the bottom bar, edge-to-edge |
| **Settings** | Streaming quality (96/160/320 kbps), autoplay, equalizer, cache limits, honest "there is no premium tier" about section |

## Music sources

| Source | Catalogue | Access |
| --- | --- | --- |
| JioSaavn (via [saavnx](https://saavnx.vercel.app/docs)) | Indian music: Bollywood, Punjabi, Tamil, Telugu, Bhojpuri and more | Public GET endpoints, no account |
| [LRCLIB](https://lrclib.net) | Lyrics (plain and time-synced) | Open `/api/search` and `/api/get`, no key, no login |

Track ids are namespaced (`audius:<id>`) so the two catalogues can never collide in your library,
downloads or queue. If one source is unreachable the rest of the app keeps working — Audius
results still appear in search when JioSaavn fails, and vice versa.

### Checking the sources

**Settings → Music sources → Check API connections** runs a real request against
the catalogue and LRCLIB and reports what each one actually said: reachable with a count, rejected, moved, rate limited, DNS failure, timeout
or TLS interception. If a catalogue looks empty, that check names the cause
instead of leaving it to guesswork.

### Why categories keep going

The upstream song search only ever returns about 30 results per query, which is
why a category used to stop at roughly 30 songs. Each category now walks a pool of
different queries instead of re-requesting the same one, pulls two of them per
page, and falls back to the album catalogue when the search pool runs dry. The
list keeps growing as you scroll instead of repeating the same opening page.

## 8D audio: how it works

8D is a psychoacoustic effect, not a file format. The `SpatialAudioProcessor` sits inside
ExoPlayer's audio sink (through `DefaultRenderersFactory.buildAudioSink`) and works on the decoded
PCM stream:

1. **Haas delay** — the trailing ear receives the signal a few milliseconds late. The brain
   localises on this delay far more strongly than on volume.
2. **Equal-power panning** — the leading ear is boosted and the trailing one reduced, with a floor
   so a hard pan never mutes a channel (that would sound like a dead earbud).
3. **A slow LFO** sweeps the image around the listener, and the effect is crossfaded in and out so
   toggling it never clicks.

It is bypassed entirely when off: `isActive()` returns false and the pipeline skips it, so there is
no CPU cost and no change to the audio.

## Text quality

The upstream catalogue stores some titles HTML-escaped — occasionally twice, e.g.
`Shararat (From &amp;quot;Dhurandhar&amp;quot;)`. Every title, artist, album name and bio is passed
through `TextSanitizer`, which repeatedly decodes named and numeric entities, normalises
`(From "…")` to typographic quotes and collapses whitespace. `TextSanitizerTest` covers the real
cases, so a regression fails CI before it reaches a device.

## Screens

| Home | Search | Now playing |
| --- | --- | --- |
| Greeting, quick tiles (Studio / Audius / Archive), language picks (Hindi/Punjabi/Tamil/…), trending, category grid and mood carousels | Debounced global search with language filters, result counts, recent searches and an inline player | Full-bleed artwork, scrubber, speed, shuffle/repeat, like, radio, queue sheet, sleep timer, share, lyrics |

| Library | Settings | Album |
| --- | --- | --- |
| Liked, playlists, recents and offline songs — all on-device | Quality, equalizer with presets, autoplay, cache size and clear | Track list with artist chips, play/shuffle, save whole album to a playlist |

> Screenshots are generated from the running app; drop them in `assets/screenshots/` to show them here.

## Build & install

### Option A — GitHub Actions (no local setup)

Every push builds a debug APK:

1. Open the **Actions** tab → **Build APK** → latest run.
2. Download the `jsk-music-debug-apk` artifact.
3. On your phone, allow "install unknown apps" for your browser/file manager and open the `.apk`.

### Option B — Android Studio

1. Open this folder in **Android Studio (Ladybug or newer)** — it will download Gradle & the SDK.
2. Let it sync, then press **Run ▶** with your phone connected (USB debugging on).

### Option C — command line

```bash
# requires JDK 17 and Android SDK 35
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :app:assembleDebug
# APK → app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release builds are minified *and* signed with the debug key so they install out of the box:

```bash
./gradlew :app:assembleRelease
```

> **Before publishing to Play Store:** replace the debug signing config in `app/build.gradle.kts`
> with your own keystore and change `applicationId` from `app.jskmusic` if you like.

## Configuration

The API base URL is a build config field, so you can point the app at your own deployment of the
API wrapper without touching source:

```bash
./gradlew :app:assembleDebug -PjskApiBase=https://your-api.example.com
```

Or edit the default in `app/build.gradle.kts`:

```kotlin
val apiBase = (project.findProperty("jskApiBase") as String?) ?: "https://saavnx.vercel.app"
```

## Architecture

```
app/src/main/java/app/jskmusic/
├── JskApp.kt                  # Application + manual DI container
├── MainActivity.kt            # single-activity host, permission prompt, player bootstrap
├── data/
│   ├── SettingsStore.kt       # SharedPreferences-backed preferences as a StateFlow
│   ├── TrackCache.kt          # on-disk audio cache with size trimming
│   ├── AudioDownloader.kt     # OkHttp downloader that fills TrackCache
│   ├── SearchHistory.kt       # recent search terms
│   ├── ApiModels.kt           # DTOs mirroring the REST API (tolerant: nullable + defaults)
│   ├── MusicApi.kt            # OkHttp client, envelope parsing, batched stream-URL resolution
│   ├── ApiMappers.kt          # DTO → app models (handles string/object & number/string quirks)
│   ├── Models.kt              # Track, Album*, Playlist*, Artist*, SearchResults, UserPlaylist
│   └── LibraryStore.kt        # on-device likes / recents / playlists (single JSON file)
├── playback/
│   ├── PlaybackService.kt     # MediaSessionService + ExoPlayer (+ DSP attach)
│   ├── EqualizerController.kt # Android Equalizer/BassBoost on the audio session
│   └── PlayerController.kt    # MediaController wrapper, queue resolution, StateFlow UI state
└── ui/
    ├── JskRoot.kt             # Scaffold, bottom nav, mini-player, NavHost
    ├── Navigation.kt          # routes
    ├── theme/Theme.kt         # colour scheme + typography
    ├── components/            # CoverArt, TrackRow, MediaCard, DetailHeader, menus…
    └── screens/               # Home, Search, Library, Album, Artist, Playlists, NowPlaying
```

**Why URLs are resolved separately:** the search endpoints return metadata only. When you tap a song,
`PlayerController` batches `/api/songs?ids=…` (20 per request) and hands real CDN URLs to the player,
so next/previous never stall on a missing URL. Session-level caching means a song resolves once.

## Tech stack

- Kotlin 2.1 · Jetpack Compose (BOM 2024.12) · Material 3 · Material icons
- Android `Equalizer`/`BassBoost` audio effects for the DSP stack
- AndroidX Media3 1.5 (ExoPlayer + MediaSession) for playback and system integration
- OkHttp + kotlinx.serialization for networking
- Coil for artwork (shared loader with CDN-friendly headers + disk cache)
- Min SDK 24 (Android 7.0) · Target/compile SDK 35

## API

All requests are plain `GET`s against [saavnx.vercel.app](https://saavnx.vercel.app/docs):

```
/api/search?query=…               global search
/api/search/songs|albums|artists|playlists?query=…
/api/songs?ids=a,b,c              full song details incl. download URLs
/api/songs/{id}                   one song
/api/songs/{id}/suggestions       related tracks
/api/albums?id=…                  album + tracks
/api/artists/{id}, /songs, /albums
/api/playlists?id=…               playlist + tracks
```

## Legal / attribution

JSK Music is an **unofficial** client. All music, metadata and artwork belong to **JioSaavn**
(Saavn Media Limited / Jio Platforms) and the respective rights holders. The API wrapper is an
unofficial community project ([reference](https://github.com/sumitkolhe/jiosaavn-api)) and is not
affiliated with or endorsed by JioSaavn. This app is intended for personal, educational use —
redistributing or monetising streamed content may violate the rights holders' terms. Keep the
`credits` object intact if you build on these API responses.

## Roadmap ideas

- Synced lyrics and gapless playback / crossfade
- Home-screen widget and a full Android Auto browse tree
- Optional account sync (Supabase) — off by default, since the app deliberately needs no login

## License

MIT — see [LICENSE](LICENSE).
