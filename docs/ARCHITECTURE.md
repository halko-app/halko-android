# How Halko fits together

Halko is a media player for Android TV, Google TV and Android phones, written in Kotlin with Jetpack Compose and
Media3. It plays what its user adds: Plex, Silo, Jellyfin and Emby servers, and Xtream Codes or M3U playlists with
XMLTV guides. It supports Android 9 and later.

## Modules

| Module | Holds |
|---|---|
| `:core:model` | Types shared by everything: titles, channels, programmes, profiles |
| `:core:provider-api` | The contract each integration implements |
| `:provider:plex`, `:provider:silo` | Plex and Silo servers |
| `:provider:jellyfin` | Jellyfin and Emby servers, told apart by `JfFlavour` |
| `:provider:iptv` | Xtream Codes, M3U, XMLTV and catch-up |
| `:sync:mdblist`, `:sync:trakt`, `:sync:simkl` | Watch history, watchlists, lists and scrobbling |
| `:discover` | TMDB, and Overseerr / Jellyseerr requests |
| `:app` | The interface, the player, storage and everything that combines the sources |

## The provider contract

| Interface | What it is |
|---|---|
| `ProviderFactory` | Describes how to set a source up and creates it from a saved `SourceConfig` |
| `MediaSource` | A media server: libraries, browsing, details, playback, watched state |
| `IptvSource` | A playlist: channels, guide, live and catch-up addresses |
| `SyncService` | A watch tracking service: pull, push, scrobble |
| `HostContext` | What the app offers a provider, such as the device name and storing renewed secrets |

Most of `MediaSource` has a default that does nothing, so a server implements only what it supports. A
`ProviderException` carries a message written for the user.

Every integration is built in. There is no plugin loader: a new one is a module, registered by hand in
`AppContainer` (`HalkoApplication.kt`). There is no dependency-injection framework.

## Inside the app

Paths are under `app/src/main/kotlin/`, in the app's package.

| Area | Where |
|---|---|
| Wiring and start-up | `HalkoApplication.kt` |
| Saved sources and the ones active for a profile | `data/SourceManager.kt`, `data/SourceStore.kt`, `data/SourceRegistry.kt` |
| Home rows combined from every source | `data/HomeAggregator.kt` |
| The local copy of server libraries | `data/catalog/` |
| Side menu sections: where each library goes | `data/sections/` |
| Playlists and guide | `data/iptv/` |
| Watch history, and sync with tracking services | `data/history/`, `data/sync/` |
| Player | `player/` |
| Television and phone interfaces | `ui/tv/`, `ui/mobile/`, with shared parts in the other `ui/` folders |
| Launcher integration: Watch Next, search results, artwork | `tv/` |
| Setting up from a browser | `data/webui/`, with its pages in `app/src/main/assets/webui/` |
| In-app updates from releases | `data/update/` |
| Licences and credits shown in the app | `ui/about/Notices.kt` |

The television and phone interfaces are separate shells over shared view models.

## Storage

- SQLite through `SQLiteOpenHelper`: the library copy (`catalog.db`), playlists and guide (`iptv.db`) and watch
  history (`history.db`). Room isn't used.
- DataStore for settings.
- Saved sources, which hold server tokens and passwords, and the keys for tracking services are encrypted with an
  AES-GCM key kept in the Android Keystore (`data/CryptoBox.kt`).

## Profiles

A profile has its own servers, tracking accounts and favourites, with an optional PIN. Playlists are shared by the
household. A server can act as a different user for each profile, such as a Plex Home user or a Silo household
profile.

## Playback

Media3 ExoPlayer, with FFmpeg audio decoders. A server stream can start part-way into a file, so the screen talks
to `player/TimelinePlayer.kt`, which keeps positions on the title's own timeline. Use its `exoPlayer()` only for
details specific to ExoPlayer.

## Safety

- Server image addresses can carry credentials, so the launcher is given Halko's own addresses and Halko fetches
  the picture (`tv/ArtworkProvider.kt`).
- Setting up from a browser is off until it is turned on. It asks for a pairing code, never sends saved secrets
  back, and isn't encrypted yet, so it belongs on a trusted network only. The defences are listed at the top of
  `data/webui/WebUiServer.kt`.
- A downloaded update is checked against its SHA-256 checksum before Android is asked to install it.

## Work in the background

A periodic `JobScheduler` job keeps playlists, the guide and tracking sync up to date while the app is closed
(`data/background/`).

## Building

See the README. `scripts/ci.sh` runs what CI runs.
