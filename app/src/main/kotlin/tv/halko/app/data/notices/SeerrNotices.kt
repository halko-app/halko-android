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
    /** Which of the household's Seerr servers it is. */
    val seerrId: String
    /** The Seerr's address. */
    val server: String
    /** The profile's Seerr user. */
    val userId: Long
    /** Which sign-in it reads with: if Seerr refuses it, only that one is ended, not one made since. */
    val signIn: String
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
     * Seerr can't be reached this throws and nothing is taken in: the next check finds the same changes, because they are
     * worked out against the watch kept. A title Seerr can't name (an error, or no name) holds back only its own news,
     * which the next check tries again.
     */
    suspend fun check(watch: SeerrWatch?, reader: SeerrReader, now: Long): Pair<SeerrWatch, List<Notice>> {
        val page = reader.page(PAGE)
        val same = watch?.takeIf { it.server == reader.server && it.userId == reader.userId }
        val found = mutableListOf<SeerrRequest>()
        val gone = mutableSetOf<Long>()
        val lookups = SeerrChanges.toLookUp(same, page)
        for (id in lookups) {
            // A request Seerr answers for but that can't be read is neither found nor gone: asked again in turn.
            val request = try {
                reader.byId(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (unreachable(e)) throw e
                continue
            }
            request?.let(found::add) ?: gone.add(id)
        }
        val (next, changes) = SeerrChanges.compare(watch, reader.server, reader.userId, page + found, gone)
        val untold = mutableSetOf<Long>()
        val notices = changes.mapNotNull { c ->
            val about = NoticeTarget.Title(c.request.type, c.request.tmdbId)
            val title = try {
                reader.title(c.request.type, c.request.tmdbId)
            } catch (e: Exception) {
                if (unreachable(e)) throw e
                null
            }
            // Untold rather than told without a name; tried again next time.
            if (title == null) {
                untold += c.request.id
                return@mapNotNull null
            }
            Notice(
                // Two Seerr servers number their requests alike, so the Seerr is part of the id.
                id = "request:${reader.seerrId}:${c.request.id}:${c.kind.name.lowercase()}",
                kind = c.kind,
                title = title.name,
                poster = title.poster,
                atEpochMs = now,
                opens = about,
                about = about,
            )
        }
        val kept = SeerrChanges.untell(next, same, untold)
        // Even a request Seerr couldn't read has had its turn.
        val seen = kept.seen.mapValues { (id, request) -> if (id in lookups) request.copy(lookedAt = now) else request }
        return kept.copy(seen = seen) to notices
    }

    /** Seerr can't be reached or won't take the sign-in: the whole check waits for the next. */
    private fun unreachable(e: Exception): Boolean = when (e) {
        is kotlinx.coroutines.CancellationException, is tv.halko.app.discover.SeerrSignedOut -> true
        // Seerr's own answers (an error, a 404) are ProviderExceptions too; only a wrapped network failure is unreachable.
        is tv.halko.app.provider.ProviderException -> e.cause is java.io.IOException
        is java.io.IOException -> true
        else -> false
    }
}
