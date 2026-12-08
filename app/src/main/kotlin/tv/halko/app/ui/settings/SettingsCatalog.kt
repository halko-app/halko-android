// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

/**
 * Top-level settings sections, shared by TV and phone. Each section is filled in by
 * the feature that owns it; until then it shows what it will contain.
 */
enum class SettingsSection(val title: String, val summary: String) {
    PROFILES("Profiles", "Who's watching, PINs and kids profiles"),
    COUNTRY("Country", "For age ratings, streaming services and release dates"),
    MEDIA_SOURCES("Media servers", "Plex, Silo, Jellyfin and Emby servers"),
    PLAYLISTS("Playlists", "Xtream Codes and M3U playlists, auto-update"),
    EPG("TV guide", "EPG sources, update interval, time shift, catch-up"),
    LIVE_TV("Live TV", "Groups, favourites, channel numbering, start-up channel"),
    PLAYER("Player", "Decoder, buffer, frame-rate matching, audio and subtitles"),
    SYNC("Sync & scrobbling", "MDBList, Trakt, Simkl, live scrobbling"),
    DISCOVER("Discover", "TMDB key, streaming services and requests through Overseerr / Jellyseerr"),
    APPEARANCE("Appearance", "Home screen rows, poster scores, badges and progress bars"),
    WEB("Web configuration", "Set up Halko and see your history from a browser"),
    SETUP("Set up Halko", "Servers, playlists, streaming services and keys, step by step"),
    ABOUT("About", "Version and licences"),
}
