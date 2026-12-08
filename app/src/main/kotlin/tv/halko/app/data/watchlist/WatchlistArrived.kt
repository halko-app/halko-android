// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType

/**
 * Which watchlist titles have reached one of the viewer's servers, without Android. The server copies come from the
 * catalogue's id index (only libraries the profile can see), matched to the list by TMDB, IMDb or TVDB id.
 *
 * A title "arrives" when its first server copy was added after the title went on the list, and recently, so a title
 * already on a server when it was added (or found in a library turned on later) sets nothing off. A copy without an
 * added date can't say when it came, so it counts as having always been there.
 *
 * Shows count once, when the show itself first reaches a server: a new season or episode of a show already there is
 * left to Continue watching and the server's own rows.
 */
object WatchlistArrived {
    /** How long after reaching a server a title still counts as news. */
    const val RECENT_DAYS = 30L
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /**
     * [entry] reached a server at [at] (epoch ms); [copy] is the one to open (the first server in priority order).
     * [title] is the list's name for it, or the server's when the list has none (a title brought in by a service).
     */
    data class Arrival(val entry: WatchlistEntry, val copy: MediaRef, val at: Long, val title: String)

    /** A card for the launcher: [entry] as [title], opening [copy] when a server has it, else its title page. */
    data class Card(val entry: WatchlistEntry, val title: String, val copy: MediaRef?)

    /**
     * For each film or show on the list that a server has: when it first got there and the copy to open. [copies] are
     * in the servers' priority order. Titles with no copy, or a copy without an added date, are left out.
     */
    fun arrivals(entries: List<WatchlistEntry>, copies: List<MediaItem>): List<Arrival> = entries.mapNotNull { entry ->
        if (entry.type != MediaType.MOVIE && entry.type != MediaType.SHOW) return@mapNotNull null
        val matching = copies.filter { it.type == entry.type && entry.ids.matches(it.externalIds) }
        if (matching.isEmpty()) return@mapNotNull null
        val dates = matching.map { it.addedAtEpochMs ?: return@mapNotNull null }
        Arrival(entry, matching.first().ref, dates.min(), entry.title ?: matching.first().title)
    }

    /** Reached a server after it was added to the list, within [RECENT_DAYS] of [now]. */
    fun isNew(a: Arrival, now: Long): Boolean = a.at > a.entry.addedAt && a.at <= now && a.at >= now - RECENT_DAYS * DAY_MS

    /** New arrivals the viewer hasn't been told about, earliest first. */
    fun toTell(arrivals: List<Arrival>, now: Long): List<Arrival> =
        arrivals.filter { !it.entry.arrivedNoted && isNew(it, now) }.sortedBy { it.at }

    /**
     * [data] with [told]'s titles marked as told. Being on a server is better news than being out, so an "out now" note
     * not yet given for them is dropped too.
     */
    fun told(data: WatchlistData, told: List<WatchlistEntry>): WatchlistData =
        data.copy(entries = data.entries.map { e -> if (told.any { it.sameAs(e.type, e.ids) }) e.copy(arrivedNoted = true, outNoted = true) else e })

    /**
     * Launcher cards: new arrivals first (newest first), then titles just out ([out], newest date first), at most
     * [WatchlistOut.CARDS]. A card for a title a server has opens the server's copy.
     */
    fun cards(arrivals: List<Arrival>, out: List<WatchlistEntry>, now: Long): List<Card> {
        val fresh = arrivals.filter { isNew(it, now) }.sortedByDescending { it.at }.map { Card(it.entry, it.title, it.copy) }
        val rest = out.filter { e -> e.title != null && fresh.none { it.entry.sameAs(e.type, e.ids) } }
            .map { e -> Card(e, e.title!!, arrivals.firstOrNull { it.entry.sameAs(e.type, e.ids) }?.copy) }
        return (fresh + rest).take(WatchlistOut.CARDS)
    }

    /**
     * A short fingerprint of what the launcher's row shows for [cards] (each card's kind, id, added date, name, picture and
     * link, in order), so the row is written again only when it would look different. Bookkeeping the row can't show
     * (what was told, which services hold the title) isn't part of it.
     */
    fun signature(cards: List<Card>): String {
        val text = cards.joinToString("\n") { c ->
            val e = c.entry
            val link = c.copy?.let { "item/${it.source.value}/${it.itemId}" } ?: e.tmdb?.let { "title/${e.type.name}/$it" }.orEmpty()
            listOf(e.type.name, (e.tmdb ?: e.imdb ?: e.tvdb)?.toString().orEmpty(), e.addedAt.toString(), c.title, e.poster.orEmpty(), link)
                .joinToString("\u0001")
        }
        return java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** "From your watchlist, ready to watch: Dune", "…: A and B", "…: A, B and 3 more". */
    fun message(names: List<String>): String {
        val shown = when (names.size) {
            0 -> return "Titles on your watchlist are ready to watch"
            1 -> names[0]
            2 -> "${names[0]} and ${names[1]}"
            3 -> "${names[0]}, ${names[1]} and ${names[2]}"
            else -> "${names[0]}, ${names[1]} and ${names.size - 2} more"
        }
        return "From your watchlist, ready to watch: $shown"
    }
}
