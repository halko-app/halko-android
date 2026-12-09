// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.Notice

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
) {
    /** Unread notices that arrived since the list was last opened: they light the dot. */
    val newCount: Int get() = items.count { !it.notice.read && it.arrivedAt > openedAt }
}

/**
 * The rules for keeping a profile's notices in step with its servers. Each check reads a server's newest notices; the
 * server's list is the truth, except that a read or a removal in Halko always stands.
 */
object NoticeMerge {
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

    /** Drops notices from servers the profile no longer has. */
    fun keepOrigins(data: NoticeData, origins: Set<String>): NoticeData = data.copy(
        items = data.items.filter { it.origin in origins },
        unsent = data.unsent.filterKeys { it in origins },
        removed = data.removed.filterKeys { it in origins },
    )

    /** Marks these read here, to be told to their servers. */
    fun markRead(data: NoticeData, keys: Set<Pair<String, String>>): NoticeData {
        val newlyRead = data.items.filter { it.key in keys && !it.notice.read }
        if (newlyRead.isEmpty()) return data
        return data.copy(
            items = data.items.map { if (it.key in keys) it.copy(notice = it.notice.copy(read = true)) else it },
            unsent = addAll(data.unsent, newlyRead.map { it.key }),
        )
    }

    /** Takes one out of Halko. It is marked read on its server too, so it doesn't stay unread there for nothing. */
    fun remove(data: NoticeData, key: Pair<String, String>): NoticeData {
        val item = data.items.firstOrNull { it.key == key } ?: return data
        return data.copy(
            items = data.items - item,
            removed = addAll(data.removed, listOf(key)),
            unsent = if (item.notice.read) data.unsent else addAll(data.unsent, listOf(key)),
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
