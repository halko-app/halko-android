// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.sections.LibraryContents
import tv.halko.app.data.sections.LibraryPlacer
import tv.halko.app.ui.library.Category
import tv.halko.app.ui.library.LibraryFacets
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.LibrarySort
import tv.halko.app.ui.library.QualityFilter
import tv.halko.app.ui.library.SortChoice

/**
 * Local copy of every movie and show on every server, so the merged library can be sorted and filtered instantly and
 * works while a server is offline. [open] gives the database ([CatalogDatabase] in the app). All methods block; call
 * them off the main thread.
 */
open class CatalogStore(private val open: () -> CatalogSql) {
    private val sql: CatalogSql get() = open()

    /** Empties the scratch table before a library is read into it. */
    fun clearStage() {
        sql.exec("DELETE FROM item_stage")
    }

    /** One batch of the library being read. */
    fun stage(source: SourceId, library: String, items: List<MediaItem>) {
        val db = sql
        db.transaction { for (item in items) insert(db, source, library, item, "item_stage") }
    }

    /**
     * Replaces one library's items with what was read into the scratch table, all at once. Titles read before keep
     * their merged-title number; new ones stand alone until the next [regroup].
     */
    fun replaceFromStage(source: SourceId, library: String, now: Long, reader: String? = null) {
        val db = sql
        db.transaction {
            // Only real numbers: one below 1 is minus an old row id, which a new row may be given.
            db.exec("UPDATE item_stage SET gid = (SELECT gid FROM item WHERE item.source = item_stage.source AND item.id = item_stage.id AND item.gid > 0)")
            forgetGenres(db, "SELECT id FROM item WHERE source = ? AND library = ?", listOf(source.value, library), source)
            forgetGenres(db, "SELECT id FROM item_stage", emptyList(), source)
            db.exec("DELETE FROM item WHERE source = ? AND library = ?", listOf(source.value, library))
            db.exec("INSERT OR REPLACE INTO item ($COPIED) SELECT $COPIED FROM item_stage")
            var after = 0L
            while (true) {
                val batch = db.query(
                    "SELECT rowid, id, genres FROM item_stage WHERE genres IS NOT NULL AND rowid > ? ORDER BY rowid LIMIT $FILL_BATCH",
                    listOf(after.toString()),
                ) { c -> buildList { while (c.next()) add(Triple(c.long(0), c.string(1), c.string(2))) } }
                if (batch.isEmpty()) break
                for ((_, id, names) in batch) writeGenres(db, source, id, decodeGenres(names))
                after = batch.last().first
            }
            db.exec("DELETE FROM item_stage")
            db.exec("INSERT OR REPLACE INTO library_sync (source, library, synced_at, reader) VALUES (?, ?, ?, ?)", listOf(source.value, library, now, reader))
            // Only this library's rows: a title the post-upgrade fill hasn't reached also has no number yet.
            db.exec("UPDATE item SET gid = -rowid WHERE source = ? AND library = ? AND gid IS NULL", listOf(source.value, library))
        }
    }

    /** New titles found between full reads: added (or replaced) without touching the rest of [library]. */
    fun addItems(source: SourceId, library: String, items: List<MediaItem>) {
        val db = sql
        db.transaction {
            for (item in items) {
                val args = listOf(source.value, item.ref.itemId)
                val kept = db.query("SELECT gid FROM item WHERE source = ? AND id = ?", args) { c -> if (c.next()) c.longOrNull(0) else null }
                db.exec("DELETE FROM item_genre WHERE source = ? AND id = ?", args)
                insert(db, source, library, item)
                // Its old number, or one of its own until the next regroup.
                db.exec("UPDATE item SET gid = COALESCE(?, -rowid) WHERE source = ? AND id = ?", listOf(kept?.takeIf { it > 0 }) + args)
                writeGenres(db, source, item.ref.itemId, item.genres)
            }
        }
    }

    /**
     * Brings every merged-title number up to date after titles were read, added or dropped ([CatalogGroups]). Its time
     * grows with the whole catalogue, so it runs once after a round of reads, not after each library. [page] is how
     * many rows it reads or writes at a time.
     */
    fun regroup(page: Int = CatalogGroups.PAGE) = CatalogGroups.regroup(sql, page)

    /** Drops the stored genres of [source]'s titles whose ids [ids] (a query) gives. */
    private fun forgetGenres(db: CatalogSql, ids: String, args: List<Any?>, source: SourceId) {
        db.exec("DELETE FROM item_genre WHERE source = ? AND id IN ($ids)", listOf(source.value) + args)
    }

    private fun writeGenres(db: CatalogSql, source: SourceId, id: String, genres: List<String>) {
        for ((key, name) in CatalogDerived.genreKeys(genres)) {
            db.exec("INSERT OR REPLACE INTO item_genre (source, id, key, name) VALUES (?, ?, ?, ?)", listOf(source.value, id, key, name))
        }
    }

    /**
     * Whether the last upgrade is unfinished: titles kept from before it are still waiting for [fill], or a fill was
     * stopped after its last title but before it built the upgrade's indexes.
     */
    fun needsFill(): Boolean = anyOfEachType("gid IS NULL") || !CatalogSchema.upgradeFinished(sql)

    /**
     * Whether copies are standing alone, waiting for a [regroup]: a round of reads was stopped (Halko closed, the job
     * cancelled) after it wrote them and before its regroup.
     */
    fun waitingForRegroup(): Boolean = anyOfEachType("gid < 1")

    /** Asked one type at a time, so each look goes through the (type, gid) index. */
    private fun anyOfEachType(condition: String): Boolean {
        val db = sql
        val types = db.query("SELECT DISTINCT type FROM item") { c -> buildList { while (c.next()) add(c.string(0)) } }
        return types.any { type -> db.query("SELECT 1 FROM item WHERE type = ? AND $condition LIMIT 1", listOf(type)) { it.next() } }
    }

    /**
     * Works out the values an upgrade added for titles that were already here (genres, filter values), [batch] titles
     * at a time, so no server has to be read again; then builds the indexes the upgrade left and regroups. Each batch
     * is kept as it is done, so a fill that is stopped carries on where it was. Stops after [batches] batches without
     * regrouping. Returns how many titles it filled.
     */
    fun fill(batch: Int = FILL_BATCH, batches: Int = Int.MAX_VALUE): Int {
        val db = sql
        var after = 0L
        var filled = 0
        var done = 0
        while (true) {
            if (done++ == batches) return filled
            val rows = db.query(
                "SELECT rowid, source, id, genres, resolution, show_status, ratings FROM item WHERE gid IS NULL AND rowid > ? ORDER BY rowid LIMIT $batch",
                listOf(after.toString()),
            ) { c ->
                buildList {
                    while (c.next()) add(Filled(c.long(0), SourceId(c.string(1)), c.string(2), c.stringOrNull(3), c.stringOrNull(4), c.stringOrNull(5), c.stringOrNull(6)))
                }
            }
            if (rows.isEmpty()) break
            db.transaction {
                for (row in rows) {
                    // The number below 1 marks the title done; the regroup gives it its real one.
                    db.exec(
                        "UPDATE item SET res_rank = ?, status_kind = ?, critic = ?, gid = -rowid WHERE rowid = ?",
                        listOf(CatalogDerived.resolutionRank(row.resolution), CatalogDerived.statusKind(row.status), CatalogDerived.critic(decodeRatings(row.ratings)), row.rowid),
                    )
                    writeGenres(db, row.source, row.id, decodeGenres(row.genres))
                }
            }
            after = rows.last().rowid
            filled += rows.size
        }
        CatalogSchema.finishUpgrade(db)
        CatalogGroups.regroup(db)
        return filled
    }

    private class Filled(
        val rowid: Long, val source: SourceId, val id: String, val genres: String?, val resolution: String?, val status: String?, val ratings: String?,
    )

    /**
     * Each merged title of [type] on [sources] in turn, copies in [sources] order, without holding the rest: for
     * passes over the whole catalogue (smart lists). Titles come in merged-title number order. Overviews and
     * backdrops are left out, as in [items]. Read [page] rows at a time in number order through the (type, gid)
     * index: on Android one long query would be run again from its start for every window of rows. Titles the
     * post-upgrade fill hasn't reached are left out.
     */
    fun forEachTitle(type: MediaType, sources: List<SourceId>, hidden: Set<String> = emptySet(), page: Int = TITLE_PAGE, each: (MergedTitle) -> Unit) {
        if (sources.isEmpty()) return
        val where = "type = ? AND source IN (${marks(sources.size)})${without(hidden)}"
        eachTitle(type, where, listOf(type.name) + sources.map { it.value } + hidden, sources, page, each)
    }

    /**
     * As [forEachTitle], over one screen's libraries: merged titles (copies held elsewhere left out), or for one
     * library's screen each copy on its own, read [page] at a time in row order (copies not yet numbered included).
     */
    fun forEachTitle(scope: TitleScope, page: Int = TITLE_PAGE, each: (MergedTitle) -> Unit) {
        if (scope.libraries.isEmpty()) return
        val (where, args) = LibraryQuery.where(scope)
        if (scope.merged) {
            val types = sql.query("SELECT DISTINCT type FROM item WHERE $where", args) { c -> buildList { while (c.next()) add(c.string(0)) } }
            for (type in types.mapNotNull { t -> MediaType.entries.firstOrNull { it.name == t } }) {
                eachTitle(type, "type = '${type.name}' AND $where", args, scope.priority, page, each)
            }
            return
        }
        // Read in row order, one of two ways. Through the library index, SQLite sorts the rest of the library again for
        // every page; walking the table in row order instead reads every row between the library's first and last,
        // other libraries' rows included. A library is one block of rows after a full read, but new titles found
        // between reads land at the top of the table, so a small library can end up spread thinly. The index gives the
        // bounds and the count alone, and the cheaper way is chosen: the walk unless its span is more than
        // [SPREAD] times the rows the index way would read in all (the library once for each page).
        val (first, end, count) = sql.query("SELECT MIN(rowid), MAX(rowid), COUNT(*) FROM item WHERE $where", args) { c ->
            if (c.next() && !c.isNull(0)) Triple(c.long(0), c.long(1), c.long(2)) else null
        } ?: return
        val pages = (count + page - 1) / page
        val walk = end - first + 1 <= SPREAD * count * pages
        val (scoped, scopedArgs) = if (walk) LibraryQuery.where(scope, byKey = true) else where to args
        var after = first - 1
        while (true) {
            var last = after
            // A pool for each page, not the pass: one held for the pass would keep a value for nearly every title.
            val pool = ValuePool()
            val read = sql.query("SELECT $SLIM, type, rowid AS rid FROM item WHERE $scoped AND rowid > ? AND rowid <= $end ORDER BY rowid LIMIT $page", scopedArgs + after.toString()) { c ->
                val columns = columnsOf(c)
                val typeAt = columns.getValue("type")
                val ridAt = columns.getValue("rid")
                var n = 0
                while (c.next()) {
                    n++
                    last = c.long(ridAt)
                    val type = MediaType.entries.firstOrNull { it.name == c.string(typeAt) } ?: continue
                    val item = item(c, type, columns, pool) ?: continue
                    each(MergedTitle(item, listOf(item)))
                }
                n
            }
            if (read < page) return
            after = last
        }
    }

    private fun eachTitle(type: MediaType, where: String, args: List<String>, sources: List<SourceId>, page: Int, each: (MergedTitle) -> Unit) {
        val rank = sources.withIndex().associate { (i, id) -> id to i }
        // A pool for each page, not the pass: one held for the pass would keep a value for nearly every title.
        fun read(condition: String, extra: String, limit: String): List<Pair<Long, MediaItem>> {
            val pool = ValuePool()
            return sql.query("SELECT $SLIM, gid FROM item WHERE $where AND $condition ORDER BY gid$limit", args + extra) { c ->
                val columns = columnsOf(c)
                val gidAt = columns.getValue("gid")
                buildList { while (c.next()) item(c, type, columns, pool)?.let { add(c.long(gidAt) to it) } }
            }
        }
        fun emit(group: List<MediaItem>) {
            val ordered = if (group.size > 1) group.sortedBy { rank[it.ref.source] ?: Int.MAX_VALUE } else group
            each(MergedTitle(ordered.first(), ordered))
        }
        var after = Long.MIN_VALUE
        while (true) {
            val rows = read("gid > ?", after.toString(), " LIMIT $page")
            if (rows.isEmpty()) return
            val full = rows.size == page
            val last = rows.last().first
            // A full page may end part-way through a title's copies: those wait for the next page, unless the page is
            // all that one title, which is then read on its own.
            val done = if (full) rows.filter { it.first != last } else rows
            if (done.isEmpty()) {
                emit(read("gid = ?", last.toString(), "").map { it.second })
                after = last
                continue
            }
            var start = 0
            for (i in 1..done.size) {
                if (i == done.size || done[i].first != done[start].first) {
                    emit(done.subList(start, i).map { it.second })
                    start = i
                }
            }
            if (!full) return
            after = done.last().first
        }
    }

    /** Which of [ids] [library] already holds. */
    fun knownIds(source: SourceId, library: String, ids: Collection<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        val marks = ids.joinToString(",") { "?" }
        return sql.query("SELECT id FROM item WHERE source = ? AND library = ? AND id IN ($marks)", listOf(source.value, library) + ids) { c ->
            buildSet { while (c.next()) add(c.string(0)) }
        }
    }

    private fun insert(db: CatalogSql, source: SourceId, library: String, item: MediaItem, table: String = "item") {
        db.exec(
            "INSERT OR REPLACE INTO $table ($INSERTED) VALUES ($INSERTED_MARKS)",
            listOf(
                source.value, item.ref.itemId, library, item.type.name, item.title, sortTitle(item.title), item.year,
                item.addedAtEpochMs, item.artwork.poster, item.artwork.backdrop, item.overview, item.externalIds.imdb,
                item.externalIds.tmdb, item.externalIds.tvdb, if (item.watchState.watched) 1 else 0, item.watchState.positionMs,
                item.watchState.durationMs, encodeGenres(item.genres), item.rating, item.contentRating, encodeRatings(item.ratings),
                item.resolution, item.edition, item.hdr, item.audio, if (item.subtitles) 1 else 0, item.versionCount,
                item.showStatus, item.unwatchedCount, item.bitrateKbps, TitleKey.stored(item.title),
                CatalogDerived.resolutionRank(item.resolution), CatalogDerived.statusKind(item.showStatus),
                CatalogDerived.critic(item.ratings), item.watchState.lastWatchedAtEpochMs,
            ),
        )
    }

    /** Watched (or not) on this device [at]; marking it watched also makes it the latest watched. */
    fun setWatched(ref: MediaRef, watched: Boolean, at: Long = System.currentTimeMillis(), show: MediaRef? = null) {
        sql.exec(
            "UPDATE item SET watched = ?, position = 0, last_watched = CASE WHEN ? THEN ? ELSE last_watched END WHERE source = ? AND id = ?",
            listOf(if (watched) 1 else 0, if (watched) 1 else 0, at, ref.source.value, ref.itemId),
        )
        if (watched && show != null) noteEpisode(show, at)
    }

    /** Played on this device as far as [positionMs], [at]. */
    fun setProgress(ref: MediaRef, positionMs: Long, at: Long = System.currentTimeMillis(), show: MediaRef? = null) {
        sql.exec("UPDATE item SET position = ?, last_watched = ? WHERE source = ? AND id = ?", listOf(positionMs, at, ref.source.value, ref.itemId))
        if (show != null) noteEpisode(show, at)
    }

    // Playing one episode makes its show recent without marking the whole show watched.
    private fun noteEpisode(show: MediaRef, at: Long) {
        sql.exec("UPDATE item SET last_watched = ? WHERE source = ? AND id = ? AND type = 'SHOW'", listOf(at, show.source.value, show.itemId))
    }

    /** Drops libraries that no longer exist on a source. */
    fun keepLibraries(source: SourceId, libraries: Set<String>): Boolean {
        val db = sql
        val existing = db.query("SELECT DISTINCT library FROM library_sync WHERE source = ?", listOf(source.value)) { c ->
            buildList { while (c.next()) add(c.string(0)) }
        }
        val gone = existing - libraries
        if (gone.isEmpty()) return false
        db.transaction {
            gone.forEach { lib -> drop(db, source.value, lib) }
        }
        return true
    }

    /** Forgets one library's titles, their genres and when it was read; how many rows went. */
    private fun drop(db: CatalogSql, source: String, library: String): Int {
        forgetGenres(db, "SELECT id FROM item WHERE source = ? AND library = ?", listOf(source, library), SourceId(source))
        val rows = db.change("DELETE FROM item WHERE source = ? AND library = ?", listOf(source, library))
        return rows + db.change("DELETE FROM library_sync WHERE source = ? AND library = ?", listOf(source, library))
    }

    /**
     * The libraries ("server/library") of the servers in [readers] that were read as a different user from the one
     * each server is used as now, or before the user was recorded. Their titles, posters and watch marks are that
     * user's, so they aren't shown until the library is read again.
     */
    fun readByOthers(readers: Map<SourceId, String>): Set<String> {
        if (readers.isEmpty()) return emptySet()
        return sql.query(
            "SELECT source, library, reader FROM library_sync WHERE source IN (${marks(readers.size)})",
            readers.keys.map { it.value },
        ) { c ->
            buildSet {
                while (c.next()) {
                    val source = c.string(0)
                    if (c.stringOrNull(2) != readers[SourceId(source)]) add("$source/${c.string(1)}")
                }
            }
        }
    }

    fun lastSync(source: SourceId): Long? =
        sql.query("SELECT MIN(synced_at) FROM library_sync WHERE source = ?", listOf(source.value)) { c -> if (c.next()) c.longOrNull(0) else null }

    /** When each of [source]'s libraries was last read in full, by library id. */
    fun librarySyncs(source: SourceId): Map<String, Long> =
        sql.query("SELECT library, synced_at FROM library_sync WHERE source = ?", listOf(source.value)) { c ->
            buildMap { while (c.next()) put(c.string(0), c.long(1)) }
        }

    /**
     * Every item of [type] on the given sources, without overviews or backdrops (see [details]). For tests only: the app
     * never holds the whole catalogue, whose size has no limit.
     */
    @androidx.annotation.VisibleForTesting
    fun items(type: MediaType, sources: Collection<SourceId>, hidden: Set<String> = emptySet()): List<MediaItem> {
        if (sources.isEmpty()) return emptyList()
        val placeholders = sources.joinToString(",") { "?" }
        return sql.query(
            "SELECT $SLIM FROM item WHERE type = ? AND source IN ($placeholders)${without(hidden)} ORDER BY sort_title",
            listOf(type.name) + sources.map { it.value } + hidden,
        ) { c -> rows(c, type) }
    }

    /**
     * A condition leaving out the libraries in [hidden] ("server/library"), whose values follow the query's own;
     * [table] names the item table ("i.") in a query that joins another.
     */
    private fun without(hidden: Set<String>, table: String = ""): String =
        if (hidden.isEmpty()) "" else " AND (${table}source || '/' || ${table}library) NOT IN (${hidden.joinToString(",") { "?" }})"

    /** Forgets every library, as if none had been read. */
    fun clearAll() {
        val db = sql
        db.transaction {
            db.exec("DELETE FROM item")
            db.exec("DELETE FROM item_stage")
            db.exec("DELETE FROM item_genre")
            db.exec("DELETE FROM library_sync")
        }
    }

    /**
     * Forgets one library, as if it had never been read; true when there was something to forget. Titles it linked
     * stay together until the next [regroup].
     */
    fun dropLibrary(source: String, library: String): Boolean {
        val db = sql
        return db.transaction { drop(db, source, library) > 0 }
    }

    /** Every library the catalogue has read: its server and its id there. */
    fun libraries(): List<Pair<SourceId, String>> =
        sql.query("SELECT source, library FROM library_sync", emptyList()) { c -> buildList { while (c.next()) add(SourceId(c.string(0)) to c.string(1)) } }

    fun count(source: SourceId, library: String): Int =
        number("SELECT COUNT(*) FROM item WHERE source = ? AND library = ?", listOf(source.value, library))

    /** Every title held, across every server. */
    fun count(): Int = number("SELECT COUNT(*) FROM item", emptyList())

    private fun number(query: String, args: List<String>): Int = sql.query(query, args) { c -> if (c.next()) c.long(0).toInt() else 0 }

    /** Just which titles one library holds. */
    fun libraryRefs(source: SourceId, library: String): List<MediaRef> =
        sql.query("SELECT id FROM item WHERE source = ? AND library = ?", listOf(source.value, library)) { c ->
            buildList { while (c.next()) add(MediaRef(source, c.string(0))) }
        }

    /** The IMDb, TMDB and TVDB ids of [refs] where the catalogue holds any. */
    fun externalIds(refs: Collection<MediaRef>): Map<MediaRef, tv.halko.app.core.model.ExternalIds> {
        val found = HashMap<MediaRef, tv.halko.app.core.model.ExternalIds>()
        for ((source, theirs) in refs.groupBy { it.source }) {
            for (chunk in theirs.map { it.itemId }.distinct().chunked(MAX_ARGS)) {
                val marks = chunk.joinToString(",") { "?" }
                sql.query("SELECT id, imdb, tmdb, tvdb FROM item WHERE source = ? AND id IN ($marks)", listOf(source.value) + chunk) { c ->
                    while (c.next()) {
                        val ids = tv.halko.app.core.model.ExternalIds(c.stringOrNull(1), c.longOrNull(2), c.longOrNull(3))
                        if (!ids.isEmpty) found[MediaRef(source, c.string(0))] = ids
                    }
                }
            }
        }
        return found
    }

    /** The overviews and backdrops the slim reads leave out, for [refs]. */
    fun details(refs: Collection<MediaRef>): Map<MediaRef, Hydration.Details> {
        val found = HashMap<MediaRef, Hydration.Details>()
        for ((source, theirs) in refs.groupBy { it.source }) {
            for (chunk in theirs.map { it.itemId }.distinct().chunked(MAX_ARGS)) {
                val marks = chunk.joinToString(",") { "?" }
                sql.query("SELECT id, overview, backdrop FROM item WHERE source = ? AND id IN ($marks)", listOf(source.value) + chunk) { c ->
                    while (c.next()) found[MediaRef(source, c.string(0))] = Hydration.Details(c.stringOrNull(1), c.stringOrNull(2))
                }
            }
        }
        return found
    }

    /**
     * The catalogued copies sharing an IMDb, TMDB or TVDB id with any of [items] (of the same type), as rows for
     * [ServerHosts], looked up through the id indexes in batches. Libraries in [hidden] are left out. A copy can come
     * back more than once; [ServerHosts] counts each server once.
     */
    fun hostRows(items: Collection<MediaItem>, hidden: Set<String> = emptySet()): List<ServerHosts.Row> {
        val rows = ArrayList<ServerHosts.Row>()
        val pool = ValuePool()
        val room = (MAX_ARGS - hidden.size - 1).coerceAtLeast(1)
        for ((type, theirs) in items.groupBy { it.type }) {
            fun look(column: String, values: Set<String>) {
                for (batch in values.chunked(room)) {
                    sql.query(
                        // In catalogue order, so a title's other servers come in the same order whichever cards share the batch.
                        "SELECT source, imdb, tmdb, tvdb FROM item WHERE type = ? AND $column IN (${marks(batch.size)})${without(hidden)} ORDER BY rowid",
                        listOf(type.name) + batch + hidden,
                    ) { c ->
                        while (c.next()) rows += ServerHosts.Row(pool.source(c.string(0)), type.name, ExternalIds(c.stringOrNull(1), c.longOrNull(2), c.longOrNull(3)))
                    }
                }
            }
            look("imdb", theirs.mapNotNullTo(HashSet()) { it.externalIds.imdb })
            look("tmdb", theirs.mapNotNullTo(HashSet()) { it.externalIds.tmdb?.toString() })
            look("tvdb", theirs.mapNotNullTo(HashSet()) { it.externalIds.tvdb?.toString() })
        }
        return rows
    }

    /** Which of some asked titles a set of libraries holds: by the server's reference, and by stored name ([TitleKey]). */
    data class Held(val refs: Set<MediaRef>, val names: Set<String>)

    /** Which of [refs] and [names] (each a [TitleKey]) are films or shows in [libraries], through the indexes. */
    fun heldIn(libraries: List<Pair<SourceId, String>>, refs: Collection<MediaRef>, names: Collection<String>): Held {
        val foundRefs = HashSet<MediaRef>()
        val foundNames = HashSet<String>()
        val room = MAX_ARGS - 2
        val wantedNames = names.filter { it.isNotEmpty() }.distinct()
        for ((source, library) in libraries) {
            for (batch in refs.filter { it.source == source }.map { it.itemId }.distinct().chunked(room)) {
                sql.query(
                    "SELECT id FROM item WHERE source = ? AND library = ? AND id IN (${marks(batch.size)}) AND type IN ('MOVIE', 'SHOW')",
                    listOf(source.value, library) + batch,
                ) { c -> while (c.next()) foundRefs += MediaRef(source, c.string(0)) }
            }
            for (batch in wantedNames.chunked(room)) {
                sql.query(
                    "SELECT DISTINCT name_key FROM item WHERE type IN ('MOVIE', 'SHOW') AND name_key IN (${marks(batch.size)}) " +
                        "AND source = ? AND library = ?",
                    batch + listOf(source.value, library),
                ) { c -> while (c.next()) foundNames += c.string(0) }
            }
        }
        return Held(foundRefs, foundNames)
    }

    /**
     * What one library holds, for suggesting its side menu section, counted as [LibraryPlacer.contentsOf] counts it;
     * null when it holds nothing.
     */
    fun libraryContents(source: SourceId, library: String): LibraryContents? {
        val db = sql
        val inLibrary = "i.source = ? AND i.library = ?"
        val args = listOf(source.value, library)
        val ratings = db.query("SELECT content_rating, COUNT(*) FROM item i WHERE $inLibrary GROUP BY content_rating", args) { c ->
            buildList { while (c.next()) add(c.stringOrNull(0) to c.long(1).toInt()) }
        }
        val titles = ratings.sumOf { it.second }
        if (titles == 0) return null
        val keys = db.query("SELECT DISTINCT g.key FROM item i JOIN item_genre g ON g.source = i.source AND g.id = i.id WHERE $inLibrary", args) { c ->
            buildList { while (c.next()) add(c.string(0)) }
        }
        /** Titles with one of [rated] or a genre in [genres]. */
        fun counted(rated: List<String>, genres: List<String>): Int {
            val conditions = listOfNotNull(
                rated.takeIf { it.isNotEmpty() }?.let { "i.content_rating IN (${marks(it.size)})" },
                genres.takeIf { it.isNotEmpty() }?.let {
                    "EXISTS (SELECT 1 FROM item_genre g WHERE g.source = i.source AND g.id = i.id AND g.key IN (${marks(it.size)}))"
                },
            )
            if (conditions.isEmpty()) return 0
            return db.query("SELECT COUNT(*) FROM item i WHERE $inLibrary AND (${conditions.joinToString(" OR ")})", args + rated + genres) { c ->
                c.next(); c.long(0).toInt()
            }
        }
        return LibraryContents(
            titles = titles,
            kidsRated = ratings.filter { LibraryPlacer.isKidsRating(it.first) }.sumOf { it.second },
            adultRated = counted(ratings.mapNotNull { it.first }.filter(LibraryPlacer::isAdultRating), keys.filter(LibraryPlacer::isAdultGenre)),
            anime = counted(emptyList(), keys.filter(LibraryPlacer::isAnimeGenre)),
            sport = counted(emptyList(), keys.filter(LibraryPlacer::isSportGenre)),
            grownUp = ratings.filter { LibraryPlacer.isGrownUpRating(it.first) }.sumOf { it.second },
        )
    }

    /**
     * The genres (each in its most common spelling, most common first) and age ratings of the films and shows on
     * [sources], for choosing a smart list's rules.
     */
    fun choices(sources: Collection<SourceId>, hidden: Set<String> = emptySet()): Pair<List<String>, List<String>> {
        if (sources.isEmpty()) return emptyList<String>() to emptyList()
        val where = "i.type IN ('MOVIE', 'SHOW') AND i.source IN (${marks(sources.size)})${without(hidden, "i.")}"
        val args = sources.map { it.value } + hidden
        val spellings = sql.query(
            "SELECT g.name, COUNT(*) FROM item i JOIN item_genre g ON g.source = i.source AND g.id = i.id WHERE $where GROUP BY g.name",
            args,
        ) { c -> buildMap { while (c.next()) put(c.string(0), c.long(1).toInt()) } }
        val ratings = sql.query("SELECT DISTINCT i.content_rating FROM item i WHERE $where AND i.content_rating IS NOT NULL", args) { c ->
            buildList { while (c.next()) add(c.string(0)) }
        }
        return LibraryFacets.commonSpellings(spellings) to LibraryFacets.ageRatingChoices(ratings)
    }

    /**
     * Up to [limit] unwatched films sharing one of [genres] (lower-case keys), in random order, then up to [limit]
     * others: a sample for choosing trailers, instead of every film.
     */
    fun unwatchedFilms(sources: Collection<SourceId>, hidden: Set<String>, genres: Set<String>, limit: Int): List<MediaItem> {
        if (sources.isEmpty()) return emptyList()
        val base = "type = 'MOVIE' AND watched = 0 AND source IN (${marks(sources.size)})${without(hidden)}"
        val shares = "EXISTS (SELECT 1 FROM item_genre g WHERE g.source = item.source AND g.id = item.id AND g.key IN (${marks(genres.size)}))"
        fun sample(condition: String, extra: List<String>) = sql.query(
            // The random pick sorts row ids only; the whole rows are read for the few chosen.
            "SELECT $SLIM FROM item WHERE rowid IN (SELECT rowid FROM item WHERE $base$condition ORDER BY RANDOM() LIMIT $limit)",
            sources.map { it.value } + hidden + extra,
        ) { c -> rows(c, MediaType.MOVIE) }
        if (genres.isEmpty()) return sample("", emptyList())
        return sample(" AND $shares", genres.toList()) + sample(" AND NOT $shares", genres.toList())
    }

    /**
     * Shows with a TMDB id watched after [since], newest first, one copy each (the earliest server in [sources] among
     * the copies watched), at most [limit].
     */
    fun recentShows(sources: List<SourceId>, hidden: Set<String>, since: Long, limit: Int): List<MediaItem> {
        if (sources.isEmpty() || limit <= 0) return emptyList()
        val rank = sources.withIndex().associate { (i, id) -> id to i }
        val copies = sql.query(
            "SELECT $SLIM, last_watched, gid FROM item WHERE type = 'SHOW' AND tmdb IS NOT NULL AND last_watched > ? " +
                "AND source IN (${marks(sources.size)})${without(hidden)} ORDER BY last_watched DESC LIMIT ${limit * RECENT_COPIES}",
            listOf(since.toString()) + sources.map { it.value } + hidden,
        ) { c ->
            val columns = columnsOf(c)
            val gidAt = columns.getValue("gid")
            val pool = ValuePool()
            buildList { while (c.next()) item(c, MediaType.SHOW, columns, pool)?.let { add(c.longOrNull(gidAt) to it) } }
        }
        // In order of each title's newest watch; a title not yet numbered stands alone.
        return copies.withIndex()
            .groupBy({ (i, row) -> row.first ?: (-1L - i) }, { it.value.second })
            .values
            .map { group -> group.minBy { rank[it.ref.source] ?: Int.MAX_VALUE } }
            .take(limit)
    }

    private fun marks(n: Int) = List(n) { "?" }.joinToString(",")

    /** Whether one library has been read at least once. */
    fun synced(source: SourceId, library: String): Boolean =
        sql.query("SELECT 1 FROM library_sync WHERE source = ? AND library = ?", listOf(source.value, library)) { it.next() }

    /**
     * [scope]'s titles that pass [filters], in [sort] order, as keys; at most [limit]. Random comes back in no set
     * order, for the caller to order. Run once however long (see [CatalogSql.numbers]).
     */
    fun spine(scope: TitleScope, filters: LibraryFilters, sort: SortChoice, now: Long = System.currentTimeMillis(), limit: Int? = null): Spine {
        if (scope.libraries.isEmpty() || scope.types.isEmpty()) return Spine.EMPTY
        val wanted = tv.halko.app.core.model.AgeRatings.facet(filters.ageRating)
        val ratings = if (wanted == null) emptyList() else distinctRatings(scope).filter { tv.halko.app.core.model.AgeRatings.facet(it).equals(wanted, ignoreCase = true) }
        val (query, args) = LibraryQuery.spine(scope, filters, sort, ratings, now, limit)
        val values = sql.numbers(query, args)
        return if (LibraryQuery.letters(sort)) Spine.ofPacked(values) else Spine(values)
    }

    /** The age ratings stored in [scope], each once, as the servers wrote them. */
    fun distinctRatings(scope: TitleScope): List<String> {
        val (where, args) = LibraryQuery.where(scope)
        return sql.query("SELECT DISTINCT content_rating FROM item WHERE $where AND content_rating IS NOT NULL", args) { c ->
            buildList { while (c.next()) add(c.string(0)) }
        }
    }

    /**
     * The titles behind [keys] (from [spine]), copies in [scope]'s priority order; overviews and backdrops are left out.
     * A key that no longer stands for anything (its copies dropped, or numbered since the spine was read) is missing
     * from the answer.
     */
    fun window(scope: TitleScope, keys: Collection<Long>): Map<Long, MergedTitle> {
        if (keys.isEmpty() || scope.libraries.isEmpty()) return emptyMap()
        // Found by row id or merged-title number, then checked against the scope, never the other way round.
        val (where, whereArgs) = LibraryQuery.where(scope, byKey = true)
        val rank = scope.priority.withIndex().associate { (i, id) -> id to i }
        val rows = ArrayList<Triple<Long, Long, MediaItem>>()
        val pool = ValuePool()
        for (chunk in keys.distinct().chunked(MAX_ARGS)) {
            val wanted = if (!scope.merged) "rowid IN (${chunk.joinToString(",")})" else listOfNotNull(
                chunk.filter { it > 0 }.takeIf { it.isNotEmpty() }?.let { "(type IN ${LibraryQuery.ALL_TYPES} AND gid IN (${it.joinToString(",")}))" },
                // A copy not yet numbered; once numbered, its old key stands for nothing.
                chunk.filter { it < 0 }.takeIf { it.isNotEmpty() }?.let { k -> "(rowid IN (${k.joinToString(",") { (-it).toString() }}) AND (gid IS NULL OR gid < 1))" },
            ).joinToString(" OR ")
            sql.query("SELECT $SLIM, type, gid, rowid AS rid FROM item WHERE $where AND ($wanted)", whereArgs) { c ->
                val columns = columnsOf(c)
                val typeAt = columns.getValue("type")
                val gidAt = columns.getValue("gid")
                val ridAt = columns.getValue("rid")
                while (c.next()) {
                    val rowid = c.long(ridAt)
                    val key = when {
                        !scope.merged -> rowid
                        c.isNull(gidAt) || c.long(gidAt) < 1 -> -rowid
                        else -> c.long(gidAt)
                    }
                    val type = MediaType.entries.firstOrNull { it.name == c.string(typeAt) } ?: continue
                    rows += Triple(key, rowid, item(c, type, columns, pool) ?: continue)
                }
            }
        }
        return rows.groupBy { it.first }.mapValues { (_, copies) ->
            val ordered = copies.sortedWith(compareBy<Triple<Long, Long, MediaItem>>({ rank[it.third.ref.source] ?: Int.MAX_VALUE }, { it.second })).map { it.third }
            MergedTitle(ordered.first(), ordered)
        }
    }

    /**
     * The values [scope]'s filters can take, and its genres by how many titles have them (each tile with its
     * best-rated title's poster), in one pass over the rows and one over their genres. Read over every copy, not only
     * each title's first, so a value only a second copy has may be offered (and then match nothing).
     */
    fun facets(scope: TitleScope): Pair<LibraryFacets, List<Category>> {
        if (scope.libraries.isEmpty()) return LibraryFacets() to emptyList()
        val (where, args) = LibraryQuery.where(scope)
        val decades = sortedSetOf<Int>(reverseOrder())
        val ranks = HashSet<Int>()
        val ratings = HashSet<String>()
        val flags = BooleanArray(8)
        // One row for each mix of decade, resolution and age rating, with the rest as flags.
        sql.query(
            "SELECT CASE WHEN year > 1800 THEN year / 10 * 10 END, res_rank, content_rating, MAX(rating IS NOT NULL), " +
                "MAX(added_at IS NOT NULL), MAX(status_kind IS NOT NULL), MAX(type = 'MOVIE' AND duration IS NOT NULL), " +
                "MAX(critic IS NOT NULL), MAX(bitrate IS NOT NULL), MAX(unwatched IS NOT NULL AND watched = 0), " +
                "MAX(hdr IS NOT NULL AND TRIM(hdr) <> '') FROM item WHERE $where GROUP BY 1, 2, 3",
            args,
        ) { c ->
            while (c.next()) {
                c.longOrNull(0)?.let { decades += it.toInt() }
                c.longOrNull(1)?.let { ranks += it.toInt() }
                c.stringOrNull(2)?.let { ratings += it }
                for (i in flags.indices) if (!c.isNull(3 + i) && c.long(3 + i) == 1L) flags[i] = true
            }
        }
        val resolutions = buildSet {
            if (5 in ranks) add(QualityFilter.UHD)
            if (3 in ranks || 4 in ranks) add(QualityFilter.FHD)
            if (2 in ranks) add(QualityFilter.HD)
            if (1 in ranks) add(QualityFilter.SD)
        }

        // Each genre spelling with its titles and, as SQLite reads a bare column beside one MAX, its best-rated poster.
        val (gWhere, gArgs) = LibraryQuery.where(scope, "i.")
        class Spelling(val key: String, val name: String, val titles: Int, val score: Double?, val poster: String?)
        val spellings = sql.query(
            "SELECT g.key, g.name, COUNT(DISTINCT ${LibraryQuery.key(scope, "i.")}), " +
                "MAX(CASE WHEN i.poster IS NOT NULL THEN COALESCE(i.rating, -1) END), i.poster " +
                "FROM item i JOIN item_genre g ON g.source = i.source AND g.id = i.id WHERE $gWhere GROUP BY g.key, g.name",
            gArgs,
        ) { c -> buildList { while (c.next()) add(Spelling(c.string(0), c.string(1), c.long(2).toInt(), if (c.isNull(3)) null else c.double(3), c.stringOrNull(4))) } }
        val byGenre = spellings.groupBy { it.key }
        // Copies of one title can give the same genre different spellings.
        val totals = if (scope.merged && byGenre.values.any { it.size > 1 }) sql.query(
            "SELECT g.key, COUNT(DISTINCT ${LibraryQuery.key(scope, "i.")}) " +
                "FROM item i JOIN item_genre g ON g.source = i.source AND g.id = i.id WHERE $gWhere GROUP BY g.key",
            gArgs,
        ) { c -> buildMap { while (c.next()) put(c.string(0), c.long(1).toInt()) } } else emptyMap()
        val categories = byGenre.map { (key, theirs) ->
            val best = theirs.filter { it.score != null }.maxByOrNull { it.score!! }
            Category(
                genre = LibraryFacets.commonSpellings(theirs.associate { it.name to it.titles }).firstOrNull() ?: key,
                count = totals[key] ?: theirs.sumOf { it.titles },
                poster = best?.poster,
            )
        }.sortedWith(compareByDescending<Category> { it.count }.thenBy { it.genre })

        val facets = LibraryFacets(
            genres = LibraryFacets.commonSpellings(spellings.associate { it.name to it.titles }),
            decades = decades.toList(),
            rated = flags[0],
            ageRatings = LibraryFacets.ageRatingChoices(ratings.toList()),
            qualities = QualityFilter.entries.filter { it in resolutions } + listOfNotNull(QualityFilter.HDR.takeIf { flags[7] }),
            added = flags[1],
            status = flags[2],
            length = flags[3],
            sorts = buildSet {
                if (flags[4]) add(LibrarySort.CRITIC)
                if (flags[5]) add(LibrarySort.BITRATE)
                if (flags[6]) add(LibrarySort.UNWATCHED)
            },
        )
        return facets to categories
    }

    /** Every copy of a title on the given sources, matched on any shared IMDb / TMDB / TVDB id. */
    fun copies(type: MediaType, ids: ExternalIds, sources: Collection<SourceId>, hidden: Set<String> = emptySet()): List<MediaItem> {
        if (sources.isEmpty()) return emptyList()
        val clauses = ArrayList<String>()
        val args = arrayListOf(type.name)
        ids.imdb?.let { clauses += "imdb = ?"; args += it }
        ids.tmdb?.let { clauses += "tmdb = ?"; args += it.toString() }
        ids.tvdb?.let { clauses += "tvdb = ?"; args += it.toString() }
        if (clauses.isEmpty()) return emptyList()
        val placeholders = sources.joinToString(",") { "?" }
        args += sources.map { it.value }
        args += hidden
        return sql.query(
            "SELECT $EVERY FROM item WHERE type = ? AND (${clauses.joinToString(" OR ")}) AND source IN ($placeholders)${without(hidden)}",
            args,
        ) { c -> rows(c, type) }
    }

    /**
     * The titles of [type] that have any of the given external ids (slim, as [items]), looked up through the id
     * indexes in batches. Order is not defined.
     */
    fun byExternalIds(
        type: MediaType,
        imdb: Collection<String>,
        tmdb: Collection<Long>,
        tvdb: Collection<Long>,
        sources: Collection<SourceId>,
        hidden: Set<String> = emptySet(),
    ): List<MediaItem> {
        if (sources.isEmpty()) return emptyList()
        val found = LinkedHashMap<MediaRef, MediaItem>()
        val sourceMarks = sources.joinToString(",") { "?" }
        val room = MAX_ARGS - sources.size - hidden.size - 1
        fun look(column: String, values: Collection<Any>) {
            for (batch in values.chunked(room.coerceAtLeast(1))) {
                val args = ArrayList<String>()
                args += type.name
                batch.mapTo(args) { it.toString() }
                sources.mapTo(args) { it.value }
                args += hidden
                sql.query(
                    "SELECT $SLIM FROM item WHERE type = ? AND $column IN (${batch.joinToString(",") { "?" }}) AND source IN ($sourceMarks)${without(hidden)}",
                    args,
                ) { c -> rows(c, type).forEach { found.putIfAbsent(it.ref, it) } }
            }
        }
        look("imdb", imdb.toSet())
        look("tmdb", tmdb.toSet())
        look("tvdb", tvdb.toSet())
        return found.values.toList()
    }

    /**
     * The titles of [type] whose stored name ([TitleKey]) is one of [names], looked up through the name index in
     * batches. Titles read before the name was stored have none and are found after their library is read again.
     */
    fun byNames(type: MediaType, names: Set<String>, sources: Collection<SourceId>, hidden: Set<String> = emptySet()): List<MediaItem> {
        val wanted = names.filter { it.isNotEmpty() }
        if (sources.isEmpty() || wanted.isEmpty()) return emptyList()
        val sourceMarks = sources.joinToString(",") { "?" }
        val room = (MAX_ARGS - sources.size - hidden.size - 1).coerceAtLeast(1)
        val found = LinkedHashMap<MediaRef, MediaItem>()
        for (batch in wanted.chunked(room)) {
            val args = ArrayList<String>()
            args += type.name
            args += batch
            sources.mapTo(args) { it.value }
            args += hidden
            sql.query(
                "SELECT $SLIM FROM item WHERE type = ? AND name_key IN (${batch.joinToString(",") { "?" }}) AND source IN ($sourceMarks)${without(hidden)}",
                args,
            ) { c -> rows(c, type).forEach { found.putIfAbsent(it.ref, it) } }
        }
        return found.values.toList()
    }

    private fun rows(c: CatalogSql.Rows, type: MediaType): List<MediaItem> {
        val columns = columnsOf(c)
        val pool = ValuePool()
        return buildList { while (c.next()) item(c, type, columns, pool)?.let(::add) }
    }

    private fun columnsOf(c: CatalogSql.Rows): Map<String, Int> = HashMap<String, Int>().also { m -> c.columns.forEachIndexed { i, name -> m[name] = i } }

    /**
     * One row; columns the query left out read as absent. Null for a row missing its server, id or title, which is
     * skipped: one bad row shouldn't cost the rest of the read.
     */
    private fun item(c: CatalogSql.Rows, type: MediaType, columns: Map<String, Int>, pool: ValuePool): MediaItem? {
        fun at(name: String) = columns[name]?.takeUnless { c.isNull(it) }
        fun dbl(name: String) = at(name)?.let { c.double(it) }
        fun str(name: String) = at(name)?.let { c.string(it) }
        fun long(name: String) = at(name)?.let { c.long(it) }
        val watched = long("watched") == 1L
        val position = long("position") ?: 0
        val duration = long("duration")
        val lastWatched = long("last_watched")
        val source = str("source") ?: return null
        val id = str("id") ?: return null
        val title = str("title") ?: return null
        return MediaItem(
            ref = MediaRef(pool.source(source), id),
            type = type,
            title = title,
            year = long("year")?.toInt(),
            overview = str("overview"),
            artwork = Artwork(poster = str("poster"), backdrop = str("backdrop")),
            externalIds = ExternalIds(imdb = str("imdb"), tmdb = long("tmdb"), tvdb = long("tvdb")),
            watchState = if (!watched && position == 0L && duration == null && lastWatched == null) UNTOUCHED
            else WatchState(watched, position, duration, lastWatched),
            addedAtEpochMs = long("added_at"),
            contentRating = pool.text(str("content_rating")),
            genres = pool.genres(str("genres")),
            rating = dbl("rating"),
            ratings = pool.ratings(str("ratings")),
            resolution = pool.text(str("resolution")),
            edition = pool.text(str("edition")),
            hdr = pool.text(str("hdr")),
            audio = pool.text(str("audio")),
            subtitles = long("subtitles") == 1L,
            versionCount = long("version_count")?.toInt(),
            showStatus = pool.text(str("show_status")),
            unwatchedCount = long("unwatched")?.toInt(),
            bitrateKbps = long("bitrate")?.toInt(),
        )
    }

    companion object {
        /** Every column a whole-catalogue read needs: all but the overview and backdrop, the bulk of a row. */
        private const val SLIM = "source, id, title, year, added_at, poster, imdb, tmdb, tvdb, watched, position, " +
            "duration, genres, rating, content_rating, ratings, resolution, edition, hdr, audio, subtitles, " +
            "version_count, show_status, unwatched, bitrate"
        private const val EVERY = "$SLIM, overview, backdrop, type, library, sort_title"
        private const val COPIED = "$EVERY, name_key, res_rank, status_kind, critic, last_watched, gid"
        /** What [insert] writes, in its order. */
        private const val INSERTED = "source, id, library, type, title, sort_title, year, added_at, poster, backdrop, " +
            "overview, imdb, tmdb, tvdb, watched, position, duration, genres, rating, content_rating, ratings, resolution, " +
            "edition, hdr, audio, subtitles, version_count, show_status, unwatched, bitrate, name_key, " +
            "res_rank, status_kind, critic, last_watched"
        private const val FILL_BATCH = 1000
        /** Rows [forEachTitle] reads at a time: about a megabyte of titles. */
        private const val TITLE_PAGE = 1000
        /** Copies read per show wanted, so titles on several servers still fill the list. */
        private const val RECENT_COPIES = 4
        private val INSERTED_MARKS = INSERTED.split(",").joinToString(", ") { "?" }
        private const val MAX_ARGS = 500

        /**
         * How much wider than the library a one-library pass's span of rows may be before it goes through the library
         * index rather than walking the table: rows walked in order are cheaper than rows found through an index, so
         * the walk is given some room, but not so much that a small library spread through a large table is read whole.
         */
        private const val SPREAD = 4L
        private val UNTOUCHED = WatchState()

        fun encodeGenres(genres: List<String>): String? = genres.takeIf { it.isNotEmpty() }?.joinToString("|")
        fun decodeGenres(raw: String?): List<String> = raw?.split('|')?.filter { it.isNotBlank() }.orEmpty()

        /** "IMDB=7.8|RT_CRITIC=93"; unknown sources and bad numbers are skipped on read. */
        fun encodeRatings(ratings: List<Rating>): String? =
            ratings.takeIf { it.isNotEmpty() }?.joinToString("|") { "${it.source.name}=${it.value}" }

        fun decodeRatings(raw: String?): List<Rating> = raw?.split('|').orEmpty().mapNotNull { part ->
            val (name, value) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            val source = Rating.Source.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
            value.toFloatOrNull()?.let { Rating(source, it) }
        }

        /** "The Matrix" sorts under M, as in every media server. */
        fun sortTitle(title: String): String {
            val lower = title.trim().lowercase()
            for (article in listOf("the ", "a ", "an ")) if (lower.startsWith(article)) return lower.removePrefix(article)
            return lower
        }
    }
}
