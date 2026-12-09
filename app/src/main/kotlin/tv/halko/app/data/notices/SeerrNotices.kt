// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Notice
import tv.halko.app.core.model.NoticeTarget
import tv.halko.app.discover.SeerrRequest
import tv.halko.app.discover.SeerrTitle

/** A profile's way into its Seerr, signed in as its own Seerr user. */
interface SeerrReader {
    /** The Seerr's address. */
    val server: String
    /** The profile's Seerr user. */
    val userId: Long
    /** The user's newest [take] requests, the most recently changed first. */
    suspend fun page(take: Int): List<SeerrRequest>
    /** One request; null when it has been deleted. */
    suspend fun byId(id: Long): SeerrRequest?
    suspend fun title(type: MediaType, tmdbId: Long): SeerrTitle?
}

/** What a profile should be told about its Seerr requests since the last check. */
object SeerrNotices {
    /** Requests read each time; a household member rarely has more under way. */
    const val PAGE = 20

    /**
     * Reads the profile's requests and compares them with [watch]. Returns the watch to keep and the notices to add. If
     * Seerr can't be reached, or a name can't be read, this throws and nothing is taken in: the next check finds the same
     * changes, because they are worked out against the watch kept.
     */
    suspend fun check(watch: SeerrWatch?, reader: SeerrReader, now: Long): Pair<SeerrWatch, List<Notice>> {
        val page = reader.page(PAGE)
        val same = watch?.takeIf { it.server == reader.server && it.userId == reader.userId }
        val found = mutableListOf<SeerrRequest>()
        val gone = mutableSetOf<Long>()
        for (id in SeerrChanges.toLookUp(same, page)) {
            reader.byId(id)?.let(found::add) ?: gone.add(id)
        }
        val (next, changes) = SeerrChanges.compare(watch, reader.server, reader.userId, page + found, gone)
        val notices = changes.mapNotNull { c ->
            val about = NoticeTarget.Title(c.request.type, c.request.tmdbId)
            // An answer without a name is left untold rather than told with none.
            val title = reader.title(c.request.type, c.request.tmdbId) ?: return@mapNotNull null
            Notice(
                id = "request:${c.request.id}:${c.kind.name.lowercase()}",
                kind = c.kind,
                title = title.name,
                poster = title.poster,
                atEpochMs = now,
                opens = about,
                about = about,
            )
        }
        return next to notices
    }
}
