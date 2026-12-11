// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.provider.SetupHelp

/**
 * How to connect the services that aren't media servers or playlists (those carry their own
 * [tv.halko.app.provider.ProviderFactory.setupHelp]). Shown in Settings and the web configuration.
 */
object IntegrationHelp {
    val MDBLIST = SetupHelp(
        steps = listOf(
            "Sign in at mdblist.com (a free account works).",
            "Open Preferences › API and copy your API key: a string of letters and numbers.",
            "Paste it here. It works like a password for your MDBList account, so keep it private.",
        ),
        link = "https://mdblist.com/preferences/",
        linkLabel = "mdblist.com › Preferences",
    )

    val TRAKT = SetupHelp(
        steps = listOf(
            "On trakt.tv, open Settings › Your API Apps (trakt.tv/oauth/applications) and choose New Application. " +
                "Trakt may ask you to connect a verified GitHub account first.",
            "Name it Halko and set the Redirect URI to urn:ietf:wg:oauth:2.0:oob. Leave everything else empty.",
            "Save, then copy the Client ID (a long string of letters, numbers, - and _). Not the Client Secret: " +
                "Halko doesn't need it.",
            "Enter the Client ID here, then Sign in: Halko shows a code to approve at trakt.tv/activate.",
        ),
        link = "https://trakt.tv/oauth/applications/new",
        linkLabel = "trakt.tv › New application",
        intro = "Trakt works fully in Halko, but you set it up once yourself: you register a free app with Trakt and " +
            "give Halko its Client ID. It takes about five minutes.",
    )

    val SIMKL = SetupHelp(
        steps = listOf(
            "On simkl.com, open Settings › Developer and create a new app.",
            "Choose the type \"TV, devices & command line\" and name it Halko.",
            "Copy its client_id (64 letters and numbers). There's no secret for this type.",
            "Enter it here, then Sign in: Halko shows a code to approve at simkl.com/pin.",
        ),
        link = "https://simkl.com/settings/developer/",
        linkLabel = "simkl.com › Developer",
        intro = "Simkl works fully in Halko, but you set it up once yourself: you register a free app with Simkl and " +
            "give Halko its client_id. It takes about five minutes.",
    )

    val TMDB = SetupHelp(
        steps = listOf(
            "Sign in at themoviedb.org (free) and open Settings › API. Request a developer key if you haven't.",
            "Copy either the API Key (32 letters and numbers) or the API Read Access Token (a long string starting eyJ).",
            "Release dates and where to watch follow Settings › Country.",
        ),
        link = "https://www.themoviedb.org/settings/api",
        linkLabel = "themoviedb.org › API",
    )

    val TMDB_ACCOUNT = SetupHelp(
        steps = listOf(
            "Add your TMDB key in Settings › Discover, if you haven't.",
            "Choose Sign in, then approve it at themoviedb.org on your phone or computer.",
            "Halko finishes by itself, and TMDB's watchlist joins yours.",
        ),
    )

    val SEERR = SetupHelp(
        steps = listOf(
            "The address you open Overseerr or Jellyseerr at, with its port: such as http://192.168.1.20:5055.",
            "Each profile signs in with its own Plex, Jellyfin or Emby account the first time it requests, so requests go in under its own name. A Plex profile signs in by itself. Halko keeps the sign-in, not the password.",
            "A household with a Seerr for each of its servers can add them all. Halko ties each one to the server it serves, or asks which, and sends each request through the Seerr for the server it's asked on.",
            "Optional: without it, Discover still works; you just can't request titles from Halko.",
        ),
    )
}
