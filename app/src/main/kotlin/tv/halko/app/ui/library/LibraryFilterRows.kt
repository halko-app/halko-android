// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

/** One value a filter can take, and the filters picking it gives. */
data class FilterOption(val label: String, val selected: Boolean, val filters: LibraryFilters)

/** One filter in the Filters panel: its name, its current value and the values it can take. */
data class FilterRow(val label: String, val value: String, val options: List<FilterOption>)

/**
 * The Filters panel's rows, shared by the TV and the phone: only filters the library has values for (or that are
 * already set), in a fixed order. A tab browsed live can only ask its server for unwatched titles.
 */
object LibraryFilterRows {
    fun of(state: LibraryUiState): List<FilterRow> {
        val f = state.filters
        val facets = state.facets
        val watched = if (state.canFilter) WatchedFilter.entries else listOf(WatchedFilter.ANY, WatchedFilter.UNWATCHED)
        val rows = mutableListOf(
            FilterRow("Watched", f.watched.label, watched.map { FilterOption(it.label, f.watched == it, f.copy(watched = it)) }),
        )
        if (!state.canFilter) return rows

        /** A row offering "Any …" then [values], when there are values or one is chosen. */
        fun <T> row(label: String, any: String, current: T?, values: List<T>, name: (T) -> String, set: (T?) -> LibraryFilters) {
            if (values.isEmpty() && current == null) return
            val all = if (current != null && current !in values) values + current else values
            rows += FilterRow(
                label,
                current?.let(name) ?: "Any",
                listOf(FilterOption(any, current == null, set(null))) + all.map { FilterOption(name(it), it == current, set(it)) },
            )
        }
        row("Genre", "Any genre", f.genre, facets.genres, { it }) { f.copy(genre = it) }
        row("Decade", "Any decade", f.decade, facets.decades, { "${it}s" }) { f.copy(decade = it) }
        row("Age rating", "Any age rating", f.ageRating, facets.ageRatings, { it }) { f.copy(ageRating = it) }
        row("Quality", "Any quality", f.quality, facets.qualities, { it.label }) { f.copy(quality = it) }
        row("Score", "Any score", f.minRating, if (facets.rated) LibraryFilters.RATING_STEPS else emptyList(), { "$it+" }) { f.copy(minRating = it) }
        row("Added", "Any time", f.added, if (facets.added) AddedFilter.entries else emptyList(), { it.label }) { f.copy(added = it) }
        row("Status", "Any status", f.status, if (facets.status) StatusFilter.entries else emptyList(), { it.label }) { f.copy(status = it) }
        row("Length", "Any length", f.length, if (facets.length) LengthFilter.entries else emptyList(), { it.label }) { f.copy(length = it) }
        return rows
    }
}
