// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import tv.halko.app.core.model.MediaType
import tv.halko.app.discover.BoxOffice
import tv.halko.app.discover.DiscoverTitle

/** How a cast member's credits are ordered. The money sorts need each film's figures from TMDB first. */
enum class CreditSort(val label: String, val needsMoney: Boolean = false) {
    POPULAR("Most popular"),
    NEWEST("Newest"),
    OLDEST("Oldest"),
    RATING("Highest rated"),
    BOX_OFFICE("Box office", needsMoney = true),
    PROFIT("Profit", needsMoney = true),
}

object PersonCredits {
    /** Films looked up for box office at most: the most popular ones, so a long career doesn't mean hundreds of calls. */
    const val MONEY_LOOKUPS = 60

    /** Not out yet: a release date after [today] ("2026-12-08"). */
    fun isUpcoming(title: DiscoverTitle, today: String): Boolean = title.released.let { it != null && it > today }

    /** What's coming, soonest first. */
    fun upcoming(credits: List<DiscoverTitle>, today: String): List<DiscoverTitle> =
        credits.filter { isUpcoming(it, today) }.sortedBy { it.released }

    /** What's out (or has no date), in [sort]'s order; titles without the figure a sort needs come last, by popularity. */
    fun sorted(credits: List<DiscoverTitle>, sort: CreditSort, money: Map<Long, BoxOffice>, today: String): List<DiscoverTitle> {
        val out = credits.filterNot { isUpcoming(it, today) }
        val byPopularity = compareByDescending<DiscoverTitle> { it.popularity ?: 0.0 }
        fun <T : Comparable<T>> known(value: (DiscoverTitle) -> T?, descending: Boolean): List<DiscoverTitle> {
            val (have, lack) = out.partition { value(it) != null }
            val ordered = if (descending) have.sortedByDescending { value(it)!! } else have.sortedBy { value(it)!! }
            return ordered + lack.sortedWith(byPopularity)
        }
        return when (sort) {
            CreditSort.POPULAR -> out.sortedWith(byPopularity)
            CreditSort.NEWEST -> known({ it.released }, descending = true)
            CreditSort.OLDEST -> known({ it.released }, descending = false)
            CreditSort.RATING -> known({ it.rating }, descending = true)
            CreditSort.BOX_OFFICE -> known({ t -> money[t.tmdbId]?.revenue?.takeIf { t.type == MediaType.MOVIE } }, descending = true)
            CreditSort.PROFIT -> known({ t -> money[t.tmdbId]?.profit?.takeIf { t.type == MediaType.MOVIE } }, descending = true)
        }
    }

    /** The films to look up for a money sort: the most popular first, at most [MONEY_LOOKUPS]. */
    fun moneyLookups(credits: List<DiscoverTitle>, today: String): List<Long> =
        credits.filter { it.type == MediaType.MOVIE && !isUpcoming(it, today) }
            .sortedByDescending { it.popularity ?: 0.0 }
            .take(MONEY_LOOKUPS)
            .map { it.tmdbId }

    /** "Box office $1.2B", "Profit −$40M": the figure a money sort shows under a poster; null when unknown. */
    fun moneyLabel(sort: CreditSort, figures: BoxOffice?): String? {
        val value = when (sort) {
            CreditSort.BOX_OFFICE -> figures?.revenue
            CreditSort.PROFIT -> figures?.profit
            else -> null
        } ?: return null
        return dollars(value)
    }

    /** "$1.2B", "$350M", "$900K", "−$40M". */
    fun dollars(value: Long): String {
        val sign = if (value < 0) "−" else ""
        val a = kotlin.math.abs(value).toDouble()
        val text = when {
            a >= 1e9 -> "%.1fB".format(java.util.Locale.ROOT, a / 1e9)
            a >= 1e6 -> "%.0fM".format(java.util.Locale.ROOT, a / 1e6)
            a >= 1e3 -> "%.0fK".format(java.util.Locale.ROOT, a / 1e3)
            else -> "%.0f".format(java.util.Locale.ROOT, a)
        }
        return "$sign$$text"
    }

    /** "Due 14 May 2027", "Due 2027": when an upcoming title comes out. */
    fun dueLabel(released: String?): String? {
        released ?: return null
        val date = runCatching { java.time.LocalDate.parse(released) }.getOrNull() ?: return released.take(4).let { "Due $it" }
        return "Due " + date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK))
    }
}
