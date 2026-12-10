// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.Notice
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.core.model.NoticeTarget

/** A notice as Halko keeps it: where it came from ([origin], a server's id) and when Halko first saw it. */
@Serializable
data class StoredNotice(val origin: String, val notice: Notice, val arrivedAt: Long) {
    val key: Pair<String, String> get() = origin to notice.id
}

/** One profile's notifications. */
@Serializable
data class NoticeData(
    /** Newest first. */
    val items: List<StoredNotice> = emptyList(),
    /** Read in Halko and not yet told to the server, by origin. */
    val unsent: Map<String, Set<String>> = emptyMap(),
    /** Removed in Halko: kept out while the server still lists them, by origin. */
    val removed: Map<String, Set<String>> = emptyMap(),
    /** When the list was last opened: anything that arrived after it, unread, is new. */
    val openedAt: Long = 0,
    /** What was last seen of the profile's Seerr requests when there could be one Seerr; read once, into [seerrWatches]. */
    val seerr: SeerrWatch? = null,
    /** What was last seen of the profile's requests on each Seerr, one watch per Seerr address. */
    val seerrWatches: List<SeerrWatch> = emptyList(),
) {
    /** The watch kept for the Seerr at [server]; null before its first read. */
    fun seerrWatch(server: String): SeerrWatch? =
        seerrWatches.firstOrNull { it.server == server } ?: seerr?.takeIf { it.server == server }

    /** The list as shown: one row for one title told ready by more than one place. */
    val rows: List<NoticeRow> by lazy { NoticeRow.of(items) }

    /** Unread rows that arrived since the list was last opened: they light the dot. */
    val newCount: Int get() = rows.count { !it.notice.read && it.arrivedAt > openedAt }
}

/**
 * One row of the list: notices that tell the same thing (a title is ready, from a request, a watchlist or both), the
 * first to arrive setting the time. Reading or removing the row does it to each.
 */
data class NoticeRow(val items: List<StoredNotice>) {
    // The words that say most; on a tie a server's notice, which names where the title is.
    private val lead: StoredNotice = items.minWith(
        compareBy({ READY_KINDS.indexOf(it.notice.kind).let { i -> if (i < 0) READY_KINDS.size else i } }, { it.origin == NoticeMerge.SEERR }),
    )

    /** Where it came from, for its logo and name: the notice whose words are shown. */
    val origin: String get() = lead.origin
    val key: Pair<String, String> get() = lead.key
    val arrivedAt: Long = items.minOf { it.arrivedAt }

    /** What is shown: read once any of them is, opening a server's copy where one of them names it. */
    val notice: Notice = lead.notice.copy(
        atEpochMs = items.minOf { it.notice.atEpochMs },
        read = items.any { it.notice.read },
        opens = items.firstNotNullOfOrNull { it.notice.opens as? NoticeTarget.Item } ?: lead.notice.opens,
    )

    companion object {
        /** The kinds told as one, the one whose words say most first. */
        private val READY_KINDS = listOf(NoticeKind.REQUEST_READY, NoticeKind.REQUEST_READY_TOLD, NoticeKind.WATCHLIST_READY)

        /** The same title ready again after this long is news again. */
        const val TOGETHER_MS = 7L * 24 * 60 * 60_000

        /** [items] (newest first) as rows, newest first. */
        fun of(items: List<StoredNotice>): List<NoticeRow> {
            val groups = mutableListOf<MutableList<StoredNotice>>()
            for (item in items.sortedBy { it.notice.atEpochMs }) {
                val about = item.notice.about?.takeIf { item.notice.kind in READY_KINDS }
                val group = about?.let { a ->
                    groups.firstOrNull { g ->
                        val first = g.first().notice
                        first.kind in READY_KINDS && first.about == a && item.notice.atEpochMs - first.atEpochMs <= TOGETHER_MS
                    }
                }
                if (group != null) group += item else groups += mutableListOf(item)
            }
            return groups.map { NoticeRow(it) }.sortedByDescending { it.notice.atEpochMs }
        }
    }
}

/**
 * The rules for keeping a profile's notices in step with its servers. Each check reads a server's newest notices; the
 * server's list is the truth, except that a read or a removal in Halko always stands.
 */
object NoticeMerge {
    /** Notices worked out from Seerr's requests. Seerr keeps no read marks, so nothing is sent back. */
    const val SEERR = "seerr"
    /** At most this many are kept per server (as many as a check reads), and none older than [MAX_AGE_MS]; Silo keeps read ones 90 days too. */
    const val MAX_ITEMS = 100
    const val MAX_AGE_MS = 90L * 24 * 60 * 60_000
    /** A notice older than this when Halko first sees it is never new. */
    const val STALE_MS = 3L * 24 * 60 * 60_000

    /**
     * Takes in [origin]'s newest notices: they become its list here. One no longer among them has gone from the server
     * (expired) or out of its newest, and goes here too.
     */
    fun merge(data: NoticeData, origin: String, fetched: List<Notice>, now: Long): NoticeData {
        val ids = fetched.map { it.id }.toSet()
        val removed = data.removed[origin].orEmpty() intersect ids
        val unsent = data.unsent[origin].orEmpty()
        val mine = data.items.filter { it.origin == origin }.associateBy { it.notice.id }
        val incoming = fetched.filter { it.id !in removed }.map { f ->
            val before = mine[f.id]
            // Silo can't mark a notice unread, so a read here is never undone by a list read before it was sent.
            val read = f.read || f.id in unsent || before?.notice?.read == true
            // One already old when first seen (the first read after an update, a server added again) isn't new: it
            // goes under Earlier, and doesn't light the dot.
            val arrived = before?.arrivedAt ?: if (now - f.atEpochMs > STALE_MS) 0 else now
            StoredNotice(origin, f.copy(read = read), arrived)
        }
        val others = data.items.filter { it.origin != origin }
        // Pruned per server by the same rule each time, so one dropped here is dropped again at the next read rather
        // than coming back as new.
        return data.copy(
            items = (others + prune(incoming, now)).sortedByDescending { it.notice.atEpochMs },
            removed = (data.removed - origin).let { if (removed.isEmpty()) it else it + (origin to removed) },
        )
    }

    /** Drops notices from servers the profile no longer has. Seerr's stay until they age out. */
    fun keepOrigins(data: NoticeData, origins: Set<String>): NoticeData = data.copy(
        items = data.items.filter { it.origin in origins || it.origin == SEERR },
        unsent = data.unsent.filterKeys { it in origins },
        removed = data.removed.filterKeys { it in origins || it == SEERR },
    )

    /** Marks these read here, to be told to their servers. */
    fun markRead(data: NoticeData, keys: Set<Pair<String, String>>): NoticeData {
        val newlyRead = data.items.filter { it.key in keys && !it.notice.read }
        if (newlyRead.isEmpty()) return data
        return data.copy(
            items = data.items.map { if (it.key in keys) it.copy(notice = it.notice.copy(read = true)) else it },
            unsent = addAll(data.unsent, newlyRead.map { it.key }.filter { it.first != SEERR }),
        )
    }

    /**
     * Adds notices worked out by Halko (Seerr's) to [origin]'s: unlike a server's list, what was kept stays. One already
     * kept, or removed, isn't added again.
     */
    fun add(data: NoticeData, origin: String, notices: List<Notice>, now: Long): NoticeData {
        val mine = data.items.filter { it.origin == origin }
        val known = mine.map { it.notice.id }.toSet() + data.removed[origin].orEmpty()
        val added = notices.filter { it.id !in known }.distinctBy { it.id }.map { StoredNotice(origin, it, now) }
        if (added.isEmpty()) return data
        return data.copy(items = (data.items.filter { it.origin != origin } + prune(mine + added, now)).sortedByDescending { it.notice.atEpochMs })
    }

    /** Seerr's notices age out by the same rule as a server's, whether or not Seerr has told anything new. */
    fun ageOut(data: NoticeData, now: Long): NoticeData {
        val mine = data.items.filter { it.origin == SEERR }
        val kept = prune(mine, now)
        if (kept.size == mine.size) return data
        return data.copy(items = (data.items.filter { it.origin != SEERR } + kept).sortedByDescending { it.notice.atEpochMs })
    }

    /** A row read in one place is read: its other notices are marked to match, and their servers told. */
    fun spreadReads(data: NoticeData): NoticeData {
        val keys = data.rows.filter { it.notice.read }.flatMap { r -> r.items.filter { !it.notice.read }.map { it.key } }.toSet()
        return if (keys.isEmpty()) data else markRead(data, keys)
    }

    /** Takes one out of Halko. It is marked read on its server too, so it doesn't stay unread there for nothing. */
    fun remove(data: NoticeData, key: Pair<String, String>): NoticeData {
        val item = data.items.firstOrNull { it.key == key } ?: return data
        return data.copy(
            items = data.items - item,
            removed = addAll(data.removed, listOf(key)),
            unsent = if (item.notice.read || item.origin == SEERR) data.unsent else addAll(data.unsent, listOf(key)),
        )
    }

    /** These reads reached [origin]. */
    fun sent(data: NoticeData, origin: String, ids: Collection<String>): NoticeData {
        val left = data.unsent[origin].orEmpty() - ids.toSet()
        return data.copy(unsent = if (left.isEmpty()) data.unsent - origin else data.unsent + (origin to left))
    }

    private fun prune(items: List<StoredNotice>, now: Long): List<StoredNotice> =
        items.filter { it.notice.atEpochMs >= now - MAX_AGE_MS }
            .sortedByDescending { it.notice.atEpochMs }
            .take(MAX_ITEMS)

    private fun addAll(map: Map<String, Set<String>>, keys: List<Pair<String, String>>): Map<String, Set<String>> =
        keys.groupBy({ it.first }, { it.second }).entries.fold(map) { m, (origin, ids) -> m + (origin to (m[origin].orEmpty() + ids)) }
}
