// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import kotlinx.serialization.Serializable
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.NoticeKind
import tv.halko.app.discover.SeerrRequest

/** Where a Seerr request stands, as far as the profile is told. */
@Serializable
enum class SeerrStage {
    PENDING, APPROVED, PARTLY, READY, DECLINED, FAILED,
    /** Completed because its title was deleted. */
    GONE,
    ;

    /** Nothing more will happen to it without someone acting. */
    val finished: Boolean get() = this == READY || this == DECLINED || this == FAILED || this == GONE
}

/** A request as last seen, and what the profile has been told about it. */
@Serializable
data class SeerrSeen(
    val stage: SeerrStage,
    val told: Set<NoticeKind> = emptySet(),
    val lookedAt: Long = 0,
    val retry: Boolean = false,
)

/** What Halko last saw of a profile's requests on one Seerr, as that Seerr's user: each check compares with it. */
@Serializable
data class SeerrWatch(
    val server: String,
    val userId: Long,
    /** The highest request id seen: one at or under it seen for the first time is older, not new. */
    val highestId: Long = 0,
    val seen: Map<Long, SeerrSeen> = emptyMap(),
)

/** Something to tell about one request. */
data class SeerrChange(val request: SeerrRequest, val kind: NoticeKind)

/**
 * Seerr has no inbox, so what changed is worked out by comparing each read of the profile's own requests with the last
 * one. The first read is only a baseline. Several steps between two reads are told as the last one, and each kind is
 * told at most once for a request.
 */
object SeerrChanges {
    /** At most this many requests are remembered; finished ones go first. */
    const val MAX_SEEN = 300

    /** Seerr's request and title codes, in Halko's terms; null for a code Halko doesn't know. */
    fun stage(r: SeerrRequest): SeerrStage? = when (r.status) {
        1 -> SeerrStage.PENDING
        2 -> when {
            // An older Seerr leaves the request approved once its title is in.
            r.mediaStatus == 5 -> SeerrStage.READY
            // A season the request asked for is in. The show being partly there says nothing: it may have had
            // other seasons before the request.
            r.type != MediaType.MOVIE && r.seasons.any { it == 5 } -> SeerrStage.PARTLY
            else -> SeerrStage.APPROVED
        }
        3 -> SeerrStage.DECLINED
        4 -> SeerrStage.FAILED
        // Completed: everything asked for is in, or its title was deleted.
        5 -> if (r.mediaStatus == 5 || (r.type != MediaType.MOVIE && r.mediaStatus == 4)) SeerrStage.READY else SeerrStage.GONE
        else -> null
    }

    /**
     * Compares [fetched] (requests read just now) with [watch]. A watch made on another Seerr, or as another of its users,
     * doesn't count: this read is a new baseline. [gone] are requests Seerr no longer has.
     */
    fun compare(
        watch: SeerrWatch?,
        server: String,
        userId: Long,
        fetched: List<SeerrRequest>,
        gone: Set<Long>,
    ): Pair<SeerrWatch, List<SeerrChange>> {
        val highest = fetched.maxOfOrNull { it.id } ?: 0
        val same = watch?.takeIf { it.server == server && it.userId == userId }
            ?: return bounded(SeerrWatch(server, userId, highest, fetched.mapNotNull { r -> stage(r)?.let { r.id to SeerrSeen(it) } }.toMap())) to emptyList()
        val seen = same.seen.toMutableMap()
        gone.forEach(seen::remove)
        val changes = mutableListOf<SeerrChange>()
        for (r in fetched.sortedBy { it.id }) {
            val now = stage(r) ?: continue
            val before = seen[r.id]
            val kind = when {
                // Older than the baseline, out of sight until now: there's no telling what changed.
                before == null && r.id <= same.highestId -> null
                before?.stage == now -> null
                else -> kindFor(before?.stage, now)
            }?.takeIf { it !in before?.told.orEmpty() }
            if (kind != null) changes += SeerrChange(r, kind)
            seen[r.id] = SeerrSeen(now, before?.told.orEmpty() + listOfNotNull(kind), before?.lookedAt ?: 0)
        }
        return bounded(same.copy(highestId = maxOf(same.highestId, highest), seen = seen)) to changes
    }

    /** What moving from [before] (null: a request made since the last read) to [now] tells. */
    private fun kindFor(before: SeerrStage?, now: SeerrStage): NoticeKind? = when (now) {
        SeerrStage.READY -> NoticeKind.REQUEST_READY
        SeerrStage.PARTLY -> NoticeKind.REQUEST_PARTLY_READY.takeIf { before == null || before == SeerrStage.PENDING || before == SeerrStage.APPROVED }
        // A request seen first as approved was approved the moment it was made: nothing to tell.
        SeerrStage.APPROVED -> NoticeKind.REQUEST_APPROVED.takeIf { before == SeerrStage.PENDING }
        SeerrStage.DECLINED -> NoticeKind.REQUEST_DECLINED
        // Only an admin can retry a failed one; a deleted title isn't news to the requester.
        SeerrStage.PENDING, SeerrStage.FAILED, SeerrStage.GONE -> null
    }

    /**
     * Requests to read one by one because the newest [page] doesn't hold them: approved ones whose title can arrive
     * without the request itself changing (a season coming in, an older Seerr). Also retry news held back for a missing
     * title. Read at most [max]: held-back news first, then those that have waited longest.
     */
    fun toLookUp(watch: SeerrWatch?, page: List<SeerrRequest>, max: Int = 10): List<Long> {
        watch ?: return emptyList()
        val onPage = page.map { it.id }.toSet()
        return watch.seen.filter { (id, s) -> id !in onPage && (s.retry || s.stage == SeerrStage.APPROVED || s.stage == SeerrStage.PARTLY) }
            .entries.sortedWith(compareBy<Map.Entry<Long, SeerrSeen>> { !it.value.retry }.thenBy { it.value.lookedAt }.thenByDescending { it.key })
            .take(max).map { it.key }
    }

    /**
     * Puts [ids] back as they were in [before], so what they would have told is told at the next check. One not seen
     * before goes back as pending, so it isn't taken for an older request seen for the first time.
     */
    fun untell(next: SeerrWatch, before: SeerrWatch?, ids: Set<Long>): SeerrWatch {
        if (ids.isEmpty()) return next
        val held = ids.associateWith { id ->
            (before?.seen?.get(id) ?: SeerrSeen(SeerrStage.PENDING)).copy(retry = true)
        }
        // Held back after compare's limit was applied, so apply it again.
        return bounded(next.copy(seen = next.seen + held))
    }

    private fun bounded(w: SeerrWatch): SeerrWatch {
        if (w.seen.size <= MAX_SEEN) return w
        // Held-back news goes last, so it is still told.
        val drop = w.seen.entries.sortedWith(compareBy({ it.value.retry }, { !it.value.stage.finished }, { it.key })).take(w.seen.size - MAX_SEEN).map { it.key }.toSet()
        return w.copy(seen = w.seen - drop)
    }
}
