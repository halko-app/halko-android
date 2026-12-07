// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.ui.library.JumpLetters
import tv.halko.app.ui.library.LengthFilter
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.LibrarySort
import tv.halko.app.ui.library.QualityFilter
import tv.halko.app.ui.library.SortChoice
import tv.halko.app.ui.library.StatusFilter
import tv.halko.app.ui.library.WatchedFilter

/**
 * What a library screen shows: the titles in [libraries] (server, library id), which hold [types]. [merged] screens show
 * each title once, its copies in [priority] order (servers it doesn't name last); one library's screen shows each copy.
 */
data class TitleScope(
    val libraries: List<Pair<SourceId, String>>,
    val types: Set<MediaType>,
    val priority: List<SourceId>,
    val merged: Boolean,
)

/**
 * A screen's titles in order, as keys only ([CatalogStore.window] turns keys into titles). In a merged scope a key is
 * a merged title's number, or minus the row id of a copy not yet numbered; in one library's scope it is a copy's row
 * id. [firstOfLetter] is, for an A–Z spine, the first index of each of [JumpLetters.ALL] (-1 for none).
 */
class Spine(val keys: LongArray, val firstOfLetter: IntArray? = null) {
    val size: Int get() = keys.size

    /** Letters that have at least one title. */
    val letters: Set<Char> get() = firstOfLetter?.let { f -> JumpLetters.ALL.filterIndexedTo(HashSet()) { i, _ -> f[i] >= 0 } }.orEmpty()

    /** As [JumpLetters.indexOf]: the first title at or after [letter]; the last when none is; null when empty. */
    fun indexOf(letter: Char): Int? {
        if (keys.isEmpty()) return null
        val first = firstOfLetter ?: return null
        val target = JumpLetters.ALL.indexOf(letter).coerceAtLeast(0)
        var best = -1
        for (rank in target until first.size) if (first[rank] >= 0 && (best < 0 || first[rank] < best)) best = first[rank]
        return if (best >= 0) best else keys.lastIndex
    }

    companion object {
        val EMPTY = Spine(LongArray(0))

        /** Each key with its jump letter ([JumpLetters.ALL] index), as an A–Z spine query packs them. */
        const val LETTER_SLOTS = 32L

        /** Unpacks an A–Z spine query's values. */
        fun ofPacked(values: LongArray): Spine {
            val first = IntArray(JumpLetters.ALL.size) { -1 }
            val keys = LongArray(values.size) { i ->
                val letter = Math.floorMod(values[i], LETTER_SLOTS).toInt().coerceAtMost(JumpLetters.ALL.lastIndex)
                if (first[letter] < 0) first[letter] = i
                Math.floorDiv(values[i], LETTER_SLOTS)
            }
            return Spine(keys, first)
        }
    }
}

/**
 * The SQL a library screen runs. A merged screen groups copies by merged-title number, mirroring how a merged card
 * reads (`LibraryViewModel.combined`): watched when any copy is; rating, critic score, bitrate, resolution and date
 * added the best of the copies; genres any copy's; the rest from the primary copy (the first in priority order).
 *
 * Numbers are written into the SQL, not bound: values worked out by an aggregate have no column type, and SQLite never
 * finds a number equal to a bound string there. Only strings (servers, libraries, genres, age ratings) are bound.
 */
internal object LibraryQuery {
    /** Room for the row id beside the priority rank in one number: row ids stay far below 2^40. */
    private const val RANK_SHIFT = 1L shl 40
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val MINUTE_MS = 60_000L

    /** A copy's key in [scope] (see [Spine]), for the item table (or alias) [t]. */
    fun key(scope: TitleScope, t: String = ""): String = if (scope.merged) "COALESCE(${t}gid, -${t}rowid)" else "${t}rowid"

    /**
     * The rows in [scope], for the item table (or alias) [t]; its arguments follow. Every row a library holds, whatever
     * type its server gave it, as the library screens always showed them (it also lets SQLite use the library index).
     * [byKey] keeps the library index out, for reads that look rows up by row id or merged-title number: through it,
     * SQLite would visit every row in scope to find a few.
     */
    fun where(scope: TitleScope, t: String = "", byKey: Boolean = false): Pair<String, List<String>> {
        val p = if (byKey) "+" else ""
        val libraries = scope.libraries.joinToString(" OR ") { "($p${t}source = ? AND $p${t}library = ?)" }
        return "($libraries)" to scope.libraries.flatMap { (s, l) -> listOf(s.value, l) }
    }

    /**
     * Every type a title can have, as SQL: naming them lets a look-up by merged-title number use the (type, gid) index,
     * which a scope (all types) can't. A row of any other type isn't shown anyway.
     */
    val ALL_TYPES: String = MediaType.entries.joinToString(",", "(", ")") { "'${it.name}'" }

    /** Each copy's place in [priority], as SQL; its arguments follow. */
    private fun rank(priority: List<SourceId>): Pair<String, List<String>> =
        if (priority.isEmpty()) "0" to emptyList()
        else "CASE source ${priority.indices.joinToString(" ") { "WHEN ? THEN $it" }} ELSE ${priority.size} END" to priority.map { it.value }

    /**
     * The query for one spine: one number per title, in order: its key, times [Spine.LETTER_SLOTS] plus its jump letter
     * for A–Z ([letters]). [ageRatings] are the stored age ratings the chosen one stands for (see `AgeRatings.facet`).
     * Random comes back in no particular order, for the caller to order.
     */
    fun spine(
        scope: TitleScope,
        filters: LibraryFilters,
        sort: SortChoice,
        ageRatings: List<String>,
        now: Long,
        limit: Int? = null,
    ): Pair<String, List<String>> {
        val (scoped, scopeArgs) = where(scope)
        val (rank, rankArgs) = rank(scope.priority)
        val inner = "SELECT ${key(scope)} AS k, MIN(($rank) * $RANK_SHIFT + rowid) AS pick, MAX(watched) AS w, " +
            "MAX(rating) AS r, MAX(res_rank) AS q, MAX(bitrate) AS b, MAX(critic) AS c, MAX(added_at) AS a " +
            "FROM item WHERE $scoped GROUP BY k"

        val conditions = ArrayList<String>()
        val conditionArgs = ArrayList<String>()
        when (filters.watched) {
            WatchedFilter.ANY -> Unit
            WatchedFilter.UNWATCHED -> conditions += "t.w = 0"
            WatchedFilter.IN_PROGRESS -> conditions += "t.w = 0 AND p.position > 0"
            WatchedFilter.WATCHED -> conditions += "t.w = 1"
        }
        filters.genre?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { genre ->
            // Driven from the genre's own index, not a look-up per copy.
            val (inScope, inScopeArgs) = where(scope, "i.")
            conditions += "t.k IN (SELECT ${key(scope, "i.")} FROM item_genre g JOIN item i ON i.source = g.source AND i.id = g.id WHERE g.key = ? AND $inScope)"
            conditionArgs += genre
            conditionArgs += inScopeArgs
        }
        filters.decade?.let { conditions += "p.year >= $it AND p.year < ${it + 10}" }
        if (tv.halko.app.core.model.AgeRatings.facet(filters.ageRating) != null) {
            conditions += if (ageRatings.isEmpty()) "0" else "p.content_rating IN (${ageRatings.joinToString(",") { "?" }})"
            conditionArgs += ageRatings
        }
        when (filters.quality) {
            null -> Unit
            QualityFilter.HDR -> conditions += "p.hdr IS NOT NULL AND TRIM(p.hdr) <> ''"
            // QHD counts as 1080p, as in LibraryFilters.resolutionOf.
            QualityFilter.UHD -> conditions += "t.q = 5"
            QualityFilter.FHD -> conditions += "t.q IN (3, 4)"
            QualityFilter.HD -> conditions += "t.q = 2"
            QualityFilter.SD -> conditions += "t.q = 1"
        }
        filters.minRating?.let { conditions += "COALESCE(t.r, 0) >= $it" }
        filters.added?.let { conditions += "t.a >= ${now - it.days * DAY_MS}" }
        when (filters.status) {
            null -> Unit
            StatusFilter.AIRING -> conditions += "p.status_kind = 1"
            StatusFilter.ENDED -> conditions += "p.status_kind = 2"
        }
        when (filters.length) {
            null -> Unit
            LengthFilter.SHORT -> conditions += "p.duration < ${90 * MINUTE_MS}"
            LengthFilter.MEDIUM -> conditions += "p.duration >= ${90 * MINUTE_MS} AND p.duration <= ${120 * MINUTE_MS}"
            LengthFilter.LONG -> conditions += "p.duration > ${120 * MINUTE_MS}"
        }

        val value = if (letters(sort)) "t.k * ${Spine.LETTER_SLOTS} + $LETTER" else "t.k"
        val select = "SELECT $value AS v FROM ($inner) t JOIN item p ON p.rowid = t.pick % $RANK_SHIFT" +
            (if (conditions.isEmpty()) "" else " WHERE " + conditions.joinToString(" AND ") { "($it)" }) +
            (order(sort)?.let { " ORDER BY $it" } ?: "") + (limit?.let { " LIMIT $it" } ?: "")
        return select to rankArgs + scopeArgs + conditionArgs
    }

    /** Whether a spine in [sort] carries jump letters: only A–Z does. */
    fun letters(sort: SortChoice) = sort.sort == LibrarySort.TITLE && !sort.reversed

    /**
     * The jump letter of the primary's sort title: 1 to 26 for A to Z, 0 for anything else (as [JumpLetters.of], but
     * for the few letters outside A–Z that Kotlin upper-cases into it).
     */
    private const val LETTER = "(CASE WHEN unicode(substr(p.sort_title, 1, 1)) BETWEEN 97 AND 122 THEN unicode(substr(p.sort_title, 1, 1)) - 96 " +
        "WHEN unicode(substr(p.sort_title, 1, 1)) BETWEEN 65 AND 90 THEN unicode(substr(p.sort_title, 1, 1)) - 64 ELSE 0 END)"

    /** Titles without the value sorted on stay last whichever way round; equals keep title order. Null for Random. */
    private fun order(sort: SortChoice): String? {
        val title = if (sort.sort == LibrarySort.TITLE && sort.reversed) "p.sort_title DESC, t.k DESC" else "p.sort_title, t.k"
        val value = when (sort.sort) {
            LibrarySort.RANDOM -> return null
            LibrarySort.TITLE -> return title
            LibrarySort.YEAR -> "p.year"
            LibrarySort.ADDED -> "t.a"
            LibrarySort.RATING -> "t.r"
            LibrarySort.CRITIC -> "t.c"
            LibrarySort.RUNTIME -> "p.duration"
            LibrarySort.BITRATE -> "t.b"
            LibrarySort.UNWATCHED -> "(CASE WHEN t.w = 0 THEN p.unwatched END)"
        }
        return "$value IS NULL, $value ${if (sort.reversed) "ASC" else "DESC"}, $title"
    }
}
