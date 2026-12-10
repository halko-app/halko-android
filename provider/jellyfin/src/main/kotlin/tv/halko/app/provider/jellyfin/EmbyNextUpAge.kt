// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

/**
 * Continue watching's day limit for Emby, which has no filter of its own on next episodes: each show is dated by its
 * newest played episode, from one page of the most recent plays (newest first). Anything that can't be told stays.
 */
internal object EmbyNextUpAge {
    /** How many recent plays are read to date the shows. */
    const val PAGE = 200

    /**
     * Which of [next] stay, given [played], a page of at most [pageSize] played episodes, newest first. A show played since
     * [sinceMs] stays and one last played before it goes. A show not on the page goes only when the page is full and its
     * oldest play is already before [sinceMs] (every newer play is then on the page); otherwise it stays. A show whose plays
     * carry no date stays.
     */
    fun kept(next: List<JfItem>, played: List<JfItem>, pageSize: Int, sinceMs: Long): List<JfItem> {
        // Plays that don't say which show they belong to can't date anything: drop nothing rather than everything.
        if (played.none { it.seriesId != null }) return next
        val newest = HashMap<String, Long>()
        val seen = HashSet<String>()
        for (item in played) {
            val show = item.seriesId ?: continue
            seen += show
            val at = JellyfinMapper.epochMs(item.userData?.lastPlayed) ?: continue
            newest.merge(show, at, ::maxOf)
        }
        val oldest = played.lastOrNull()?.userData?.lastPlayed?.let(JellyfinMapper::epochMs)
        val pageReachesPast = played.size >= pageSize && oldest != null && oldest < sinceMs
        return next.filter { episode ->
            val show = episode.seriesId ?: return@filter true
            val at = newest[show]
            when {
                at != null -> at >= sinceMs
                show in seen -> true
                else -> !pageReachesPast
            }
        }
    }
}
