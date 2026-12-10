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
     * show watched since [sinceMs] stays and one of a show last watched before it goes. An episode seen long ago, when the
     * show is being watched again, carries that old date: it takes its show's, or none if that isn't known.
     */
    fun kept(deck: List<PlexMetadata>, shows: Map<String, Long>, sinceMs: Long): List<PlexMetadata> = deck.mapNotNull { m ->
        if (!isNext(m)) return@mapNotNull m
        val show = m.grandparentRatingKey?.let(shows::get) ?: return@mapNotNull m.copy(lastViewedAt = null)
        val watched = maxOf(show, m.lastViewedAt ?: 0)
        when {
            watched * 1000 < sinceMs -> null
            m.lastViewedAt == null -> m
            else -> m.copy(lastViewedAt = watched)
        }
    }
}
