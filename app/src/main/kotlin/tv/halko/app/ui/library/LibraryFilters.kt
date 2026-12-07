// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.resolutionBadge
import tv.halko.app.core.model.showStatusLabel
import tv.halko.app.data.catalog.CatalogStore

/** Watched state: unwatched includes titles started but not finished. */
enum class WatchedFilter(val label: String) { ANY("Any"), UNWATCHED("Unwatched"), IN_PROGRESS("In progress"), WATCHED("Watched") }

/** Picture quality: a resolution, or HDR of any kind. */
enum class QualityFilter(val label: String) { UHD("4K"), FHD("1080p"), HD("720p"), SD("SD"), HDR("HDR") }

enum class AddedFilter(val label: String, val days: Int) { WEEK("Last 7 days", 7), MONTH("Last 30 days", 30), QUARTER("Last 90 days", 90) }

/** For shows: still airing (returning, in production, upcoming) or finished (ended, cancelled). */
enum class StatusFilter(val label: String) { AIRING("Still airing"), ENDED("Ended") }

/** For films, by running time. */
enum class LengthFilter(val label: String) { SHORT("Under 90 min"), MEDIUM("90 min to 2 h"), LONG("Over 2 h") }

/** A library's filters, all read from the local catalogue. Every null (or Any) means "don't filter on this". */
@Serializable
data class LibraryFilters(
    val watched: WatchedFilter = WatchedFilter.ANY,
    val genre: String? = null,
    val decade: Int? = null,
    val ageRating: String? = null,
    val quality: QualityFilter? = null,
    val minRating: Int? = null,
    val added: AddedFilter? = null,
    val status: StatusFilter? = null,
    val length: LengthFilter? = null,
) {
    val any: Boolean get() = this != LibraryFilters()

    /** The one filter a server tab browsed live can apply itself. */
    val unwatchedOnly: Boolean get() = watched == WatchedFilter.UNWATCHED

    /**
     * The same rating written different ways ("au/MA15+", "MA 15+") is one choice. A remembered choice that no longer reads as a
     * rating filters nothing, rather than showing an empty library.
     */
    private fun ageRatingMatches(item: MediaItem): Boolean {
        val wanted = tv.halko.app.core.model.AgeRatings.facet(ageRating) ?: return true
        return tv.halko.app.core.model.AgeRatings.facet(item.contentRating).equals(wanted, ignoreCase = true)
    }

    fun matches(item: MediaItem, now: Long = System.currentTimeMillis()): Boolean =
        watchedMatches(item) &&
            (genre == null || item.genres.any { it.equals(genre, ignoreCase = true) }) &&
            (decade == null || item.year?.let(::decadeOf) == decade) &&
            ageRatingMatches(item) &&
            (quality == null || qualityOf(item, quality)) &&
            (minRating == null || (item.rating ?: 0.0) >= minRating) &&
            (added == null || item.addedAtEpochMs?.let { now - it <= added.days * DAY_MS } == true) &&
            (status == null || statusOf(item) == status) &&
            (length == null || item.watchState.durationMs?.let(::lengthOf) == length)

    private fun watchedMatches(item: MediaItem): Boolean {
        val w = item.watchState
        return when (watched) {
            WatchedFilter.ANY -> true
            WatchedFilter.UNWATCHED -> !w.watched
            WatchedFilter.IN_PROGRESS -> !w.watched && w.positionMs > 0
            WatchedFilter.WATCHED -> w.watched
        }
    }

    /** The chosen filters' values, for the Filters button: "None", or up to two values and how many more. */
    fun summary(): String {
        val values = listOfNotNull(
            watched.takeIf { it != WatchedFilter.ANY }?.label,
            genre,
            decade?.let { "${it}s" },
            ageRating,
            quality?.label,
            minRating?.let { "$it+" },
            added?.label,
            status?.label,
            length?.label,
        )
        if (values.isEmpty()) return "None"
        val shown = values.take(2).joinToString(", ")
        return if (values.size > 2) "$shown +${values.size - 2}" else shown
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val MINUTE_MS = 60_000L

        /** Offered minimum scores, out of 10. */
        val RATING_STEPS = listOf(9, 8, 7, 6, 5)

        fun decadeOf(year: Int): Int = year / 10 * 10

        fun decode(raw: String?): LibraryFilters =
            raw?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: LibraryFilters()

        fun qualityOf(item: MediaItem, quality: QualityFilter): Boolean =
            if (quality == QualityFilter.HDR) !item.hdr.isNullOrBlank() else resolutionOf(item) == quality

        /** QHD counts as 1080p: it's offered as a step between 1080p and 4K by few servers. */
        fun resolutionOf(item: MediaItem): QualityFilter? = when (resolutionBadge(item.resolution)) {
            "4K" -> QualityFilter.UHD
            "QHD", "FHD" -> QualityFilter.FHD
            "HD" -> QualityFilter.HD
            "SD" -> QualityFilter.SD
            else -> null
        }

        fun statusOf(item: MediaItem): StatusFilter? = when (showStatusLabel(item.showStatus)) {
            "Returning", "In production", "Upcoming" -> StatusFilter.AIRING
            "Ended", "Cancelled" -> StatusFilter.ENDED
            else -> null
        }

        fun lengthOf(durationMs: Long): LengthFilter = when {
            durationMs < 90 * MINUTE_MS -> LengthFilter.SHORT
            durationMs <= 120 * MINUTE_MS -> LengthFilter.MEDIUM
            else -> LengthFilter.LONG
        }
    }
}

/** Values the filters can take, drawn from what's actually in the library; a filter with nothing to offer is left out. */
data class LibraryFacets(
    val genres: List<String> = emptyList(),
    val decades: List<Int> = emptyList(),
    val rated: Boolean = false,
    /** Most common first. */
    val ageRatings: List<String> = emptyList(),
    /** Best first; HDR last when any title has it. */
    val qualities: List<QualityFilter> = emptyList(),
    val added: Boolean = false,
    val status: Boolean = false,
    val length: Boolean = false,
    /** Sorts that depend on a value some title here has. */
    val sorts: Set<LibrarySort> = emptySet(),
) {
    companion object {
        /**
         * Genre names differ in case between servers ("Sci-Fi" / "sci-fi"): each name once, in its most common
         * spelling, most common first. [counts] is how often each spelling appears.
         */
        fun commonSpellings(counts: Map<String, Int>): List<String> = counts.entries
            .groupBy { it.key.lowercase() }
            .map { (_, spellings) -> spellings.maxWith(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }).key to spellings.sumOf { it.value } }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .map { it.first }

        /** Each age rating once, however it is written, youngest audience first. */
        fun ageRatingChoices(ratings: List<String?>): List<String> =
            ratings.mapNotNull { tv.halko.app.core.model.AgeRatings.facet(it) }.distinctBy { it.lowercase() }
                .sortedWith(compareBy<String>({ tv.halko.app.core.model.AgeRatings.maturity(it) ?: Int.MAX_VALUE }, { it }))

        fun of(items: List<MediaItem>): LibraryFacets {
            fun common(values: List<String>) = commonSpellings(values.groupingBy { it }.eachCount())
            val decades = items.mapNotNull { it.year?.takeIf { y -> y > 1800 }?.let(LibraryFilters::decadeOf) }.distinct().sortedDescending()
            val resolutions = items.mapNotNull(LibraryFilters::resolutionOf).toSet()
            val qualities = QualityFilter.entries.filter { it in resolutions } +
                listOfNotNull(QualityFilter.HDR.takeIf { items.any { i -> !i.hdr.isNullOrBlank() } })
            return LibraryFacets(
                genres = common(items.flatMap { it.genres }),
                decades = decades,
                rated = items.any { it.rating != null },
                ageRatings = ageRatingChoices(items.map { it.contentRating }),
                qualities = qualities,
                added = items.any { it.addedAtEpochMs != null },
                status = items.any { LibraryFilters.statusOf(it) != null },
                length = items.any { it.type == MediaType.MOVIE && it.watchState.durationMs != null },
                sorts = LibrarySort.entries.filter { sort -> sort.has?.let(items::any) == true }.toSet(),
            )
        }
    }
}

/** A–Z jump bar: "#" for titles starting with a digit or symbol, then A–Z. Articles are ignored ("The Matrix" is M). */
object JumpLetters {
    const val OTHER = '#'
    val ALL: List<Char> = listOf(OTHER) + ('A'..'Z')

    fun of(title: String): Char {
        val first = CatalogStore.sortTitle(title).firstOrNull()?.uppercaseChar() ?: return OTHER
        return if (first in 'A'..'Z') first else OTHER
    }

    /** Index of the first item at or after [letter] in a title-sorted list; null when the list is empty. */
    fun indexOf(items: List<MediaItem>, letter: Char): Int? {
        if (items.isEmpty()) return null
        val target = ALL.indexOf(letter)
        val i = items.indexOfFirst { ALL.indexOf(of(it.title)) >= target }
        return if (i >= 0) i else items.lastIndex
    }

    /** Letters that have at least one title, so the bar can dim the rest. */
    fun present(items: List<MediaItem>): Set<Char> = items.mapTo(HashSet()) { of(it.title) }
}
