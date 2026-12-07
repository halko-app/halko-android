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

    /** Replaces one library's items with what was read into the scratch table, all at once. */
    fun replaceFromStage(source: SourceId, library: String, now: Long) {
        val db = sql
        db.transaction {
            db.exec("DELETE FROM item WHERE source = ? AND library = ?", listOf(source.value, library))
            db.exec("INSERT OR REPLACE INTO item ($COPIED) SELECT $COPIED FROM item_stage")
            db.exec("DELETE FROM item_stage")
            db.exec("INSERT OR REPLACE INTO library_sync (source, library, synced_at) VALUES (?, ?, ?)", listOf(source.value, library, now))
        }
    }

    /** New titles found between full reads: added (or replaced) without touching the rest of [library]. */
    fun addItems(source: SourceId, library: String, items: List<MediaItem>) {
        val db = sql
        db.transaction { for (item in items) insert(db, source, library, item) }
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
            ),
        )
    }

    fun setWatched(ref: MediaRef, watched: Boolean) {
        sql.exec("UPDATE item SET watched = ?, position = 0 WHERE source = ? AND id = ?", listOf(if (watched) 1 else 0, ref.source.value, ref.itemId))
    }

    fun setProgress(ref: MediaRef, positionMs: Long) {
        sql.exec("UPDATE item SET position = ? WHERE source = ? AND id = ?", listOf(positionMs, ref.source.value, ref.itemId))
    }

    /** Drops libraries that no longer exist on a source. */
    fun keepLibraries(source: SourceId, libraries: Set<String>): Boolean {
        val db = sql
        val existing = db.query("SELECT DISTINCT library FROM library_sync WHERE source = ?", listOf(source.value)) { c ->
            buildList { while (c.next()) add(c.string(0)) }
        }
        val gone = existing - libraries
        gone.forEach { lib ->
            db.exec("DELETE FROM item WHERE source = ? AND library = ?", listOf(source.value, lib))
            db.exec("DELETE FROM library_sync WHERE source = ? AND library = ?", listOf(source.value, lib))
        }
        return gone.isNotEmpty()
    }

    fun lastSync(source: SourceId): Long? =
        sql.query("SELECT MIN(synced_at) FROM library_sync WHERE source = ?", listOf(source.value)) { c -> if (c.next()) c.longOrNull(0) else null }

    /** Every item of [type] on the given sources, without overviews or backdrops (see [details]). */
    fun items(type: MediaType, sources: Collection<SourceId>, hidden: Set<String> = emptySet()): List<MediaItem> {
        if (sources.isEmpty()) return emptyList()
        val placeholders = sources.joinToString(",") { "?" }
        return sql.query(
            "SELECT $SLIM FROM item WHERE type = ? AND source IN ($placeholders)${without(hidden)} ORDER BY sort_title",
            listOf(type.name) + sources.map { it.value } + hidden,
        ) { c -> rows(c, type) }
    }

    /** Every item in one server library (slim, as [items]), or null when that library hasn't been synced yet. */
    fun libraryItems(source: SourceId, library: String, type: MediaType): List<MediaItem>? {
        val synced = sql.query("SELECT 1 FROM library_sync WHERE source = ? AND library = ?", listOf(source.value, library)) { it.next() }
        if (!synced) return null
        return sql.query("SELECT $SLIM FROM item WHERE source = ? AND library = ? ORDER BY sort_title", listOf(source.value, library)) { c ->
            rows(c, type)
        }
    }

    /** A condition leaving out the libraries in [hidden] ("server/library"), whose values follow the query's own. */
    private fun without(hidden: Set<String>): String =
        if (hidden.isEmpty()) "" else " AND (source || '/' || library) NOT IN (${hidden.joinToString(",") { "?" }})"

    /** Forgets every library, as if none had been read. */
    fun clearAll() {
        val db = sql
        db.transaction {
            db.exec("DELETE FROM item")
            db.exec("DELETE FROM item_stage")
            db.exec("DELETE FROM library_sync")
        }
    }

    /** Forgets one library, as if it had never been read; true when there was something to forget. */
    fun dropLibrary(source: String, library: String): Boolean {
        val db = sql
        val rows = db.change("DELETE FROM item WHERE source = ? AND library = ?", listOf(source, library))
        return db.change("DELETE FROM library_sync WHERE source = ? AND library = ?", listOf(source, library)) + rows > 0
    }

    fun count(source: SourceId, library: String): Int =
        number("SELECT COUNT(*) FROM item WHERE source = ? AND library = ?", listOf(source.value, library))

    /** How many titles of [type] the given servers hold, less the [hidden] libraries. */
    fun count(type: MediaType, sources: Collection<SourceId>, hidden: Set<String> = emptySet()): Int {
        if (sources.isEmpty()) return 0
        val placeholders = sources.joinToString(",") { "?" }
        return number(
            "SELECT COUNT(*) FROM item WHERE type = ? AND source IN ($placeholders)${without(hidden)}",
            listOf(type.name) + sources.map { it.value } + hidden,
        )
    }

    /** Every title held, across every server. */
    fun count(): Int = number("SELECT COUNT(*) FROM item", emptyList())

    private fun number(query: String, args: List<String>): Int = sql.query(query, args) { c -> if (c.next()) c.long(0).toInt() else 0 }

    /** Just which titles one library holds. */
    fun libraryRefs(source: SourceId, library: String): List<MediaRef> =
        sql.query("SELECT id FROM item WHERE source = ? AND library = ?", listOf(source.value, library)) { c ->
            buildList { while (c.next()) add(MediaRef(source, c.string(0))) }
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

    /** Which servers have each catalogued title, for the poster server badges. */
    fun hosts(hidden: Set<String> = emptySet()): ServerHosts =
        sql.query("SELECT source, type, imdb, tmdb, tvdb FROM item WHERE 1${without(hidden)}", hidden.toList()) { c ->
            val pool = ValuePool()
            val hosts = ServerHosts.Builder()
            while (c.next()) {
                hosts.add(pool.source(c.string(0)), pool.text(c.string(1))!!, ExternalIds(c.stringOrNull(2), c.longOrNull(3), c.longOrNull(4)))
            }
            hosts.build()
        }

    /** Each title's age rating and genres in one library, for suggesting its side menu section. */
    fun libraryTitles(source: SourceId, library: String): List<Pair<String?, List<String>>> =
        sql.query("SELECT content_rating, genres FROM item WHERE source = ? AND library = ?", listOf(source.value, library)) { c ->
            val pool = ValuePool()
            buildList { while (c.next()) add(pool.text(c.stringOrNull(0)) to pool.genres(c.stringOrNull(1))) }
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
        val columns = HashMap<String, Int>()
        c.columns.forEachIndexed { i, name -> columns[name] = i }
        val pool = ValuePool()
        return buildList { while (c.next()) add(item(c, type, columns, pool)) }
    }

    /** One row; columns the query left out read as absent. */
    private fun item(c: CatalogSql.Rows, type: MediaType, columns: Map<String, Int>, pool: ValuePool): MediaItem {
        fun at(name: String) = columns[name]?.takeUnless { c.isNull(it) }
        fun dbl(name: String) = at(name)?.let { c.double(it) }
        fun str(name: String) = at(name)?.let { c.string(it) }
        fun long(name: String) = at(name)?.let { c.long(it) }
        val watched = long("watched") == 1L
        val position = long("position") ?: 0
        val duration = long("duration")
        return MediaItem(
            ref = MediaRef(pool.source(str("source")!!), str("id")!!),
            type = type,
            title = str("title")!!,
            year = long("year")?.toInt(),
            overview = str("overview"),
            artwork = Artwork(poster = str("poster"), backdrop = str("backdrop")),
            externalIds = ExternalIds(imdb = str("imdb"), tmdb = long("tmdb"), tvdb = long("tvdb")),
            watchState = if (!watched && position == 0L && duration == null) UNTOUCHED else WatchState(watched, position, duration),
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
        private const val COPIED = "$EVERY, name_key"
        /** What [insert] writes, in its order. */
        private const val INSERTED = "source, id, library, type, title, sort_title, year, added_at, poster, backdrop, " +
            "overview, imdb, tmdb, tvdb, watched, position, duration, genres, rating, content_rating, ratings, resolution, " +
            "edition, hdr, audio, subtitles, version_count, show_status, unwatched, bitrate, name_key"
        private val INSERTED_MARKS = INSERTED.split(",").joinToString(", ") { "?" }
        private const val MAX_ARGS = 500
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
