// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.catalog.MergedTitle
import tv.halko.app.data.lists.ListMatcher

/**
 * The titles that take turns in Home's featured spot. Titles on the servers that are trending worldwide come first,
 * then new and recommended titles take turns. Only unwatched movies and shows with a backdrop are featured, and
 * nothing from a library outside Movies and TV Shows (a section such as Kids or Adult, or a hidden library).
 */
object FeaturedPicks {
    const val DEFAULT_COUNT = 10
    /** The choices for how many titles take turns, cycled with OK. */
    val COUNTS = listOf(5, 10, 15, 20)

    /** The choice after [count], wrapping round; a count that isn't a choice moves to the next one up. */
    fun nextCount(count: Int): Int = COUNTS.firstOrNull { it > count } ?: COUNTS.first()

    /**
     * The catalogue's titles in the trending [charts], the most widely trending first: in more charts first, then
     * placed higher among the titles found in a chart. A title's copies in [excluded] libraries are skipped (another
     * copy of it is used instead), and watched titles are left out.
     */
    fun trending(charts: List<List<ListedTitle>>, catalogue: List<MergedTitle>, excluded: Set<MediaRef>): List<MediaItem> {
        val allowed = catalogue.mapNotNull { title ->
            if (title.watched) return@mapNotNull null
            val copies = title.copies.ifEmpty { listOf(title.primary) }.filter { it.ref !in excluded }
            copies.firstOrNull()?.let { MergedTitle(it, copies) }
        }
        class Score(val item: MediaItem, val order: Int) {
            var charts = 0
            var best = Int.MAX_VALUE
        }
        val scores = LinkedHashMap<MediaRef, Score>()
        for (chart in charts) {
            ListMatcher.items(chart, allowed, byTitle = false, limit = Int.MAX_VALUE).items.forEachIndexed { place, item ->
                val score = scores.getOrPut(item.ref) { Score(item, scores.size) }
                score.charts++
                score.best = minOf(score.best, place)
            }
        }
        return scores.values
            .sortedWith(compareByDescending<Score> { it.charts }.thenBy { it.best }.thenBy { it.order })
            .map { it.item }
    }

    /** Up to [count] titles: [trending] first, then the [fresh] lists (new, recommended) taking turns. */
    fun pick(trending: List<MediaItem>, fresh: List<List<MediaItem>>, excluded: Set<MediaRef>, count: Int): List<MediaItem> =
        HomeAggregator.dedupe((trending + HomeAggregator.interleave(fresh)).filter { it.ref !in excluded && featurable(it) })
            .distinctBy { it.ref }
            .take(count)

    private fun featurable(item: MediaItem) =
        (item.type == MediaType.MOVIE || item.type == MediaType.SHOW) && item.artwork.backdrop != null && !item.watchState.watched
}
