// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

/**
 * Continue watching's day limit for Plex: a next episode is dated by when its show was last watched, which is on the
 * show and not on the episode. Anything that can't be told stays.
 */
internal object PlexNextUpAge {
    /** The next episode of a show, rather than a title part-way through. */
    fun isNext(m: PlexMetadata) = m.type == "episode" && (m.viewOffset ?: 0) <= 0

    /**
     * Which of [deck] stay, given when each show was last watched ([shows], epoch seconds by key). The next episode of a
     * show watched since [sinceMs] stays and one of a show last watched before it goes. One that stays has no date of its
     * own: when a show is being watched again, its next episode carries the day it was first seen, which says nothing here.
     */
    fun kept(deck: List<PlexMetadata>, shows: Map<String, Long>, sinceMs: Long): List<PlexMetadata> = deck.mapNotNull { m ->
        if (!isNext(m)) return@mapNotNull m
        val show = m.grandparentRatingKey?.let(shows::get)
        if (show != null && maxOf(show, m.lastViewedAt ?: 0) * 1000 < sinceMs) null else m.copy(lastViewedAt = null)
    }
}
