// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

/**
 * Continue watching's day limit for Silo, whose next episodes carry no date: each show is dated by its place in the
 * watch history, which lists a show once, at its latest watch, newest first. Anything that can't be told stays.
 */
internal object SiloNextUpAge {
    /** How many recent watches are read to date the shows (the most Silo gives at once). */
    const val PAGE = 200

    /**
     * Whether [next], a next episode, stays. A show watched since [sinceMs] stays and one last watched before it goes. A
     * show not in [history] goes only when there is more of it and it already reaches past [sinceMs] (every later watch
     * is then in it); otherwise it stays, and so does one whose watch has no date.
     */
    fun keeps(next: CatalogItem, history: HistoryPage, sinceMs: Long): Boolean {
        val show = next.seriesId ?: return true
        val watch = history.items.firstOrNull { it.contentId == show }
        if (watch != null) return SiloMapper.parseInstant(watch.watch.watchedAt)?.let { it >= sinceMs } ?: true
        val reachesPast = history.items.any { card -> SiloMapper.parseInstant(card.watch.watchedAt)?.let { it < sinceMs } == true }
        return !(reachesPast && history.page?.hasMore == true)
    }
}
