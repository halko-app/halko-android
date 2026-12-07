// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import tv.halko.app.data.discover.ServiceChoice
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.StreamingService

/**
 * How many whole posters fit beside the service card in a row [rowWidth] wide (inside the page margins), each
 * poster after a [gap]. Never less than one. All in dp.
 */
fun titlesThatFit(rowWidth: Float, cardWidth: Float, posterWidth: Float, gap: Float): Int =
    ((rowWidth - cardWidth) / (posterWidth + gap)).toInt().coerceAtLeast(1)

/** How many cards [cardWidth] wide, with a [gap] between them, fit on a line [rowWidth] wide. At least one. */
fun cardsPerLine(rowWidth: Float, cardWidth: Float, gap: Float): Int =
    ((rowWidth + gap) / (cardWidth + gap)).toInt().coerceAtLeast(1)

/**
 * The [count] titles a service's row shows: in TMDB's order, without the ones a server has ([owned], by [key]) when
 * [hideOwned] is on, so the next ones take their place and the row stays full.
 */
fun rowTitles(titles: List<DiscoverTitle>, owned: Set<String>, hideOwned: Boolean, count: Int): List<DiscoverTitle> =
    titles.asSequence().filter { !hideOwned || it.key() !in owned }.take(count).toList()

/** The viewer's services, in their order, and the rest. */
data class ServicesSplit(val mine: List<StreamingService>, val more: List<StreamingService>)

fun splitServices(choices: List<ServiceChoice>): ServicesSplit =
    ServicesSplit(choices.filter { it.shown }.map { it.service }, choices.filterNot { it.shown }.map { it.service })

/**
 * Whether the side menu offers Services: with a TMDB key and at least one chosen service. Nothing saved means the
 * well-known services are chosen; a saved list counts when any entry isn't hidden ("!").
 */
fun servicesInMenu(tmdbKey: Boolean, savedServices: String?): Boolean {
    if (!tmdbKey) return false
    if (savedServices.isNullOrBlank()) return true
    return savedServices.split(',').any { it.isNotBlank() && !it.trim().startsWith("!") }
}
