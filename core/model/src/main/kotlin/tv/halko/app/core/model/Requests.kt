// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

/** Where a request for a title not on the server stands. */
enum class RequestState {
    NONE, PENDING, APPROVED, PROCESSING, PARTLY_AVAILABLE, AVAILABLE, DECLINED, CANCELLED, FAILED,

    /** No request, and the server won't take one from this profile now: its request limit is used up. */
    LIMIT_REACHED;

    /** A request still on its way: asked for and not yet in full on the server. */
    val onItsWay: Boolean get() = this == PENDING || this == APPROVED || this == PROCESSING || this == PARTLY_AVAILABLE
}

/** One of the profile's requests, as the server lists it. */
data class TitleRequest(
    val type: MediaType,
    val tmdbId: Long,
    val title: String,
    val year: Int? = null,
    /** Full poster URL. */
    val poster: String? = null,
    val state: RequestState,
    /** How far its download is, 0–100, while the server knows. */
    val percent: Int? = null,
)
