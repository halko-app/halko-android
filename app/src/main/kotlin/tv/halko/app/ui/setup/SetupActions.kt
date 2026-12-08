// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.setup

import tv.halko.app.data.setup.SetupKind
import tv.halko.app.data.setup.SetupStep

/** What set-up's screens ask the shell to do: open the existing sign-in and settings pages, and leave. */
class SetupActions(
    /** Opens the sign-in for one provider kind ("plex", "xtream"), the same page Media servers and Playlists open. */
    val add: (factoryKind: String) -> Unit,
    val services: () -> Unit,
    val tmdb: () -> Unit,
    val sync: () -> Unit,
    /** The TV's set-up from a phone or computer (the web page and its QR code). */
    val webSetup: () -> Unit,
    val rename: (String) -> Unit,
    /** Leaves set-up's screens once the pass has ended (to Home, or back to the checklist). */
    val leave: () -> Unit,
)

/** The provider kinds a step's sign-in offers, in order: a playlist is an Xtream Codes account or an M3U address. */
fun signInKinds(kind: SetupKind): List<Pair<String, String>> = when (kind) {
    SetupKind.PLAYLIST -> listOf("xtream" to "Xtream Codes account", "m3u" to "M3U address")
    else -> listOf(kind.factoryKinds.first() to "Sign in to ${kind.label}")
}

/** A step's title. */
fun stepTitle(step: SetupStep): String = when (step) {
    SetupStep.Welcome -> "Welcome to Halko"
    SetupStep.Have -> "What do you have?"
    is SetupStep.Source -> if (step.kind == SetupKind.PLAYLIST) "Add an IPTV playlist" else "Add ${step.kind.label}"
    SetupStep.People -> "Who's watching?"
    SetupStep.Services -> "Your streaming services"
    SetupStep.Finish -> "You're set"
}

/** The line under a step's title, saying what to do now. */
fun stepLine(step: SetupStep, touch: Boolean): String = when (step) {
    SetupStep.Welcome -> "Bring your media servers and IPTV playlists into one place. Every step can be skipped, " +
        "and you can come back to any of them later in Settings › Set up Halko."
    SetupStep.Have -> "Choose everything you use. Halko asks about each in turn."
    is SetupStep.Source -> when (step.kind) {
        SetupKind.PLEX -> "Halko shows a code to enter at plex.tv/link. Your servers and Plex Home users come with it."
        SetupKind.SILO -> "Enter your server's address, then approve the code Halko shows on your server."
        SetupKind.JELLYFIN -> "Enter your server's address, then sign in with a Quick Connect code or your password."
        SetupKind.EMBY -> "Enter your server's address, user name and password."
        SetupKind.PLAYLIST -> "Channels and a guide from an Xtream Codes account or an M3U address."
    }
    SetupStep.People -> "Your name in Halko. Each person can have their own profile later, in Settings › Profiles."
    SetupStep.Services -> "Choose the ones you pay for. A title your servers don't have can then offer " +
        "\"Watch on\" that service. Nothing is offered until you choose."
    SetupStep.Finish -> if (touch) "Tap Go to Home to start watching." else "Press OK to start watching."
}
