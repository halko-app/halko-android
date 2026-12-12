// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.about

/** Halko's legal notice, credits and open-source licences, as shown in the app (TV and phone). */
object Notices {
    const val DISCLAIMER =
        "Halko is a media player. It hosts, stores, provides and sells no films, shows, channels or other content, " +
            "and has no partners who do. Everything you watch comes from servers, playlists and services that you " +
            "add. You're responsible for having the right to watch what you add. Halko isn't affiliated with or " +
            "endorsed by any of the services it works with; their names and logos belong to their owners."

    /** Shown where sources are added. */
    const val ADD_SOURCE = "Halko plays only what your own servers and playlists provide."

    const val LEGAL_URL = "https://halko.tv/legal.html"

    /** The address as a viewer would type it. */
    const val LEGAL_ADDRESS = "halko.tv/legal.html"

    /** Where each release and its source are. */
    const val SOURCE_ADDRESS = "github.com/halko-app/halko-android"

    /**
     * Halko's own copyright and licence notice. [additionalTerms]: the build holds terms added to the licence, which
     * the page then lists too.
     */
    fun ownNotice(additionalTerms: Boolean): String =
        "Halko, copyright (C) 2026 OdinHex and the Halko contributors. Free software under the GNU General Public " +
            "License, version 3 or later" + (if (additionalTerms) ", with additional terms" else "") + ". It comes " +
            "with no warranty. You may share and change it under those terms. Its source comes with every release, " +
            "at $SOURCE_ADDRESS."

    const val TMDB = "This product uses TMDB and the TMDB APIs but is not endorsed, certified, or otherwise approved by TMDB."
    const val TRAKT = "Halko uses Trakt but is not endorsed or certified by Trakt."
    const val SIMKL = "Powered by Simkl."
    const val JUSTWATCH = "Where to watch information comes from JustWatch, through TMDB."

    /** The short credit that travels with every offer of a streaming service (title pages, "Play from…", dialogs). */
    const val JUSTWATCH_SHORT = "Streaming availability from JustWatch."

    /** One place Halko connects to, and what it receives there. */
    data class Connection(val who: String, val what: String)

    /**
     * Credits and notices › What leaves this device: every place Halko connects to, in the privacy notice's words
     * (halko.tv/legal.html). The release checks keep the two in step.
     */
    const val LEAVES_INTRO =
        "Halko has no accounts of its own, no advertising and no analytics, and sends no crash reports. It connects only to these."

    val connections = listOf(
        Connection(
            "Your servers and playlists",
            "Sign-in details, this device's name and the video, sound and HDR formats it and your TV can play, what you browse, " +
                "search and play, and your watch progress. Whoever runs a server can see this. Playlist providers, and the hosts " +
                "of their channel logos and guides, see your network address and requests.",
        ),
        Connection(
            "Plex's account service, if you add a Plex server",
            "Your Plex sign-in and this device's name, to find your Plex servers and their addresses and, with Plex Home, " +
                "its users. Plex runs this service.",
        ),
        Connection(
            "TMDB, if you set it up",
            "Searches, the titles Halko looks up, and images. For watchlist alerts, the release dates of those titles a few times " +
                "a day. If you sign in to your TMDB account, your watchlist too. Posters in notifications come from TMDB's image server " +
                "even if you haven't set TMDB up.",
        ),
        Connection(
            "MDBList, Trakt and Simkl, if you connect them",
            "Your sign-in or key, the titles you look up and, for the features you turn on, watch history, watchlists, ratings " +
                "and what you're playing.",
        ),
        Connection(
            "Overseerr or Jellyseerr, if you add one",
            "Each profile's sign-in: with a Plex server, the profile's Plex sign-in when you first request or sign in; otherwise " +
                "the user name and password you type once, which Halko doesn't keep. Also the titles whose pages you open, your " +
                "requests and, while Halko is open, a check of your own requests every 15 minutes for notifications.",
        ),
        Connection(
            "halko.tv and GitHub",
            "Update checks and downloads. Like any website, halko.tv sees your network address; Halko sends nothing else. " +
                "Automatic checks can be turned off in Settings › About & updates.",
        ),
        Connection(
            "Your TV's home screen and search",
            "On TVs that support it: titles and artwork for Continue Watching, watchlist titles that are out or on your server, " +
                "and search results.",
        ),
        Connection(
            "Other apps",
            "A YouTube trailer or an external player opens in that app, with the address it needs.",
        ),
    )

    const val LEAVES_END = "Each of these handles what it receives under its own privacy policy. The full privacy notice is on the legal page."

    data class Credit(val name: String, val use: String)

    val credits = listOf(
        Credit("Plex, Silo, Jellyfin and Emby", "Media servers you can connect."),
        Credit("Xtream Codes, M3U and XMLTV", "Playlist and guide formats you can add."),
        Credit("TMDB", "Discover, title details and artwork, when you set it up."),
        Credit("MDBList, Trakt and Simkl", "Watch history, lists and ratings, when you connect them."),
        Credit("Overseerr and Jellyseerr", "Requests, when you connect one."),
        Credit("JustWatch", "Where titles can be watched, by way of TMDB."),
        Credit("Google TV and Android TV", "The devices Halko runs on."),
        Credit("IMDb, Rotten Tomatoes, Metacritic and Letterboxd", "Where scores and imported lists come from."),
        Credit("Dolby and DTS", "Audio and picture formats named on titles."),
        Credit("Logos", "Most are drawn from Simple Icons (CC0); the Plex mark follows Dashboard Icons (Apache-2.0); the request services' icon is theirs (MIT)."),
    )

    /** [prose]: shown as running text; the others keep the layout of their file. */
    enum class Licence(val title: String, val asset: String, val prose: Boolean = false) {
        GPL3("GNU General Public License 3.0", "licences/gpl-3.0.txt"),
        APACHE2("Apache License 2.0", "licences/apache-2.0.txt"),
        LGPL3("GNU Lesser General Public License 3.0", "licences/lgpl-3.0.txt"),
        LGPL21("GNU Lesser General Public License 2.1", "licences/lgpl-2.1.txt"),
        NATIVE("BSD, ISC, MIT, zlib, FreeType and Apache terms", "licences/native-libraries.txt"),
        NANOHTTPD("BSD 3-Clause License", "licences/nanohttpd-bsd-3.txt"),

        /** Only some builds hold this file. */
        ADDITIONAL("Additional terms", "licences/additional-terms.txt", prose = true),
    }

    val APP_LICENCE = Licence.GPL3

    /** A bundled library; [groups] are the dependency groups it covers (checked by a test). */
    data class Library(val name: String, val by: String, val licence: Licence, val groups: List<String>)

    val libraries = listOf(
        Library("AndroidX, Jetpack Compose and Media3", "The Android Open Source Project", Licence.APACHE2, listOf("androidx")),
        Library(
            "Kotlin, coroutines, serialization and Compose Multiplatform",
            "JetBrains and contributors",
            Licence.APACHE2,
            listOf("org.jetbrains"),
        ),
        Library("OkHttp and Okio", "Square, Inc.", Licence.APACHE2, listOf("com.squareup")),
        Library("Coil", "Coil contributors", Licence.APACHE2, listOf("io.coil-kt")),
        Library("Accompanist, Guava, Error Prone annotations", "Google", Licence.APACHE2, listOf("com.google")),
        Library("JSpecify annotations", "The JSpecify authors", Licence.APACHE2, listOf("org.jspecify")),
        Library("NanoHTTPD", "Paul S. Hawke, Jarno Elonen, Konstantinos Togias", Licence.NANOHTTPD, listOf("org.nanohttpd")),
        Library(
            "NextLib (audio decoders for Media3)",
            "anilbeesetti; source at github.com/anilbeesetti/nextlib",
            Licence.GPL3,
            listOf("io.github.anilbeesetti"),
        ),
        Library("FFmpeg", "The FFmpeg developers; source at ffmpeg.org", Licence.LGPL3, emptyList()),
        Library("FriBidi", "The FriBidi authors", Licence.LGPL21, emptyList()),
        Library(
            "dav1d, Mbed TLS, libass, FreeType, HarfBuzz, Fontconfig, Expat and libunibreak",
            "Their authors; this software uses parts of the FreeType Project",
            Licence.NATIVE,
            emptyList(),
        ),
    )

    /** Joins hand-wrapped paragraphs up again, so they wrap to the screen. Indented ones keep their lines. */
    fun reflow(text: String): String =
        text.split(Regex("\n[ \t]*\n")).joinToString("\n\n") { block ->
            val lines = block.trim('\n', '\r').lines()
            if (lines.any { it.startsWith(" ") }) lines.joinToString("\n") else lines.joinToString(" ") { it.trim() }
        }

    /**
     * A licence's text in pieces of at most [maxLines] lines, split at blank lines, so a remote can step through it.
     */
    fun paragraphs(text: String, maxLines: Int = 15): List<String> =
        text.split(Regex("\n[ \t]*\n"))
            .map { it.trim('\n', '\r', '\u000C') }
            .filter { it.isNotBlank() }
            .flatMap { block -> block.lines().chunked(maxLines).map { it.joinToString("\n") } }
}
