// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import tv.halko.app.data.discover.ServiceChoice
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.StreamingService
import tv.halko.app.discover.TmdbClient

/**
 * How many whole posters fit beside the service card in a row [rowWidth] wide (inside the page margins), each
 * poster after a [gap]. Never less than one. All in dp.
 */
fun titlesThatFit(rowWidth: Float, cardWidth: Float, posterWidth: Float, gap: Float): Int =
    ((rowWidth - cardWidth + FIT_SLACK) / (posterWidth + gap)).toInt().coerceAtLeast(1)

/** How many cards [cardWidth] wide, with a [gap] between them, fit on a line [rowWidth] wide. At least one. */
fun cardsPerLine(rowWidth: Float, cardWidth: Float, gap: Float): Int =
    ((rowWidth + gap + FIT_SLACK) / (cardWidth + gap)).toInt().coerceAtLeast(1)

/**
 * Rounding room, in dp: a poster width is the row's width shared out, so a row that fits exactly can come out a
 * hair short in floating point. Far too small to show part of a poster.
 */
private const val FIT_SLACK = 0.01f

/**
 * The [count] titles a service's row shows: in TMDB's order, without the ones a server has ([owned], by [key]) when
 * [hideOwned] is on, so the next ones take their place and the row stays full.
 */
fun rowTitles(titles: List<DiscoverTitle>, owned: Set<String>, hideOwned: Boolean, count: Int): List<DiscoverTitle> =
    titles.asSequence().filter { !hideOwned || it.key() !in owned }.take(count).toList()

/**
 * The viewer's services, in their order, and the rest: streaming subscriptions not chosen, most popular first
 * (see [TmdbClient.moreServices]). The viewer's own are never left out.
 */
data class ServicesSplit(val mine: List<StreamingService>, val more: List<StreamingService>)

fun splitServices(choices: List<ServiceChoice>, inRows: (Int) -> Boolean = { true }): ServicesSplit {
    // A chosen service with its row switched off is still one card away, among the others.
    val rowed = choices.filter { it.shown && inRows(it.service.id) }
    val rest = choices.filterNot { it in rowed }
    return ServicesSplit(
        mine = rowed.map { it.service },
        more = TmdbClient.moreServices(rest.map { it.service }, choices.map { it.service }),
    )
}

/**
 * [choices] with the service [serviceId] moved [delta] places among the services that have a row on the Services page
 * (those [inRows] says yes to, and shown), stopping at either end. The others keep their places in the saved order, so
 * moving a row never changes where a hidden service or one without a row sits.
 */
fun withRowMoved(choices: List<ServiceChoice>, serviceId: Int, delta: Int, inRows: (Int) -> Boolean = { true }): List<ServiceChoice> {
    val slots = choices.indices.filter { choices[it].shown && inRows(choices[it].service.id) }
    val rowed = slots.map { choices[it] }.toMutableList()
    val from = rowed.indexOfFirst { it.service.id == serviceId }
    if (from < 0) return choices
    val to = (from + delta).coerceIn(0, rowed.lastIndex)
    if (to == from) return choices
    rowed.add(to, rowed.removeAt(from))
    return choices.toMutableList().apply { slots.forEachIndexed { i, slot -> this[slot] = rowed[i] } }
}

/**
 * Whether the side menu offers Services: with a TMDB key and at least one chosen service. Nothing saved means the
 * well-known services are chosen; a saved list counts when any entry isn't hidden ("!").
 */
fun servicesInMenu(tmdbKey: Boolean, savedServices: String?): Boolean {
    if (!tmdbKey) return false
    if (savedServices.isNullOrBlank()) return true
    return savedServices.split(',').any { it.isNotBlank() && !it.trim().startsWith("!") }
}
