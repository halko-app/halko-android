// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.smart

import java.util.Calendar
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.resolutionBadge
import tv.halko.app.data.catalog.MergedTitle

/** Answers a [SmartList] from the merged catalogue. */
object SmartListEngine {
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    fun items(list: SmartList, titles: List<MergedTitle>, now: Long = System.currentTimeMillis()): List<MediaItem> =
        Picker(list, now).also { p -> titles.forEach(p::offer) }.result()

    /**
     * Answers [list] from titles offered one at a time, holding only the best [SmartList.limit] so far, so a whole
     * catalogue can pass through without being held. Equal titles go in title order.
     */
    class Picker(private val list: SmartList, private val now: Long = System.currentTimeMillis()) {
        private val year = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
        // The same order all day, so the row doesn't reshuffle under the viewer.
        private val seed = now / DAY_MS + list.id.hashCode()
        private val order: Comparator<Kept> = when (list.sort) {
            SmartSort.ADDED -> compareByDescending<Kept> { it.added }
            SmartSort.RELEASED -> compareByDescending { it.year }
            SmartSort.SCORE -> compareByDescending { it.score }
            SmartSort.TITLE -> compareBy { 0 }
            SmartSort.RANDOM -> compareBy { it.random }
        }.thenBy { it.title }.thenBy { it.item.ref.source.value }.thenBy { it.item.ref.itemId }
        // Worst first, so the one to drop is at the head.
        private val kept = java.util.PriorityQueue(maxOf(1, list.limit), order.reversed())

        private class Kept(val item: MediaItem, val added: Long, val year: Int, val score: Float, val title: String, val random: Long)

        fun offer(title: MergedTitle) {
            if (list.limit <= 0) return
            val item = pick(list, title, now, year) ?: return
            val name = item.title.lowercase()
            kept += Kept(item, title.addedAt, item.year ?: 0, score(title) ?: -1f, name, if (list.sort == SmartSort.RANDOM) mix(seed, name) else 0L)
            if (kept.size > list.limit) kept.poll()
        }

        fun result(): List<MediaItem> = kept.sortedWith(order).map { it.item }

        /** A number that looks random but is always the same for the same day, list and title. */
        private fun mix(seed: Long, name: String): Long {
            var z = seed * -0x61c8864680b583ebL + name.hashCode()
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }
    }

    /** The highest score any copy has, out of 10. */
    private fun score(title: MergedTitle): Float? {
        var best: Float? = null
        for (copy in title.copies) {
            val rating = copy.rating?.toFloat()
            if (rating != null && (best == null || rating > best)) best = rating
            for (detail in copy.ratings) {
                if (best == null || detail.outOfTen > best) best = detail.outOfTen
            }
        }
        return best
    }

    /** The copy to show when [title] passes every rule: the first that satisfies the file and server rules. */
    private fun pick(list: SmartList, title: MergedTitle, now: Long, year: Int): MediaItem? {
        val any = title.primary
        when (list.titles) {
            TitleRule.BOTH -> if (any.type != MediaType.MOVIE && any.type != MediaType.SHOW) return null
            TitleRule.FILMS -> if (any.type != MediaType.MOVIE) return null
            TitleRule.SHOWS -> if (any.type != MediaType.SHOW) return null
        }
        val started = title.copies.any { it.watchState.positionMs > 0 }
        val watchOk = when (list.watch) {
            WatchRule.ANY -> true
            WatchRule.UNWATCHED -> !title.watched
            WatchRule.IN_PROGRESS -> !title.watched && started
            WatchRule.WATCHED -> title.watched
        }
        if (!watchOk) return null
        val genres = title.copies.flatMapTo(HashSet()) { c -> c.genres.map { it.trim().lowercase() } }
        if (list.genres.isNotEmpty() && list.genres.none { it.lowercase() in genres }) return null
        if (list.excludedGenres.any { it.lowercase() in genres }) return null
        val released = title.copies.firstNotNullOfOrNull { it.year }
        if (list.decade != null && (released == null || released / 10 * 10 != list.decade)) return null
        if (list.releasedWithinYears != null && (released == null || released > year || released <= year - list.releasedWithinYears)) return null
        if (list.minScore != null && (score(title) ?: -1f) < list.minScore) return null
        if (list.contentRatings.isNotEmpty()) {
            // A rule saved as "au/MA15+" and a title rated "MA 15+" are the same rating.
            // A saved value the reader doesn't understand (an old "Not Rated") still matches the same text, as it used to.
            val wanted = list.contentRatings.mapNotNull { tv.halko.app.core.model.AgeRatings.facet(it)?.lowercase() }.toSet()
            val wantedRaw = list.contentRatings.map { it.trim().lowercase() }.toSet()
            val ratingOk = title.copies.any { c ->
                tv.halko.app.core.model.AgeRatings.facet(c.contentRating)?.lowercase() in wanted ||
                    c.contentRating?.trim()?.lowercase() in wantedRaw
            }
            if (!ratingOk) return null
        }
        if (list.maxMinutes != null) {
            // Films only carry a length; a show matches no length rule.
            val length = title.copies.firstNotNullOfOrNull { it.watchState.durationMs?.takeIf { d -> d > 0 } } ?: return null
            if (length > list.maxMinutes * 60_000L) return null
        }
        if (list.addedWithinDays != null && title.addedAt < now - list.addedWithinDays * DAY_MS) return null
        // "Below 4K" is about the title: any 4K copy rules it out.
        if (list.quality == QualityRule.BELOW_UHD && title.copies.any { isUhd(it) }) return null
        return title.copies.firstOrNull { fileMatches(list, it) }
    }

    private fun isUhd(item: MediaItem): Boolean = resolutionBadge(item.resolution) == "4K"

    private fun isFhd(item: MediaItem): Boolean = resolutionBadge(item.resolution) in setOf("4K", "QHD", "FHD")

    private fun fileMatches(list: SmartList, c: MediaItem): Boolean {
        if (list.server != null && c.ref.source.value != list.server) return false
        if (list.quality == QualityRule.UHD && !isUhd(c)) return false
        if (list.quality == QualityRule.FHD && !isFhd(c)) return false
        if (list.picture == PictureRule.HDR && c.hdr == null) return false
        if (list.picture == PictureRule.DOLBY_VISION && !c.hdr.orEmpty().let { it == "DV" || it.contains("Dolby", ignoreCase = true) }) return false
        if (list.atmos && !c.audio.orEmpty().contains("Atmos", ignoreCase = true)) return false
        if (list.subtitles && !c.subtitles) return false
        return true
    }
}
