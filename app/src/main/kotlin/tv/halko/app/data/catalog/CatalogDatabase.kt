// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.Rating
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import tv.halko.app.core.model.Artwork
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState

/**
 * Local copy of every movie and show on every server, so the merged library can be
 * sorted and filtered instantly and works while a server is offline.
 * All methods block; call them off the main thread.
 */
class CatalogDatabase(context: Context) : SQLiteOpenHelper(context, "catalog.db", null, 7) {

    override fun onCreate(db: SQLiteDatabase) {
        createItems(db, "item")
        db.execSQL("CREATE INDEX item_type ON item (type, sort_title)")
        createIdIndexes(db)
        createNameIndex(db)
        db.execSQL("CREATE TABLE library_sync (source TEXT NOT NULL, library TEXT NOT NULL, synced_at INTEGER NOT NULL, PRIMARY KEY (source, library))")
    }

    /** Lets a title be found by an external id without reading the whole table. */
    private fun createIdIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS item_imdb ON item (type, imdb)")
        db.execSQL("CREATE INDEX IF NOT EXISTS item_tmdb ON item (type, tmdb)")
        db.execSQL("CREATE INDEX IF NOT EXISTS item_tvdb ON item (type, tvdb)")
    }

    /** Lets a title be found by its stored name ([TitleKey]) without reading the whole table. */
    private fun createNameIndex(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS item_name ON item (type, name_key)")
    }

    private fun createItems(db: SQLiteDatabase, table: String) {
        db.execSQL(
            """CREATE TABLE $table (source TEXT NOT NULL, id TEXT NOT NULL, library TEXT NOT NULL, type TEXT NOT NULL,
               title TEXT NOT NULL, sort_title TEXT NOT NULL, year INTEGER, added_at INTEGER, poster TEXT, backdrop TEXT,
               overview TEXT, imdb TEXT, tmdb INTEGER, tvdb INTEGER, watched INTEGER NOT NULL DEFAULT 0,
               position INTEGER NOT NULL DEFAULT 0, duration INTEGER, genres TEXT, rating REAL, content_rating TEXT,
               ratings TEXT, resolution TEXT, edition TEXT, hdr TEXT, audio TEXT, subtitles INTEGER NOT NULL DEFAULT 0,
               version_count INTEGER, show_status TEXT, unwatched INTEGER, bitrate INTEGER, name_key TEXT, PRIMARY KEY (source, id))""",
        )
    }

    /** A scratch copy of the item table that a library is read into before it replaces the old one. */
    override fun onOpen(db: SQLiteDatabase) {
        if (db.isReadOnly) return
        db.execSQL("DROP TABLE IF EXISTS item_stage")
        createItems(db, "item_stage")
    }

    /** The catalog is a cache: after going back to an older build, start it again rather than crash. */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = rebuild(db)

    private fun rebuild(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS item")
        db.execSQL("DROP TABLE IF EXISTS library_sync")
        onCreate(db)
    }

    /** An upgrade that fails (a full disk while an index is built) starts the cache again rather than stop the app opening. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        try {
            upgrade(db, oldVersion)
        } catch (e: android.database.SQLException) {
            android.util.Log.w("CatalogRead", "upgrade from $oldVersion failed, rebuilding the catalogue", e)
            rebuild(db)
        }
    }

    private fun upgrade(db: SQLiteDatabase, oldVersion: Int) {
        if (oldVersion < 2) {
            // v2: genres, rating and content rating for the library filters. Forget sync times so every library is
            // re-read and the new columns fill in.
            db.execSQL("ALTER TABLE item ADD COLUMN genres TEXT")
            db.execSQL("ALTER TABLE item ADD COLUMN rating REAL")
            db.execSQL("ALTER TABLE item ADD COLUMN content_rating TEXT")
            db.execSQL("DELETE FROM library_sync")
        }
        if (oldVersion < 3) {
            // v3: per-source scores, resolution and edition for poster overlays.
            db.execSQL("ALTER TABLE item ADD COLUMN ratings TEXT")
            db.execSQL("ALTER TABLE item ADD COLUMN resolution TEXT")
            db.execSQL("ALTER TABLE item ADD COLUMN edition TEXT")
            db.execSQL("DELETE FROM library_sync")
        }
        if (oldVersion < 4) {
            // v4: the rest of the poster badges (HDR, audio, CC, versions), show status and unwatched episodes.
            db.execSQL("ALTER TABLE item ADD COLUMN hdr TEXT")
            db.execSQL("ALTER TABLE item ADD COLUMN audio TEXT")
            db.execSQL("ALTER TABLE item ADD COLUMN subtitles INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE item ADD COLUMN version_count INTEGER")
            db.execSQL("ALTER TABLE item ADD COLUMN show_status TEXT")
            db.execSQL("ALTER TABLE item ADD COLUMN unwatched INTEGER")
            db.execSQL("DELETE FROM library_sync")
        }
        if (oldVersion < 5) {
            // v5: film bitrates, for sorting.
            db.execSQL("ALTER TABLE item ADD COLUMN bitrate INTEGER")
            db.execSQL("DELETE FROM library_sync")
        }
        if (oldVersion < 6) {
            // v6: indexes on the external ids, so a list's titles are looked up instead of the catalogue being read.
            createIdIndexes(db)
        }
        if (oldVersion < 7) {
            // v7: a stored name, indexed, for lists matched by title. Forget sync times so every library is read
            // again and the names fill in.
            db.execSQL("ALTER TABLE item ADD COLUMN name_key TEXT")
            createNameIndex(db)
            db.execSQL("DELETE FROM library_sync")
        }
    }

    /** Empties the scratch table before a library is read into it. */
    fun clearStage() {
        writableDatabase.delete("item_stage", null, null)
    }

    /** One batch of the library being read. */
    fun stage(source: SourceId, library: String, items: List<MediaItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (item in items) insert(db, source, library, item, "item_stage")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Replaces one library's items with what was read into the scratch table, all at once. */
    fun replaceFromStage(source: SourceId, library: String, now: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("item", "source = ? AND library = ?", arrayOf(source.value, library))
            db.execSQL("INSERT OR REPLACE INTO item ($COPIED) SELECT $COPIED FROM item_stage")
            db.delete("item_stage", null, null)
            db.insertWithOnConflict("library_sync", null, ContentValues().apply {
                put("source", source.value); put("library", library); put("synced_at", now)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** New titles found between full reads: added (or replaced) without touching the rest of [library]. */
    fun addItems(source: SourceId, library: String, items: List<MediaItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (item in items) insert(db, source, library, item)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Which of [ids] [library] already holds. */
    fun knownIds(source: SourceId, library: String, ids: Collection<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        val marks = ids.joinToString(",") { "?" }
        return readableDatabase.rawQuery(
            "SELECT id FROM item WHERE source = ? AND library = ? AND id IN ($marks)",
            arrayOf(source.value, library) + ids.toTypedArray(),
        ).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
    }

    private fun insert(db: SQLiteDatabase, source: SourceId, library: String, item: MediaItem, table: String = "item") {
        db.insertWithOnConflict(table, null, ContentValues().apply {
            put("source", source.value); put("id", item.ref.itemId); put("library", library); put("type", item.type.name)
            put("title", item.title); put("sort_title", sortTitle(item.title)); put("year", item.year)
            put("added_at", item.addedAtEpochMs); put("poster", item.artwork.poster); put("backdrop", item.artwork.backdrop)
            put("overview", item.overview); put("imdb", item.externalIds.imdb); put("tmdb", item.externalIds.tmdb)
            put("tvdb", item.externalIds.tvdb); put("watched", if (item.watchState.watched) 1 else 0)
            put("position", item.watchState.positionMs); put("duration", item.watchState.durationMs)
            put("genres", encodeGenres(item.genres)); put("rating", item.rating); put("content_rating", item.contentRating)
            put("ratings", encodeRatings(item.ratings)); put("resolution", item.resolution); put("edition", item.edition)
            put("hdr", item.hdr); put("audio", item.audio); put("subtitles", if (item.subtitles) 1 else 0)
            put("version_count", item.versionCount); put("show_status", item.showStatus); put("unwatched", item.unwatchedCount)
            put("bitrate", item.bitrateKbps); put("name_key", TitleKey.stored(item.title))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun setWatched(ref: MediaRef, watched: Boolean) {
        writableDatabase.update(
            "item", ContentValues().apply { put("watched", if (watched) 1 else 0); put("position", 0) },
            "source = ? AND id = ?", arrayOf(ref.source.value, ref.itemId),
        )
    }

    fun setProgress(ref: MediaRef, positionMs: Long) {
        writableDatabase.update(
            "item", ContentValues().apply { put("position", positionMs) }, "source = ? AND id = ?", arrayOf(ref.source.value, ref.itemId),
        )
    }

    /** Drops libraries that no longer exist on a source. */
    fun keepLibraries(source: SourceId, libraries: Set<String>): Boolean {
        val db = writableDatabase
        val existing = db.rawQuery("SELECT DISTINCT library FROM library_sync WHERE source = ?", arrayOf(source.value)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        val gone = existing - libraries
        gone.forEach { lib ->
            db.delete("item", "source = ? AND library = ?", arrayOf(source.value, lib))
            db.delete("library_sync", "source = ? AND library = ?", arrayOf(source.value, lib))
        }
        return gone.isNotEmpty()
    }

    fun lastSync(source: SourceId): Long? = readableDatabase.rawQuery(
        "SELECT MIN(synced_at) FROM library_sync WHERE source = ?", arrayOf(source.value),
    ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    /** Every item of [type] on the given sources, without overviews or backdrops (see [details]). */
    fun items(type: MediaType, sources: Collection<SourceId>, hidden: Set<String> = emptySet()): List<MediaItem> {
        if (sources.isEmpty()) return emptyList()
        val placeholders = sources.joinToString(",") { "?" }
        return readableDatabase.rawQuery(
            "SELECT $SLIM FROM item WHERE type = ? AND source IN ($placeholders)${without(hidden)} ORDER BY sort_title",
            (listOf(type.name) + sources.map { it.value } + hidden).toTypedArray(),
        ).use { c -> rows(c, type) }
    }

    /** Every item in one server library (slim, as [items]), or null when that library hasn't been synced yet. */
    fun libraryItems(source: SourceId, library: String, type: MediaType): List<MediaItem>? {
        val synced = readableDatabase.rawQuery(
            "SELECT 1 FROM library_sync WHERE source = ? AND library = ?", arrayOf(source.value, library),
        ).use { it.moveToFirst() }
        if (!synced) return null
        return readableDatabase.rawQuery(
            "SELECT $SLIM FROM item WHERE source = ? AND library = ? ORDER BY sort_title",
            arrayOf(source.value, library),
        ).use { c -> rows(c, type) }
    }

    /** A condition leaving out the libraries in [hidden] ("server/library"), whose values follow the query's own. */
    private fun without(hidden: Set<String>): String =
        if (hidden.isEmpty()) "" else " AND (source || '/' || library) NOT IN (${hidden.joinToString(",") { "?" }})"

    /** Forgets every library, as if none had been read. */
    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("item", null, null)
            db.delete("item_stage", null, null)
            db.delete("library_sync", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Forgets one library, as if it had never been read; true when there was something to forget. */
    fun dropLibrary(source: String, library: String): Boolean {
        val db = writableDatabase
        val rows = db.delete("item", "source = ? AND library = ?", arrayOf(source, library))
        return db.delete("library_sync", "source = ? AND library = ?", arrayOf(source, library)) + rows > 0
    }

    fun count(source: SourceId, library: String): Int =
        number("SELECT COUNT(*) FROM item WHERE source = ? AND library = ?", arrayOf(source.value, library))

    /** How many titles of [type] the given servers hold, less the [hidden] libraries. */
    fun count(type: MediaType, sources: Collection<SourceId>, hidden: Set<String> = emptySet()): Int {
        if (sources.isEmpty()) return 0
        val placeholders = sources.joinToString(",") { "?" }
        return number(
            "SELECT COUNT(*) FROM item WHERE type = ? AND source IN ($placeholders)${without(hidden)}",
            (listOf(type.name) + sources.map { it.value } + hidden).toTypedArray(),
        )
    }

    /** Every title held, across every server. */
    fun count(): Int = number("SELECT COUNT(*) FROM item", emptyArray())

    private fun number(sql: String, args: Array<String>): Int =
        readableDatabase.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Just which titles one library holds. */
    fun libraryRefs(source: SourceId, library: String): List<MediaRef> =
        readableDatabase.rawQuery("SELECT id FROM item WHERE source = ? AND library = ?", arrayOf(source.value, library)).use { c ->
            buildList { while (c.moveToNext()) add(MediaRef(source, c.getString(0))) }
        }

    /** The overviews and backdrops the slim reads leave out, for [refs]. */
    fun details(refs: Collection<MediaRef>): Map<MediaRef, Hydration.Details> {
        val found = HashMap<MediaRef, Hydration.Details>()
        for ((source, theirs) in refs.groupBy { it.source }) {
            for (chunk in theirs.map { it.itemId }.distinct().chunked(MAX_ARGS)) {
                val marks = chunk.joinToString(",") { "?" }
                readableDatabase.rawQuery(
                    "SELECT id, overview, backdrop FROM item WHERE source = ? AND id IN ($marks)",
                    arrayOf(source.value) + chunk.toTypedArray(),
                ).use { c ->
                    while (c.moveToNext()) {
                        found[MediaRef(source, c.getString(0))] =
                            Hydration.Details(if (c.isNull(1)) null else c.getString(1), if (c.isNull(2)) null else c.getString(2))
                    }
                }
            }
        }
        return found
    }

    /** Which servers have each catalogued title, for the poster server badges. */
    fun hosts(hidden: Set<String> = emptySet()): ServerHosts = readableDatabase.rawQuery(
        "SELECT source, type, imdb, tmdb, tvdb FROM item WHERE 1${without(hidden)}", hidden.toTypedArray(),
    ).use { c ->
        val pool = ValuePool()
        val hosts = ServerHosts.Builder()
        fun str(i: Int) = if (c.isNull(i)) null else c.getString(i)
        while (c.moveToNext()) {
            hosts.add(pool.source(c.getString(0)), pool.text(c.getString(1))!!, ExternalIds(str(2), str(3)?.toLongOrNull(), str(4)?.toLongOrNull()))
        }
        hosts.build()
    }

    /** Every copy of a title on the given sources, matched on any shared IMDb / TMDB / TVDB id. */
    /** Each title's age rating and genres in one library, for suggesting its side menu section. */
    fun libraryTitles(source: SourceId, library: String): List<Pair<String?, List<String>>> =
        readableDatabase.rawQuery("SELECT content_rating, genres FROM item WHERE source = ? AND library = ?", arrayOf(source.value, library)).use { c ->
            val pool = ValuePool()
            buildList {
                while (c.moveToNext()) {
                    add(pool.text(if (c.isNull(0)) null else c.getString(0)) to pool.genres(if (c.isNull(1)) null else c.getString(1)))
                }
            }
        }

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
        return readableDatabase.rawQuery(
            "SELECT * FROM item WHERE type = ? AND (${clauses.joinToString(" OR ")}) AND source IN ($placeholders)${without(hidden)}",
            args.toTypedArray(),
        ).use { c -> rows(c, type) }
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
                readableDatabase.rawQuery(
                    "SELECT $SLIM FROM item WHERE type = ? AND $column IN (${batch.joinToString(",") { "?" }}) AND source IN ($sourceMarks)${without(hidden)}",
                    args.toTypedArray(),
                ).use { c -> rows(c, type).forEach { found.putIfAbsent(it.ref, it) } }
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
            readableDatabase.rawQuery(
                "SELECT $SLIM FROM item WHERE type = ? AND name_key IN (${batch.joinToString(",") { "?" }}) AND source IN ($sourceMarks)${without(hidden)}",
                args.toTypedArray(),
            ).use { c -> rows(c, type).forEach { found.putIfAbsent(it.ref, it) } }
        }
        return found.values.toList()
    }

    private fun rows(c: Cursor, type: MediaType): List<MediaItem> {
        val columns = HashMap<String, Int>()
        c.columnNames.forEachIndexed { i, name -> columns[name] = i }
        val pool = ValuePool()
        return buildList(c.count) { while (c.moveToNext()) add(item(c, type, columns, pool)) }
    }

    /** One row; columns the query left out read as absent. */
    private fun item(c: Cursor, type: MediaType, columns: Map<String, Int>, pool: ValuePool): MediaItem {
        fun at(name: String) = columns[name]?.takeUnless { c.isNull(it) }
        fun dbl(name: String) = at(name)?.let { c.getDouble(it) }
        fun str(name: String) = at(name)?.let { c.getString(it) }
        fun long(name: String) = at(name)?.let { c.getLong(it) }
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
