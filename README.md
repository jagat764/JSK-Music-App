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
| **Instant home** | The home feed is cached in memory and on disk, so returning from a song or album paints immediately instead of refetching; pull down to refresh |
| **Discovery** | Trending shelf, curated mood shelves (Bollywood, Lo-Fi, Punjabi, Indie, 90s, Tamil…), popular albums, artists for you, playlists, "jump back in" recents |
| **Search** | Debounced global search across songs, artists, albums and playlists, with browse chips |
| **Artist pages** | Photo, follower count, verified badge, bio, popular tracks, discography |
| **Album pages** | Full track list, total runtime, play + shuffle |
| **Library (on-device)** | Liked songs, recently played, user-created playlists (create / add / remove) — stored in a local JSON file, no server |
| **Offline** | Songs are cached to disk as you play them; animated download button in every ⋮ menu and on every album/playlist row (ring while fetching, pop-in check when done); cache size limit + one-tap clear; Offline tab in Library |
| **Equalizer** | Real 5-band Android equalizer with 8 presets, bass boost and per-band sliders (Settings) |
| **Autoplay radio** | Endless playback: similar songs are queued automatically when the queue runs out, plus a manual "Start song radio" per track |
| **Speed & sharing** | 0.5x–2x playback speed, share a real song link (not just text) |
| **Track info sheet** | Long-press any song for artwork, credits, language, year, duration, offline state and every action in one place |
| **Player screen** | Full-screen artwork, scrubbing, share, queue sheet, sleep timer |
| **Design** | Dark neon theme, animated playing bars on the active track and mini-player, press-spring buttons and artwork, gradient heroes, cross-fading screen transitions, mini-player docked above the bottom bar, edge-to-edge |
| **Settings** | Streaming quality (96/160/320 kbps), autoplay, equalizer, cache limits, honest "there is no premium tier" about section |

## Text quality

The upstream catalogue stores some titles HTML-escaped — occasionally twice, e.g.
`Shararat (From &amp;quot;Dhurandhar&amp;quot;)`. Every title, artist, album name and bio is passed
through `TextSanitizer`, which repeatedly decodes named and numeric entities, normalises
`(From "…")` to typographic quotes and collapses whitespace. `TextSanitizerTest` covers the real
cases, so a regression fails CI before it reaches a device.

## If something goes wrong

The app records uncaught crashes on the device itself — no analytics, nothing is sent anywhere.
The next launch offers the exact stack trace with **Copy** and **Share**, and Settings keeps it under
"Last crash report" until you clear it (there is also "Copy device diagnostics": app version, Android
version, device model, ABI, API base and cache size). Pasting that into a bug report is enough to fix
the issue properly, which is a lot better than "it crashed".

## Screens

| Home | Search | Now playing |
| --- | --- | --- |
| Greeting, quick tiles, language picks (Hindi/Punjabi/Tamil/…), trending, category grid and mood carousels | Debounced global search with language filters, result counts, recent searches and an inline player | Full-bleed artwork, scrubber, speed, shuffle/repeat, like, radio, queue sheet, sleep timer, share |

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

## Build and install

Source and CI live in [jagat764/JSK-Music-App](https://github.com/jagat764/JSK-Music-App).

**Install without building:** GitHub → **Actions** → the latest green **Build APK** run →
artifact **`jsk-music-release-apk`** (~2.3 MB). A debug build is published alongside it as
`jsk-music-debug-apk`.

**Build locally:**
```bash
git clone https://github.com/jagat764/JSK-Music-App.git
cd JSK-Music-App
./gradlew :app:assembleRelease      # or :app:assembleDebug
./gradlew :app:testDebugUnitTest    # 17 unit tests
```
Requires JDK 17 and the Android SDK (compileSdk 35). The API base URL can be overridden with
`-PjskApiBase=https://your-host`.

## Project layout

| Path | Contents |
| --- | --- |
| `app/src/main/java/app/jskmusic/data/` | API client, DTOs and mappers, `TextSanitizer`, on-device library, settings, offline cache, downloader, crash log |
| `app/src/main/java/app/jskmusic/playback/` | Media3 `MediaSessionService`, `PlayerController`, equalizer |
| `app/src/main/java/app/jskmusic/ui/` | Compose root, navigation, screens and reusable components |
| `app/src/test/` | JVM unit tests for text cleaning and stream-URL selection |
| `.github/workflows/android.yml` | Builds debug + minified release APKs and runs the unit tests on every push |
