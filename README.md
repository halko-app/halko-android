<p align="center">
  <img src="docs/assets/logo.svg" width="88" alt="">
</p>

<h1 align="center">Halko</h1>

<p align="center">
  Your servers and live TV, on one screen.<br>
  A media player for Android TV, Google TV and Android phones.
</p>

<p align="center">
  <a href="https://github.com/halko-app/halko-android/actions/workflows/ci.yml"><img src="https://github.com/halko-app/halko-android/actions/workflows/ci.yml/badge.svg?branch=main" alt="Build status"></a>
</p>

<p align="center">
  <a href="https://halko.tv">Website</a> ·
  <a href="https://github.com/halko-app/halko-android/issues/34">Roadmap</a> ·
  <a href="#install">Install</a> ·
  <a href="#building">Build it</a> ·
  <a href="https://github.com/halko-app/halko-android/issues/new/choose">Report or suggest</a>
</p>

<p align="center">
  <img src="docs/assets/tv-home.svg" width="100%" alt="A drawing of Halko’s Home screen on a TV: a featured film above a Continue watching row">
</p>

> [!NOTE]
> Halko is in beta. [Download it from the releases page](https://github.com/halko-app/halko-android/releases), and
> expect rough edges and changes that may need you to set it up again.

## One library from all your servers

Add your Plex, Silo, Jellyfin and Emby servers. Halko merges their libraries, so a title that sits on several of them
appears once, and its page shows each server it can play from.

- Choose which server plays first, and switch off the libraries you don't want.
- Filter and sort each library. Keep smart lists, online lists, favourites and a calendar of upcoming episodes.
- One search covers your libraries, your channels and the guide.
- Plex and Silo bring their own Home rows.

<p align="center">
  <img src="docs/assets/tv-title.svg" width="85%" alt="A drawing of a title page on a TV, showing the servers it can play from">
</p>

## Live TV

Add Xtream Codes accounts or M3U playlists, with XMLTV guides.

- A programme grid with catch-up, favourites and reminders.
- While you watch: the channel list, recent channels, start over, a sleep timer and stream details.

<p align="center">
  <img src="docs/assets/tv-guide.svg" width="85%" alt="A drawing of the live TV guide">
</p>

## Playback

- Skip intro and credits, chapters, seek previews, audio passthrough and frame-rate matching.
- Search for subtitles online. On Silo, use the server's AI subtitles and translation.
- Cinema mode plays trailers before a film. It is off unless you turn it on.
- Or hand playback to another player such as VLC, chosen separately for live TV and for films and shows.

## Tracking, discovery and profiles

- Watch history sync with MDBList, Trakt and Simkl. Trakt and Simkl need a client ID that you register yourself.
- Trending titles and streaming service pages from TMDB, with requests through Overseerr, Jellyseerr or Silo.
- Each profile has its own server users, history and sync, with an optional PIN.

## TV and phone

One app covers both. On Google TV it adds Continue watching to the home screen and answers voice search from the
remote. On a phone it has its own layout, made for touch, with fewer features than the TV for now.

<p align="center">
  <img src="docs/assets/phones.svg" width="70%" alt="Drawings of Halko on a phone: the Home screen and a title page">
</p>

## Roadmap

The [roadmap](https://github.com/halko-app/halko-android/issues/34) lists what is built, what is in progress
and what is planned, with an issue for each item. Add a thumbs-up to the ones you want. A shorter version is on the
[website](https://halko.tv/#roadmap).

## Install

Needs Android 9 or later. Download `halko-<version>.apk` from the
[releases page](https://github.com/halko-app/halko-android/releases), or the smaller file for your processor
(`arm64-v8a` or `armeabi-v7a`). Each file has a `.sha256` checksum beside it.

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

[Report a problem or suggest something](https://github.com/halko-app/halko-android/issues/new/choose). Issues are
public, so leave out server addresses, account names, passwords, tokens and playlist links. Report security problems
[privately](SECURITY.md). Pull requests aren't being accepted yet; see [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

Halko is free software under the GNU General Public License, version 3 or later, with additional terms under its
section 7. See [LICENSE](LICENSE), [ADDITIONAL-TERMS.txt](ADDITIONAL-TERMS.txt) and the third-party notices.

## Legal

Halko is a media player. It hosts, stores, provides and sells no films, shows, channels or other content, and has no
partners who do. Everything you watch comes from servers, playlists and services that you add. You're responsible for
having the right to watch what you add. Halko isn't affiliated with or endorsed by any of the services it works with;
their names and logos belong to their owners.

Legal and privacy: https://halko.tv/legal.html
