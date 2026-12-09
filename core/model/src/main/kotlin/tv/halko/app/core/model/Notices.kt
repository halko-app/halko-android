// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a notice tells. Halko writes its own words for each; a server's wording is never shown. */
enum class NoticeKind {
    /** A title the profile asked for is on the server. */
    REQUEST_READY,
    /** A title the profile asked to be told about (someone else's request) is on the server. */
    REQUEST_READY_TOLD,
    /** Some of a show the profile asked for is on the server, not yet all of it. */
    REQUEST_PARTLY_READY,
    REQUEST_APPROVED,
    REQUEST_DECLINED,
    /** A watchlist title reached the server. */
    WATCHLIST_READY,
    /** The next episode of a show being watched is on the server. */
    NEW_EPISODE,
}

/** Where opening a notice goes. */
@Serializable
sealed interface NoticeTarget {
    /** A title, season or episode on the server the notice came from. */
    @Serializable
    @SerialName("item")
    data class Item(val ref: MediaRef) : NoticeTarget

    /** A film or show by its TMDB id: its Discover page, where its request stands. */
    @Serializable
    @SerialName("title")
    data class Title(val mediaType: MediaType, val tmdbId: Long) : NoticeTarget
}

/**
 * One thing a server told the profile, in Halko's terms. [id] is the server's own id for it, steady across restarts.
 * [atEpochMs] is when the server made it.
 */
@Serializable
data class Notice(
    val id: String,
    val kind: NoticeKind,
    /** The film's or show's name. */
    val title: String,
    /** A decline's reason, or an episode's label; null when there is none. */
    val detail: String? = null,
    /** Full poster URL. */
    val poster: String? = null,
    val atEpochMs: Long,
    val read: Boolean = false,
    val opens: NoticeTarget? = null,
    /** The film or show it is about, by its TMDB id when known: two notices that a title is ready are shown as one. */
    val about: NoticeTarget.Title? = null,
)
