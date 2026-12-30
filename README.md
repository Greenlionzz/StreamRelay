# StreamRelay

A standalone Android audiobook & podcast player built around a **Torrent-to-Telegram streaming pipeline**. Add a magnet link or `.torrent` file, download it sequentially with `libtorrent4j`, automatically stream completed chunks to your private Telegram channel once the buffering threshold is reached, and listen directly from Telegram with Media3 ExoPlayer.

> **Package:** `com.streamrelay.torrent`  
> **Current Version:** `2.11.0` (`versionCode = 34`)  
> **Min SDK:** Android 8.0 (`minSdk = 26`) · **Target SDK:** `37`

---

## Screenshots

### Discover
![Discover Screen](docs/screenshots/discover.jpg)

### Library
![Library Screen](docs/screenshots/library.jpg)

### Player
![Now Playing Screen](docs/screenshots/player.jpg)

### RSS Feeds
![RSS Feeds Screen](docs/screenshots/rss.jpg)

### Transfers (Direct P2P & Seedr Cloud)
![Transfers Screen](docs/screenshots/transfers.jpg)

---

## Features

### Torrent-to-Telegram Streaming Pipeline
- **Sequential P2P downloads (default)** via `libtorrent4j` with DHT, LSD, UPnP/NAT-PMP, fast-resume state persistence, and automatic stall/zero-peer re-announce recovery.
- **Optional Seedr Cloud engine (≤ 2 GB free tier):** Route slow or low-seeder torrents through [Seedr.cc](https://www.seedr.cc) when adding a transfer, or switch an existing task from Direct P2P to Seedr mid-flight. Enforces Seedr's 2 GB free-account cap, streams fetched audio sequentially to Telegram once the 5% buffer threshold is reached, and auto-deletes the Seedr folder after upload (enabled by default).
- **Early streaming upload:** Begins slicing and uploading fixed-size chunks (default `50 MB`, clamped to Telegram's per-file limit) once contiguous bytes reach `min(threshold% × fileSize, chunkSize)` (default `5%`, configurable).
- **Resumable transfers:** Completed chunk indices (`fileIndex:chunkIndex`) are persisted in Room. Paused or failed tasks show a one-tap **Resume / Retry** button without re-uploading finished chunks.
- **Automatic cleanup:** Temporary `.part` chunks are deleted immediately after upload, and the full local torrent directory is wiped once all chunks finish uploading.
- **Foreground service** (`dataSync`) with `PARTIAL_WAKE_LOCK`, `WifiLock`, and dual-progress notifications (Torrent Download + Telegram Upload) with Pause / Resume / Cancel controls.
- **Manual add & metadata enrichment:** Paste a magnet link or pick a `.torrent` file (also handles `magnet:` and `.torrent` intents) with automatic title parsing and cover lookup.

### Audiobook & Podcast Player
- **Direct Telegram streaming** via a custom Media3 `DataSource` (`TelegramChunkDataSource`) with automatic TDLib cache invalidation/retry on newly uploaded files — no need to download the whole book locally or restart the app after uploading.
- **Podcast streaming** directly over HTTP/HTTPS via `DefaultDataSource` fallback inside the same player (`All | Torrents | Podcasts` filter, `Newest | Oldest | Unfinished` sort, duration/progress bars, played toggle).
- **Audiobook controls:** Variable speed, smart rewind after pauses, skip silence, volume boost (`LoudnessEnhancer`), configurable skip-back/forward intervals, and floating mini player with smooth slide-to-expand / slide-down-to-collapse full-screen player.
- **Sleep timer:** Fixed duration, **End of Chapter**, **End of Next Chapter**, scheduled overnight **Auto Sleep**, and automatic post-sleep rewind.
- **Chapters & rich metadata:** Audible/Audnexus metadata & chapter lookup, manual chapter editor, and multi-provider metadata editor.
- **Listen history recovery log:** Automatically logs play, pause, seek, chapter-change, sleep-pause, sync, and finish events for one-tap jump-back.
- **Android Auto:** `MediaLibraryService` browse & search tree (`automotive_app_desc.xml`).

### Discover, Library, RSS & Sync
- **Discover:** Trending & genre audiobook browsing, inline search, and torrent source lookup (`audiobookbay` and `extto`) with direct transfer confirmation.
- **Library:** Shelves (`In progress`, `Channel`, `Want to listen`, `Finished`, `Bookmarks`) plus `Series`, `Collections`, `Authors`, `Narrators`, and `Genres` views.
- **Up Next queue & auto-play:** Manual queue management with **Auto-play next book in series** enabled by default.
- **Listening stats & goals:** Daily, weekly, monthly, and yearly listening totals, streaks, 14-day bar chart, top authors/genres, and configurable daily/yearly goals.
- **RSS & podcast feeds:** Add torrent audiobook or podcast RSS/Atom feeds with pagination (`Load more`), `<itunes:duration>` parsing, poster extraction, and direct streaming or transfer.
- **Cross-device sync (GitHub Gist v2):** Syncs Continue Listening progress, playback speed, covers/metadata, chapters, bookmarks, and daily listening stats using a private GitHub Gist (`gist` scope PAT). Automatically discovers an existing `streamrelay-progress.json` Gist and syncs on foreground resume.
- **Backup & restore:** Local JSON export/import via Android SAF (excludes Telegram credentials and GitHub tokens).

---

## Architecture

Single-module Android app organized with clean separation between engines, data, and UI:

```text
app/src/main/java/com/streamrelay/torrent/
├── StreamRelayApp.kt
├── di/AppModule.kt                  # Koin dependency graph
├── data/local/                      # Room v6 DB, entities, DAOs, migrations, DataStore prefs
├── core/
│   ├── torrent/                     # Pure contracts, ContiguousByteTracker, LibTorrentEngine
│   ├── seedr/                       # SeedrClient, SeedrEngine (≤2 GB), RoutingTorrentEngine
│   ├── telegram/                    # TelegramClient boundary & TdLibTelegramClient
│   ├── pipeline/                    # TorrentUploadCoordinator & ChunkManifestCodec
│   ├── player/                      # MediaLibraryService, PlayerController, chapters, sleep timer
│   ├── discover/                    # iTunes/Discover repo, BookCoverLookup, AudnexusClient
│   ├── sources/                     # AudiobookBay & Extto source scrapers
│   ├── rss/                         # RSS/Atom/podcast parser & repository
│   ├── sync/                        # GitHub Gist v2 progress, metadata & stats sync
│   ├── library/                     # Series, author, narrator & genre organizer
│   ├── stats/                       # Listening stats & streak calculator
│   ├── backup/                      # Credential-free JSON backup/restore
│   ├── service/                     # Foreground TorrentPipelineService
│   └── logging/                     # Debug crash/event logger (stripped in release builds)
└── ui/                              # Jetpack Compose flat obsidian + champagne gold UI
    ├── AppNavigation.kt             # 4-tab shell (Discover, Library, RSS, Transfers) + mini/full player
    ├── discover/
    ├── library/                     # LibraryScreen, LibraryViewModel, AbsSheets
    ├── rss/
    └── theme/
```

---

## Tech Stack

| Component | Version |
| :--- | :--- |
| Kotlin / AGP / KSP | `2.5.0` / `9.5.3` / `2.3.16` |
| Jetpack Compose BOM / Material 3 | `2026.12.00` / `1.5.0` |
| Media3 (ExoPlayer / Session / DataSource) | `1.11.2` |
| Room / DataStore Preferences | `2.8.5` / `1.3.0` |
| Koin BOM | `4.2.2` |
| libtorrent4j (`arm`, `arm64`, `x86_64`) | `2.1.0-39` |
| TDLib (`com.github.tdlibx:td`) | `1.8.56` |
| Coil 3 / Jsoup / kotlinx.serialization | `3.7.0` / `1.21.2` / `1.13.0` |

---

## Setup & Usage

1. Obtain Telegram API credentials (`api_id` and `api_hash`) from [my.telegram.org](https://my.telegram.org).
2. Sign in with your phone number in StreamRelay and select or create a **private** Telegram channel for storage.
3. Configure default upload threshold (default `5%`), chunk size (default `50 MB`), source URLs, auto-sleep timer, and listening goals in **Settings**.
4. *(Optional)* Connect your **Seedr.cc** account in **Settings → Seedr Cloud** (your password is exchanged once for an OAuth token and never stored) to accelerate slow torrents under 2 GB.
5. *(Optional)* Add a GitHub Personal Access Token with the `gist` scope in **Settings** to enable cross-device sync.

---

## Building & Testing

**Prerequisites:** JDK 21 and Android SDK (`platforms;android-37.2`, `build-tools;37.0.0`).

Run unit tests and compile the release target sequentially (avoids a parallel KSP race on Room schema export):

```bash
./gradlew --no-configuration-cache :app:testDebugUnitTest
./gradlew --no-configuration-cache :app:compileReleaseKotlin
```

Build a debug APK locally:

```bash
./gradlew --no-configuration-cache :app:assembleDebug
```

### Signed Release Builds (GitHub Actions)

The workflow at `.github/workflows/release.yml` runs unit tests, builds R8-minified release APKs, verifies signing, uploads artifacts + R8 mapping, and publishes a GitHub Release. It triggers on `workflow_dispatch` (with `create_release` input) or `v*` tag pushes.

Configure these repository secrets for persistent signing across updates (if omitted, the workflow falls back to a generated keystore):

- `RELEASE_KEYSTORE_BASE64`
- `RELEASE_KEYSTORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`
