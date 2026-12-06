# Halko

A media player for Android TV, Google TV and Android phones. It plays what is on your own media servers and in your
own playlists.

Halko is pre-release software: expect rough edges, and changes that may need you to set it up again.

Website and what's planned: https://halko.tv

## What it works with

- **Media servers:** Plex, Silo, Jellyfin and Emby.
- **Live TV:** Xtream Codes accounts and M3U playlists, with XMLTV guides.
- **Watch tracking:** MDBList, Trakt and Simkl.
- **Discovery and requests:** TMDB, and Overseerr or Jellyseerr.

## Install

Needs Android 9 or later. Download `halko-<version>.apk` from the releases page, or the smaller file for your
processor (`arm64-v8a` or `armeabi-v7a`). Each file has a `.sha256` checksum beside it.

## Setting up from a browser

Halko can be set up from a browser on the same network. The connection is not encrypted yet, so only turn this on
for a network you trust.

## Building

Requires JDK 17 or later and the Android SDK (compileSdk 37), or Android Studio.

```sh
./gradlew :app:assembleDebug     # debug APKs
./gradlew test                   # unit tests
```

[How it fits together](docs/ARCHITECTURE.md) is a map of the code.

## Feedback

Please open an issue. Pull requests aren't being accepted yet; see [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

Halko is free software under the GNU General Public License, version 3 or later, with additional terms under its
section 7. See [LICENSE](LICENSE), [ADDITIONAL-TERMS.txt](ADDITIONAL-TERMS.txt) and the third-party notices.

## Legal

Halko is a media player. It hosts, stores, provides and sells no films, shows, channels or other content, and has no
partners who do. Everything you watch comes from servers, playlists and services that you add. You're responsible for
having the right to watch what you add. Halko isn't affiliated with or endorsed by any of the services it works with;
their names and logos belong to their owners.

Legal and privacy: https://halko.tv/legal.html
