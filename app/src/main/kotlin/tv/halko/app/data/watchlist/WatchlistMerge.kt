// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.watchlist

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaType
import tv.halko.app.provider.SyncIdentity

/**
 * One title on Halko's own watchlist. [title], [year] and [poster] let the page draw without a request; [released] is
 * when it can be watched at home (or, without that, in cinemas or its first episode), when known.
 */
@Serializable
data class WatchlistEntry(
    val type: MediaType,
    val tmdb: Long? = null,
    val imdb: String? = null,
    val tvdb: Long? = null,
    val title: String? = null,
    val year: Int? = null,
    val poster: String? = null,
    val addedAt: Long,
    /** "2027-05-14"; null until looked up, or when TMDB has no date. */
    val released: String? = null,
    /** When TMDB was last asked about this title (epoch ms), whatever it answered; 0 never. */
    val checkedAt: Long = 0,
    /** The services whose last good reply held this title. */
    val seenOn: Set<String> = emptySet(),
    /** Services still owed this title (an add that hasn't reached them yet). */
    val pending: Set<String> = emptySet(),
    /** The viewer has been told it came out ([WatchlistOut]). */
    val outNoted: Boolean = false,
    /** A server's copy was seen not yet watched, so watching it later takes it off ([WatchlistLeave]). */
    val seenUnwatched: Boolean = false,
    /** The viewer has been told it reached one of their servers ([WatchlistArrived]). */
    val arrivedNoted: Boolean = false,
) {
    val ids: ExternalIds get() = ExternalIds(imdb = imdb, tmdb = tmdb, tvdb = tvdb)
    val identity: SyncIdentity get() = SyncIdentity(type, ids)

    fun sameAs(type: MediaType, ids: ExternalIds): Boolean = this.type == type && this.ids.matches(ids)
}

/**
 * A title taken off the list. It is kept until the title is added again, in Halko or on a service that was seen without
 * it, so an older copy on a service never brings it back; only the newest [WatchlistMerge.REMOVALS_CAP] are kept.
 */
@Serializable
data class WatchlistRemoval(
    val type: MediaType,
    val tmdb: Long? = null,
    val imdb: String? = null,
    val tvdb: Long? = null,
    val removedAt: Long,
    /** Services still owed the removal. */
    val owed: Set<String> = emptySet(),
    /** Services seen without the title since it was removed: if one lists it again, it was added there again. */
    val goneFrom: Set<String> = emptySet(),
) {
    val ids: ExternalIds get() = ExternalIds(imdb = imdb, tmdb = tmdb, tvdb = tvdb)

    fun sameAs(type: MediaType, ids: ExternalIds): Boolean = this.type == type && this.ids.matches(ids)
}

/** A profile's whole watchlist: the titles, newest first, and the removals, oldest first. */
@Serializable
data class WatchlistData(
    val entries: List<WatchlistEntry> = emptyList(),
    val removals: List<WatchlistRemoval> = emptyList(),
) {
    fun find(type: MediaType, ids: ExternalIds): WatchlistEntry? = entries.firstOrNull { it.sameAs(type, ids) }

    fun contains(type: MediaType, ids: ExternalIds): Boolean = find(type, ids) != null
}

/**
 * The watchlist's rules, without Android: Halko's list is the one that counts, and the sync services mirror it both
 * ways. What the viewer did in Halko since a service was last read wins; a failed or suspiciously empty reply changes
 * nothing.
 */
object WatchlistMerge {
    const val CAP = 500

    /** Removals kept; past this the oldest is forgotten, and a service still holding it could bring it back. */
    const val REMOVALS_CAP = 2000

    /** A reply this many titles short of what was there, and empty, is taken as a failure, not as everything removed. */
    const val EMPTY_REPLY_DOUBT = 5

    /** Adds [entry] (or refreshes its details) and owes it to [services]. Newest first, at most [CAP]. */
    fun add(data: WatchlistData, entry: WatchlistEntry, services: Set<String>): WatchlistData {
        val existing = data.find(entry.type, entry.ids)
        val merged = existing?.copy(
            tmdb = existing.tmdb ?: entry.tmdb,
            imdb = existing.imdb ?: entry.imdb,
            tvdb = existing.tvdb ?: entry.tvdb,
            title = entry.title ?: existing.title,
            year = entry.year ?: existing.year,
            poster = entry.poster ?: existing.poster,
            pending = existing.pending + (services - existing.seenOn),
        ) ?: entry.copy(pending = services)
        val rest = data.entries.filterNot { it.sameAs(entry.type, entry.ids) }
        return data.copy(
            entries = (listOf(merged) + rest).take(CAP),
            removals = data.removals.filterNot { it.sameAs(entry.type, entry.ids) },
        )
    }

    /** Takes the title off and owes the removal to [services]. */
    fun remove(data: WatchlistData, type: MediaType, ids: ExternalIds, services: Set<String>, now: Long): WatchlistData {
        val gone = data.find(type, ids) ?: return data
        val removal = WatchlistRemoval(type, gone.tmdb, gone.imdb, gone.tvdb, removedAt = now, owed = services)
        return data.copy(
            entries = data.entries - gone,
            removals = (data.removals.filterNot { it.sameAs(type, ids) } + removal).takeLast(REMOVALS_CAP),
        )
    }

    /** [service] now has (or no longer has, for a removal) the title: nothing more is owed to it. */
    fun delivered(data: WatchlistData, service: String, type: MediaType, ids: ExternalIds, added: Boolean): WatchlistData =
        if (added) {
            data.copy(entries = data.entries.map { if (it.sameAs(type, ids)) it.copy(pending = it.pending - service, seenOn = it.seenOn + service) else it })
        } else {
            data.copy(removals = data.removals.map { if (it.sameAs(type, ids)) it.copy(owed = it.owed - service) else it })
        }

    /** [service] can't hold the title at all: it is no longer owed there, and not counted as seen there either. */
    fun unsupported(data: WatchlistData, service: String, type: MediaType, ids: ExternalIds, added: Boolean): WatchlistData =
        if (added) {
            data.copy(entries = data.entries.map { if (it.sameAs(type, ids)) it.copy(pending = it.pending - service) else it })
        } else {
            data.copy(removals = data.removals.map { if (it.sameAs(type, ids)) it.copy(owed = it.owed - service) else it })
        }

    /**
     * Forgets everything known about [service]: what was seen there and what it is owed. For a new sign-in, which may be
     * to another account, so the first reply is read as a first connection and nothing is taken as removed.
     */
    fun forget(data: WatchlistData, service: String): WatchlistData = WatchlistData(
        entries = data.entries.map { it.copy(seenOn = it.seenOn - service, pending = it.pending - service) },
        removals = data.removals.map { it.copy(owed = it.owed - service, goneFrom = it.goneFrom - service) },
    )

    /**
     * Joins a reply from [service] ([reply], null when it failed). Titles there and not here come here unless removed
     * in Halko; titles Halko last saw there and missing now were removed there, so they go here too, unless something
     * still holds them (another service or an add not yet sent).
     */
    fun read(data: WatchlistData, service: String, reply: List<SyncIdentity>?, now: Long): WatchlistData {
        if (reply == null) return data
        val seenThere = data.entries.count { service in it.seenOn }
        if (reply.isEmpty() && seenThere > EMPTY_REPLY_DOUBT) return data
        val listed = reply.filter { it.type == MediaType.MOVIE || it.type == MediaType.SHOW }
        fun inReply(e: WatchlistEntry) = listed.firstOrNull { e.sameAs(it.type, it.ids) }

        var entries = data.entries.mapNotNull { e ->
            val there = inReply(e)
            when {
                // An ID the entry lacked is filled in, so a title first known only by one ID can be looked up later.
                there != null -> e.copy(
                    tmdb = e.tmdb ?: there.ids.tmdb,
                    imdb = e.imdb ?: there.ids.imdb,
                    tvdb = e.tvdb ?: there.ids.tvdb,
                    seenOn = e.seenOn + service,
                    pending = e.pending - service,
                )
                service in e.seenOn && service !in e.pending && (e.seenOn - service).isEmpty() && e.pending.isEmpty() -> null
                service in e.seenOn -> e.copy(seenOn = e.seenOn - service)
                else -> e
            }
        }
        // Filled-in IDs can show two entries were one title: they become one, keeping what each knew.
        entries = entries.fold(ArrayList<WatchlistEntry>()) { kept, e ->
            val i = kept.indexOfFirst { it.sameAs(e.type, e.ids) }
            if (i < 0) kept += e
            else kept[i] = kept[i].let { k ->
                // The release date and when it was checked come from the same entry: the one checked last.
                val dated = if (e.checkedAt > k.checkedAt) e else k
                val seenOn = k.seenOn + e.seenOn
                k.copy(
                    tmdb = k.tmdb ?: e.tmdb, imdb = k.imdb ?: e.imdb, tvdb = k.tvdb ?: e.tvdb,
                    title = k.title ?: e.title, year = k.year ?: e.year, poster = k.poster ?: e.poster,
                    released = dated.released ?: k.released ?: e.released, checkedAt = dated.checkedAt,
                    seenOn = seenOn, pending = (k.pending + e.pending) - seenOn,
                    outNoted = k.outNoted || e.outNoted, arrivedNoted = k.arrivedNoted || e.arrivedNoted,
                    seenUnwatched = k.seenUnwatched || e.seenUnwatched,
                )
            }
            kept
        }
        val removed = data.entries.filter { e -> entries.none { it === e || it.sameAs(e.type, e.ids) } }
        // A removed title listed again by a service that was seen without it was added there again: it comes back.
        val addedAgain = data.removals.filter { r -> service in r.goneFrom && listed.any { r.sameAs(it.type, it.ids) } }
        val holding = data.removals - addedAgain.toSet()
        val newcomers = listed.filter { id ->
            entries.none { it.sameAs(id.type, id.ids) } &&
                holding.none { it.sameAs(id.type, id.ids) } &&
                removed.none { it.sameAs(id.type, id.ids) }
        }.map { id ->
            WatchlistEntry(type = id.type, tmdb = id.ids.tmdb, imdb = id.ids.imdb, tvdb = id.ids.tvdb, addedAt = now, seenOn = setOf(service))
        }
        entries = (entries + newcomers).take(CAP)
        // A removal the service still lists stays owed; one it no longer lists is done there.
        val removals = holding.map { r ->
            if (listed.any { r.sameAs(it.type, it.ids) }) r else r.copy(owed = r.owed - service, goneFrom = r.goneFrom + service)
        }
        return WatchlistData(entries, removals)
    }

    /** What [service] is still owed: titles to add and titles to remove. */
    fun owed(data: WatchlistData, service: String): Pair<List<SyncIdentity>, List<SyncIdentity>> =
        data.entries.filter { service in it.pending }.map { it.identity } to
            data.removals.filter { service in it.owed }.map { SyncIdentity(it.type, it.ids) }
}
