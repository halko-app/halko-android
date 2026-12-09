// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.RequestStatus
import tv.halko.app.discover.TitleDetail

/** The main thing a Discover title page offers, from what's on the server and what Seerr says. */
enum class DiscoverAction {
    /** A film on your server: play it. */
    PLAY,
    /** A show on your server: open its title page to pick an episode. */
    OPEN,
    /** Not on your server and Seerr is set up. */
    REQUEST,
    /** Already requested or downloading, or the server won't take a request: nothing to press. */
    REQUESTED,
    /** Not on your server and no Seerr: the watchlist is the only action. */
    NONE,
}

fun discoverAction(type: MediaType, local: MediaRef?, status: RequestStatus?, canRequest: Boolean): DiscoverAction = when {
    local != null -> if (type == MediaType.MOVIE) DiscoverAction.PLAY else DiscoverAction.OPEN
    status?.blocksRequest == true -> DiscoverAction.REQUESTED
    canRequest -> DiscoverAction.REQUEST
    else -> DiscoverAction.NONE
}

/**
 * One status for a title that can be requested in several places: while it can still be requested somewhere, the
 * best news from those places (so the page offers Request); otherwise the furthest along of the rest.
 */
fun requestSummary(states: List<tv.halko.app.data.discover.TargetState>): RequestStatus? {
    if (states.size == 1) return states.single().status
    val open = states.filter { it.status?.blocksRequest != true }
    val order = if (open.isNotEmpty()) {
        listOf(RequestStatus.AVAILABLE, RequestStatus.PARTLY_AVAILABLE, RequestStatus.NONE)
    } else {
        listOf(RequestStatus.DOWNLOADING, RequestStatus.REQUESTED, RequestStatus.LIMIT_REACHED, RequestStatus.UNAVAILABLE)
    }
    val pool = (open.ifEmpty { states }).mapNotNull { it.status }
    return order.firstOrNull { it in pool } ?: pool.firstOrNull()
}

/** The heading of the choice of where to request a title, on the TV and the phone. */
const val REQUEST_ON_WHICH = "Request on which server?"

/** How one place to request a title reads in the "Request on which server?" choice: its name, and where it stands there. */
fun requestChoiceLabel(state: tv.halko.app.data.discover.TargetState): String =
    state.target.name + when (val s = state.status) {
        null -> " · can't be reached"
        RequestStatus.NONE -> ""
        else -> " · ${s.label}"
    }

/** The status line under the title: where this title stands for you. */
fun discoverStatus(local: MediaRef?, status: RequestStatus?): String = when {
    local != null -> "On your server"
    status == RequestStatus.AVAILABLE || status == RequestStatus.PARTLY_AVAILABLE -> "${status.label} · syncing to your library"
    status != null && status != RequestStatus.NONE -> status.label
    else -> "Not on your server"
}

/** "MOVIE · 2024 · 2H 10M" above the title. */
fun TitleDetail.eyebrow(): String = listOfNotNull(
    if (title.type == MediaType.MOVIE) "MOVIE" else "TV SERIES",
    title.year?.toString(),
    runtimeMinutes?.let { if (it >= 60) "${it / 60}H ${it % 60}M" else "${it}M" },
).joinToString(" · ")

fun TitleDetail.crewLine(): String? = directors.take(2).takeIf { it.isNotEmpty() }?.joinToString(", ")?.let {
    (if (title.type == MediaType.MOVIE) "Directed by " else "Created by ") + it
}

/** A Discover title dressed as a library item, so cards draw the same score badges as library posters. */
fun DiscoverTitle.asPosterItem(): MediaItem = MediaItem(
    ref = MediaRef(SourceId("tmdb"), key()),
    type = type,
    title = title,
    year = year,
    artwork = tv.halko.app.core.model.Artwork(poster = poster, backdrop = backdrop),
    ratings = listOfNotNull(rating?.let { Rating(Rating.Source.TMDB, it.toFloat()) }),
)
