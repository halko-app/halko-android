// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import android.content.Context
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.Rating

/**
 * A library's sorts, in menu order, each with its usual direction (A–Z, newest, latest added, best, longest, highest,
 * most first). [live] when a server can sort that way itself, for tabs not yet in the catalogue. A sort with [has] is
 * offered only in a tab where some title has the value.
 */
enum class LibrarySort(val label: String, val live: Boolean = true, val has: ((MediaItem) -> Boolean)? = null) {
    TITLE("A–Z"),
    YEAR("Year"),
    ADDED("Recently added"),
    RATING("Rating"),
    CRITIC("Critic score", live = false, has = { it.criticScore != null }),
    RUNTIME("Runtime", live = false),
    BITRATE("Bitrate", live = false, has = { it.bitrateKbps != null }),
    UNWATCHED("Unwatched episodes", live = false, has = { it.episodesLeft != null }),
    RANDOM("Random", live = false),
}

/** The critics' percentage, where a server gives one. */
val MediaItem.criticScore: Float? get() = ratings.firstOrNull { it.source == Rating.Source.RT_CRITIC }?.value

/** Episodes still to watch in a show that isn't finished. */
val MediaItem.episodesLeft: Int? get() = unwatchedCount.takeIf { !watchState.watched }

/** A sort and whether it's turned round. Choosing the current sort again turns it round (Random shuffles again). */
data class SortChoice(val sort: LibrarySort, val reversed: Boolean = false) {
    val label: String get() = when (sort) {
        LibrarySort.TITLE -> if (reversed) "Z–A" else "A–Z"
        LibrarySort.YEAR -> if (reversed) "Oldest first" else "Newest first"
        LibrarySort.ADDED -> if (reversed) "Added longest ago" else "Recently added"
        LibrarySort.RATING -> if (reversed) "Lowest rated" else "Highest rated"
        LibrarySort.CRITIC -> if (reversed) "Worst reviewed" else "Best reviewed"
        LibrarySort.RUNTIME -> if (reversed) "Shortest first" else "Longest first"
        LibrarySort.BITRATE -> if (reversed) "Lowest bitrate" else "Highest bitrate"
        LibrarySort.UNWATCHED -> if (reversed) "Fewest unwatched" else "Most unwatched"
        LibrarySort.RANDOM -> "Random"
    }

    fun choose(next: LibrarySort): SortChoice = when {
        next != sort -> SortChoice(next)
        next == LibrarySort.RANDOM -> this
        else -> copy(reversed = !reversed)
    }

    fun encode(): String = if (reversed) "${sort.name}:reversed" else sort.name

    companion object {
        fun decode(raw: String?): SortChoice? {
            val name = raw?.substringBefore(':') ?: return null
            val sort = runCatching { LibrarySort.valueOf(name) }.getOrNull() ?: return null
            return SortChoice(sort, reversed = raw.endsWith(":reversed"))
        }
    }
}

/** The sort and filters chosen for each library tab, kept between sessions. New tabs start newest release first. */
interface SortMemory {
    operator fun get(key: String): SortChoice
    operator fun set(key: String, sort: SortChoice)
    fun filters(key: String): LibraryFilters
    fun setFilters(key: String, filters: LibraryFilters)

    companion object {
        val DEFAULT = SortChoice(LibrarySort.YEAR)
    }
}

class PrefsSortMemory(context: Context) : SortMemory {
    private val prefs = context.getSharedPreferences("library_sort", Context.MODE_PRIVATE)
    private val filterPrefs = context.getSharedPreferences("library_filters", Context.MODE_PRIVATE)

    override fun get(key: String): SortChoice = SortChoice.decode(prefs.getString(key, null)) ?: SortMemory.DEFAULT

    override fun set(key: String, sort: SortChoice) {
        prefs.edit().putString(key, sort.encode()).apply()
    }

    override fun filters(key: String): LibraryFilters = LibraryFilters.decode(filterPrefs.getString(key, null))

    override fun setFilters(key: String, filters: LibraryFilters) {
        filterPrefs.edit().apply { if (filters.any) putString(key, filters.encode()) else remove(key) }.apply()
    }
}

/** For tests and previews: remembers for the life of the object. */
class InMemorySortMemory : SortMemory {
    private val sorts = HashMap<String, SortChoice>()
    private val filters = HashMap<String, LibraryFilters>()
    override fun get(key: String) = sorts[key] ?: SortMemory.DEFAULT
    override fun set(key: String, sort: SortChoice) {
        sorts[key] = sort
    }
    override fun filters(key: String) = filters[key] ?: LibraryFilters()
    override fun setFilters(key: String, filters: LibraryFilters) {
        this.filters[key] = filters
    }
}
