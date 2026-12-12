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
| `:discover` | TMDB (and a viewer's TMDB account), and Overseerr / Jellyseerr requests |
| `:app` | The interface, the player, storage and everything that combines the sources |

## The provider contract

| Interface | What it is |
|---|---|
| `ProviderFactory` | Describes how to set a source up and creates it from a saved `SourceConfig` |
| `MediaSource` | A media server: libraries, browsing, details, playback, watched state |
| `IptvSource` | A playlist: channels, guide, live and catch-up addresses, and the account's state where it gives one (its end date, a trial, its stream limit) |
| `SyncService` | A watch tracking service: pull, push, scrobble |
| `HostContext` | What the app offers a provider, such as the device name, storing renewed secrets and finding a title in the library copy |

Most of `MediaSource` has a default that does nothing, so a server implements only what it supports. A
`ProviderException` carries a message written for the user.

A server's second address (`ProviderFactory.secondAddress`, for Jellyfin, Emby and Silo; Plex lists its own) is used while
the first can't be reached. Providers always use the first: `data/SecondAddresses.kt`, on the shared HTTP client, moves
the request, once the same server has answered there without its sign-in (`isAt`). Whatever fetches without that client,
such as the player, asks `AppContainer.addressInUse` for the address.

A server that keeps an inbox for the profile (Silo) gives its newest notices through `MediaSource.notices` and takes
reads back through `markNoticesRead`. Each notice is put in Halko's own words; a kind Halko doesn't show is left out.

Syncing watch history means finding a tracked title on each server (`MediaSource.findLocal`). Plex, Jellyfin, Emby
and Silo find films and shows in Halko's library copy through `HostContext.findInCatalog`; a title that hasn't been
copied yet is left until it has.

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
| Each profile's own watchlist: its rules, release dates, titles coming out or reaching a server (matched through the catalogue's id index) and watched titles leaving | `data/watchlist/` |
| Each profile's notifications: its servers' inboxes kept on the device, reads sent back to the server, and what is new since the list was last opened | `data/notices/` |
| Player | `player/` |
| Television and phone interfaces | `ui/tv/`, `ui/mobile/`, with shared parts in the other `ui/` folders |
| Launcher integration: Watch Next, search results, artwork | `tv/` |
| Setting up from a browser | `data/webui/`, with its pages in `app/src/main/assets/webui/` |
| In-app updates: asks halko.tv's release list and GitHub's releases every time, takes the newer offer, and installs only a file that is Halko, the version offered and signed by the installed app's own key (`UpdateSources`) | `data/update/` |
| Licences and credits shown in the app | `ui/about/Notices.kt` |
| Settings and their storage | `data/settings/`, with the screens in `ui/settings/` |
| Colour themes and shared interface parts | `ui/theme/` |
| Discover, streaming services (the Services page), search and online lists | `data/discover/`, `data/search/`, `data/lists/`, with the view models in `ui/discover/` |
| "Watch on" a streaming service: where the viewer's services carry a title, and opening their apps | `data/discover/WatchOn.kt`, `data/discover/ServiceApps.kt`; offers from TMDB in `:discover` (`WatchOffers.kt`) |
| Smart lists (rules that build a list from the library copy) | `data/smart/` |
| Finding the next or a given episode | `data/series/` |
| Crash report and the start-up guard | `data/diagnostics/` |

The television and phone interfaces are separate shells over shared view models.

## Storage

- SQLite through `SQLiteOpenHelper`: the library copy (`catalog.db`), playlists and guide (`iptv.db`) and watch
  history (`history.db`). Room isn't used.
- The library copy numbers each merged title in the database (`gid`; copies sharing an IMDb, TMDB or TVDB id, directly
  or through another copy), once after each round of library reads (`CatalogGroups`). Passes over the whole library read
  it in pages ordered by a key, never in one long query, so memory doesn't grow with library size. A library screen
  asks for its titles in order as keys only (`LibraryQuery`: filters and sorts in SQL, read once as one joined value),
  then reads the titles on screen a page at a time; facets, genre tiles and the built rows are one pass each. Its SQL goes through
  `CatalogSql`, so unit tests run the same queries on a desktop SQLite driver; the app targets the SQLite in Android 9.
- Each library read records which of the server's users it was read as (`MediaSource.reader`, set by Plex for its
  Home users, and for the account that signed in as a short one-way hash of its token). A library read as another
  user than the one the server is used as now isn't shown until it is read again; its screen pages from the server
  meanwhile.
- DataStore for settings, and for each profile's watchlist and notifications (one value per profile; the
  notifications keep each server's newest 100, none older than 90 days).
- Saved sources (server sign-in tokens, and a playlist's password where its addresses need one), the keys for tracking
  services and each profile's Seerr sign-ins are encrypted with an AES-GCM key kept in the Android Keystore
  (`data/CryptoBox.kt`). No media server password is kept.

## Profiles

A profile has its own servers, tracking accounts and favourites, with an optional PIN. Playlists are shared by the
household. A server can act as a different user for each profile, such as a Plex Home user or a Silo household
profile.

## Playback

Media3 ExoPlayer, with FFmpeg audio decoders and libass for ASS / SSA subtitles (`player/StyledSubtitles.kt`). A server stream can start part-way into a file, so the screen talks
to `player/TimelinePlayer.kt`, which keeps positions on the title's own timeline. Use its `exoPlayer()` only for
details specific to ExoPlayer.

## Safety

- Server image addresses can carry credentials, so the launcher is given Halko's own addresses and Halko fetches
  the picture (`tv/ArtworkProvider.kt`).
- Setting up from a browser is off until it is turned on. It asks for a pairing code, never sends saved secrets
  back, and isn't encrypted yet, so it belongs on a trusted network only. The defences are listed at the top of
  `data/webui/WebUiServer.kt`. The TV's QR code (`ui/common/QrEncoder.kt`, written for the app, no library) carries
  the address with the pairing code after `#pair=`: a browser never sends that part, and the page sends the code
  once through the same pairing call as a typed one, after taking it out of the address bar.
- A downloaded update is checked against the SHA-256 checksum published beside it (every release has one) before Android
  is asked to install it. The file must be Halko itself, and the install is limited to Halko's own package. Android also
  checks that the new version is signed by the same key as the installed one.
- A very large library can be more than a TV's memory. Libraries are read a page at a time, and the library copy is
  searched with indexed queries rather than loaded whole. If Halko closes twice in a row while it loads, or runs out of
  memory, the next start is "light": the Home rows built from the library copy are off, and a notice offers to try again
  (`data/diagnostics/StartGuard.kt`). After four unfinished starts, reading the libraries is paused until the viewer
  tries again or rebuilds the copy. The last crash is kept on the device only, with addresses and keys removed, and is
  shown in Settings > About.

## Streaming services on titles

"Watch on <service>" offers the viewer's own streaming services on titles, always after their servers. It is off until
the viewer chooses their services in Manage services (or adds or removes one on its page); the services shown by
default before that are never offered.

- **What leaves the device:** with a TMDB key set and services chosen, one request to TMDB per opened library title
  page, and per hold-OK menu on a film, show or Discover poster, with the title's TMDB id and the key. The reply holds
  every country, so TMDB doesn't learn which services or country were chosen. Replies are kept in memory for 12 hours
  (never near TMDB's six-month limit). A Discover title page reuses the details it already asked for.
- **What stays on the device:** the chosen services, their order and the installed-app check. The manifest's
  `<queries>` names only the service apps in `data/discover/ServiceApps.kt` (never every app), so Android shows Halko
  whether those are installed; nothing is sent.
- **Opening a service** hands its app the launch (at its home, not at the title); on a phone, TMDB's where-to-watch page
  can open in the browser. On a TV, a service's app is opened only once its row in `ServiceApps.kt` is marked checked on
  a real box; until then the TV shows it as information only.
- The data is JustWatch's, through TMDB: the credit shows wherever offers do (`Notices.JUSTWATCH_SHORT`).

## Work in the background

A periodic `JobScheduler` job keeps playlists, the guide and tracking sync up to date while the app is closed
(`data/background/`).

## Building

See the README. `scripts/ci.sh` runs what CI runs.
