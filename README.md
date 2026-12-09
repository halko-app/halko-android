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
  <a href="#roadmap">Roadmap</a> ·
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

What is built, what is in progress and what is planned. Each planned item also has an issue with the `roadmap` label:
add a thumbs-up to the ones you want. A shorter version is on the [website](https://halko.tv/#roadmap).

<details>
<summary><b>The full roadmap</b></summary>

<!-- roadmap:start -->

**Current stage: 0.8 beta.** The first public release, 0.8.0 beta 1, is out. Plans change, and nothing here is a promise. Halko plays media you add, from your own servers and playlists; it supplies none.

✅ Done · 🧪 Built, still being tested · 🔄 In progress · ⬜ Planned · ⏸ Paused · 💭 Being considered

| Version | Theme | State |
|---|---|---|
| Up to 0.4 | Foundations | ✅ |
| 0.5 | New look for the TV | ✅ |
| 0.6 | Platform and reliability | ✅ |
| 0.7 | Media servers | ✅ |
| **0.8** | **First release and more for media servers** | 🔄 |
| 0.9 | Live TV | ⬜ |
| 0.10 | Servers and live TV together | ⬜ |
| 0.11 | Phone | ⬜ |
| 1.0 | First stable release | ⬜ |
| After 1.0 | Later | ⬜ |

### Up to 0.4: foundations ✅

- ✅ **Plex and Silo servers, merged into one library**
- ✅ **Xtream Codes and M3U playlists with XMLTV guides**
- ✅ **Programme grid, channel list, catch-up, favourites and reminders**
- ✅ **Channel groups: hide and reorder; channels: rename, renumber and hide**
- ✅ **Resume points, progress sync, skip intro and credits, up next**
- ✅ **Extra audio formats, audio passthrough and frame-rate matching**
- ✅ **Chapters, seek previews, subtitle styling, audio and subtitle delay**
- ✅ **Title pages with scores, cast, extras, trailers and collections**
- ✅ **Ratings, shuffle, theme music and poster badges**
- ✅ **MDBList sync and watchlist**
- ✅ **Discover, with requests through Overseerr and Jellyseerr**
- ✅ **Profiles with optional PINs**
- ✅ **Set-up from a browser, with a dashboard and viewing statistics**
- ✅ **Built-in updates with stable and beta channels**

### 0.5: new look for the TV ✅

- ✅ **One design across every screen**
- ✅ **Slimmer side menu and profile switcher**
- ✅ **New Home, title pages and libraries**
- ✅ **New player controls and live TV menu**
- ✅ **Denser guide and channel browser**
- ✅ **New Settings and Search**
- ✅ **Streaming service pages in Discover**
- 🧪 **Smooth motion and scrolling**

### 0.6: platform and reliability ✅

- ✅ **Background refresh and sync**
- ✅ **Google TV: Continue watching on the home screen and voice search**
- ✅ **More settings available from the browser**

### 0.7: media servers ✅

#### Servers and libraries

- ✅ **Jellyfin and Emby**
- 🧪 **Home rows from your Plex and Silo servers**
- ✅ **Recommendation rows**
- ✅ **Server priority, and choosing which servers a sign-in adds**
- ✅ **Side menu sections for libraries; turn libraries off**
- ✅ **Library filters and more sorts**
- ✅ **Smart lists and online lists**
- ✅ **Calendar and favourites**
- ✅ **Very large libraries, first stage**

#### Playback

- ✅ **Online subtitle search**
- 🧪 **Silo AI subtitles and translation**
- 🧪 **Silo profile subtitle style and preferences**
- 🧪 **Cinema mode**
- 🧪 **Hand-off to another player**

#### Tracking, Discover and look

- ✅ **Trakt and Simkl sync (you register your own client ID)**
- ✅ **Sync choices for each service**
- ✅ **Requests through Silo**
- ✅ **Poster badges and score colours**

### 0.8: first release and more for media servers 🔄

- ✅ **First public release (0.8.0 beta 1)**: Signed builds for TV and phone, with steps to install and check them.

#### Servers and libraries

- 🧪 **Very large libraries, second stage**: Memory use that no longer grows with the size of your libraries.
- ⬜ **Find your servers, and a second address for each**: Halko finds media servers on your home network when you add one, and tries another address, such as one for outside the home, when the first doesn't answer.

#### Playback

- 🔄 **Quality settings**: Pick a resolution or a bitrate limit, test your connection, and choose what happens when a stream buffers.
- 🔄 **Say what happened**: When Halko switches to another server's copy or stops trying, it says why in plain words, such as "Den is offline. Playing from Media box." It also says so when your server ends a play that stayed paused too long. It also says so when a Plex server won't allow playback away from home.
- 🔄 **High-end files**: Dolby Vision profile 7, TrueHD Atmos and DTS:X checked on boxes that can't play them directly, with a clean fallback where they fail.
- ⬜ **Report a problem with a title**: From its menu, with the playback details you choose to send.
- ⬜ **Faster start-up and play**: Halko opens sooner, and Play starts sooner because a title page gets playback ready as it opens.
- ⬜ **Small playback choices**: Skip intros always, never or after asking; a "Still watching?" check; mouse and pointer support; and a time limit for Continue watching (off unless you turn it on).
- ✅ **Sensible watched points**: A title counts as watched only near its real end, and as started only after a real play.

#### Tracking and Discover

- ✅ **Set-up help for Trakt and Simkl**: Step-by-step help for registering your own client ID.
- ⬜ **TMDB account**: Sign in to TMDB for your watchlist, ratings, favourites and lists.
- ⬜ **Anime trackers**: Keep anime history in step with anime tracking services.
- ✅ **A Services section**: Streaming services get their own place, in the side menu on TV and in the bar at the bottom on phones, showing what you already have.
- ✅ **A watchlist for what's coming**: Add films and shows before they're out. Halko keeps the list itself, in step with your tracking services, and shows what's ready, what's coming and when. Watched films leave your watchlist by themselves.
- ✅ **Cast pages with what's next**: See an actor's upcoming work and add it to your watchlist, and sort their credits by popularity, date, rating or box office.

#### Look and feel

- 🧪 **Row menu on Home**: Move, hide or edit a Home row without opening Settings.
- 🧪 **More play choices in a title's menu**: Play from start, the next episode, Shuffle, and a choice of copy with its picture and sound shown, from the menu on any title. The remote's Menu key opens it too.
- 🧪 **Play from Continue watching**: Resume a Continue watching card with the remote's Play key or a play button, and choose what OK does there.
- 🔄 **Age ratings and country**: One country setting, with age ratings shown in your country's system.
- 🧪 **One style for review scores**: Every score on a title page shown the same way: a short label and the score in the service's own colour, with no logos or icons.
- ⬜ **Consistency pass over every screen**: Spacing, wording and controls made the same on TV, phone and browser.
- ⬜ **Tidy layouts where text and details spill onto the next line**: Every screen checked for details, text and buttons that wrap into the line below or crowd each other, with long titles and many items, and tidied.
- ✅ **Settings from the logo on phones**: On phones, tap the Halko logo at the top of Home for Settings, and press and hold it to switch profile. The bar at the bottom keeps room for what you watch.
- 🧪 **Settings from the logo on TV**: On the TV, select the Halko logo for Settings and to switch profile. A gold dot on the logo means an update is ready, and the bottom of the side menu shows a short status line, such as "Den is offline", only when there is something to say.
- ✅ **Profile pictures**: Each profile gets its own picture and colour, so the right one is easy to pick. Change it any time.
- ✅ **Up next with a picture**: The next-episode card shows the episode's picture and summary, with a timer bar before it plays.
- ✅ **Hide spoilers**: Hide the pictures and summaries of episodes you haven't watched. Off unless you turn it on.
- 🔄 **Touch-first phone screens**: Phone screens that still behave like a remote are reworked for touch.

#### Set-up and privacy

- 🔄 **Warn before adding a server Halko already has**: Adding a server that is already in Halko says so first, and offers to sign in to it again instead.
- ⬜ **What leaves this device**: One page in Settings listing every place Halko connects to, and why.
- ⬜ **Type on your phone**: Search the TV from your phone's browser, with no app to install and nothing in the cloud.
- ⬜ **Check my set-up**: One page that checks each server and playlist, and what your TV says it can play, with one plain thing to do for anything wrong. Open it from Settings or from any "couldn't play" message.
- ⬜ **Updates from halko.tv too**: Halko can fetch releases and updates from halko.tv as well as GitHub, and checks that each update is signed by Halko before installing it.

### 0.9: live TV ⬜

- ⬜ **Smoother channel browsing**: Quicker moves between categories and channels, the same in the player and the guide.
- ⬜ **Preview in the guide**: See a picture of the channel while you browse the grid.
- ⬜ **Programme actions from search**: From a search result: set a reminder, watch from catch-up, or open the channel.
- ⬜ **More catch-up formats**: Start over, catch-up and seeking within catch-up on more playlists.
- ⬜ **Guide suggested from an M3U playlist**: When a playlist points to its own guide, Halko checks that it works and offers to use it, so you don't have to find the address. It never switches it on without asking.
- ⬜ **Stream limits respected**: A playlist that allows one stream at a time is handled cleanly, and Halko says so instead of failing.
- ⬜ **Backup addresses and repeated channels**: A second address for each playlist, and the same channel from two playlists shown once, with the other copy tried if one fails.
- ⬜ **Follow in the guide**: Follow a team, a show or any words, and get a Following row with what's on now and next, and reminders.
- ⬜ **Play your copy**: When a film or episode on a channel is also on your server, play your copy instead, from where the channel is up to, and carry on with the next episode.
- ⬜ **Play from your streaming services first**: An option for titles that are also on a streaming service you have: Play opens the title there, and your own servers' copies stay as the other choices. Off by default, so your servers come first.
- ⬜ **Last channel on Home**: The channel you last watched as its own Live card, kept apart from films and episodes. Off unless you turn it on.
- ⬜ **It has arrived**: A title you requested shows at the front of Home when it lands on your server.
- ⬜ **Audio language per channel**: A channel with two languages remembers the one you chose.
- ⬜ **Incognito**: Watch something without it touching your history or your tracking services.
- ⬜ **Remember what didn't play**: Halko notes files that couldn't play directly on this device, to choose better next time.
- ⬜ **Subtitles on skip-back**: Missed a line? Skip back and subtitles show just for the part you replay (off by default).
- ⬜ **Choose a playlist's stream format**: Pick the stream format a playlist sends when the default doesn't play well.
- ⬜ **Playlist account status**: See when a playlist's account runs out and how many streams it allows, with a warning a few days before it ends.
- ⬜ **Channels that don't work, noticed**: A channel that keeps failing on different days is dimmed, with when it last worked, and you can hide such channels (with undo).
- ⬜ **New tonight**: First showings marked "New" in the guide, where your guide marks them, and a list of new episodes tonight on your favourite channels.
- ⬜ **What changed in your playlist**: After a refresh, Halko says what was added or removed, and favourites and reminders follow channels that were renamed or renumbered.
- ⬜ **Wake a sleeping server**: If a server is asleep, Halko wakes it over your home network and plays when it answers. Off until you enter the server's hardware address.
- ⬜ **One result per programme in search**: A programme on several versions of a channel (HD, SD, backup) shows once, with the channels listed.

### 0.10: servers and live TV together ⬜

- ✅ **One search across libraries, channels and the guide**
- ⬜ **A title page showing every way to watch**: Your servers, a channel showing it now or later, and catch-up, on one page.
- ⬜ **Catch-up in Continue watching**: Programmes you started from catch-up appear in Continue watching.
- ⬜ **What's on your channels now, in Discover**: Discover shows when a title is on one of your channels.
- ⬜ **Watch party**: Watch in step with friends in other homes, using your server's own watch party (Silo first, then Jellyfin).
- ⬜ **Watched everywhere**: A title you finish on one server is marked watched on your other servers too.
- ⬜ **Seek previews for every file**: Pictures while you scrub, even when your server hasn't made them.
- ⬜ **Movie night**: Choose who's watching, and Halko shows the films on everyone's watchlist that you have and nobody has seen. Or let it pick one.
- ⬜ **Finish the set**: A title page shows what's missing from a film series or a show, with a request or watchlist button for each.
- ⬜ **Night mode and downmix**: Quieter loud scenes, and surround sound mixed down for TV speakers.
- ⏸ **Better library placement**: When Halko isn't sure which side menu section a library belongs in, it asks.
- ⬜ **Silo profile choices written back to Silo**: Choices you change in Halko are saved to your Silo profile where they belong there.

### 0.11: phone ⬜

- ⬜ **The TV's features on the phone**: Bring the TV's features to the phone where they suit touch.
- ⬜ **All set-up in the phone app**: Sign-ins, keys and settings entered in the app. The browser set-up options are hidden on the phone.
- ⬜ **Control a Halko TV from the phone**: Browse, start titles, control playback and change settings on your TV from your phone, including signing in to servers and services and entering keys, so no browser is needed.
- ⬜ **Cast to a Google Cast device**: Cast from the phone app.
- ⬜ **Move your set-up between devices**: Carry settings and sign-ins from one device to another.
- ⬜ **Picture-in-picture on phones**: Keep watching in a small window while you use another app.
- ⬜ **Tablet and foldable layouts**: Screens laid out for tablets and unfolded phones.
- ⏸ **Phone sizing check**: Every phone screen checked for text, artwork and tap targets of the right size.
- ⬜ **HTTPS for set-up from a browser**: Encrypt the connection used to set Halko up from a browser. It is plain HTTP today.
- ⬜ **A new browser set-up page**: The set-up page in your browser redesigned, to match the app.

### Before 1.0 ⬜

- ⬜ Control a Halko TV from the phone, including sign-ins (see above)
- ⬜ **Backup and restore**: Save your set-up and bring it back after a reset or on new hardware.
- ⬜ **Parental controls and kids profiles**: Age limits and PIN-locked content for kids profiles.
- ⬜ **Accessibility basics**: Screen reader labels and larger text.
- 🧪 **Final logo**: Replace the placeholder logo.
- ⬜ **Themes**: Choose how Halko looks from at least six themes in the same clean style. The default is the current black and ivory with purple and gold accents.
- ⬜ **Testing on low-powered hardware**: Check smoothness on a modest TV box.

### After 1.0 ⬜

- ⬜ **Music, audiobooks and photos**: Your servers' music, audiobook and photo libraries.

### Being considered 💭

No decision to build these yet.

A screensaver · several guide sources with channel mapping · your own channel logos · network folders · several channels on screen · films and series from Xtream accounts

<!-- roadmap:end -->

</details>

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
