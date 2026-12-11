// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

/** The four groups of the top list; the TV leaves a small gap between them, the phone gives each a heading. */
enum class SettingsGroup(val title: String) {
    SOURCES("Your sources"),
    WATCHING("Watching"),
    SERVICES("Connected services"),
    DEVICE("This device"),
}

/**
 * Top-level settings sections, shared by TV and phone, in the order shown: what you watch from first, then how it
 * looks and plays, the services it connects to, and the things set once for this device. Each summary names only
 * what is on its page.
 */
enum class SettingsSection(val title: String, val summary: String, val group: SettingsGroup) {
    PROFILES("Profiles", "Who's watching and PINs", SettingsGroup.SOURCES),
    MEDIA_SOURCES("Media servers", "Plex, Silo, Jellyfin and Emby servers, their libraries and priority", SettingsGroup.SOURCES),
    PLAYLISTS("Playlists", "Xtream Codes and M3U playlists, and how often they update", SettingsGroup.SOURCES),
    APPEARANCE("Appearance", "Theme, Home screen rows, lists, posters and badges", SettingsGroup.WATCHING),
    PLAYER("Playback", "Skipping, next episode, quality, sound and subtitles", SettingsGroup.WATCHING),
    LIVE_TV("Live TV & guide", "Channels and groups, the guide and live streams", SettingsGroup.WATCHING),
    DISCOVER("Discover & requests", "TMDB, streaming services, and requests through Overseerr / Jellyseerr", SettingsGroup.SERVICES),
    SYNC("Watch history sync", "MDBList, Trakt and Simkl", SettingsGroup.SERVICES),
    COUNTRY("Country", "For age ratings, streaming services and release dates", SettingsGroup.DEVICE),
    WEB("Web configuration", "Set up Halko and see your history from a browser", SettingsGroup.DEVICE),
    SETUP("Set up Halko", "Go through set-up again, or check what is working", SettingsGroup.DEVICE),
    ABOUT("About & updates", "Version, updates, credits and licences", SettingsGroup.DEVICE),
    ;

    /** Whether this section starts a new group (a gap above it on the TV, a heading on the phone). */
    val startsGroup: Boolean get() = ordinal == 0 || entries[ordinal - 1].group != group
}
