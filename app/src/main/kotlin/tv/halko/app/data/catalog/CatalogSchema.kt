// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/** The catalogue's tables, and how an older copy is brought up to date. */
object CatalogSchema {
    const val VERSION = 9

    fun create(sql: CatalogSql) {
        createItems(sql, "item")
        sql.exec("CREATE INDEX item_type ON item (type, sort_title)")
        createIdIndexes(sql)
        createNameIndex(sql)
        createGroupTables(sql)
        finishUpgrade(sql)
        sql.exec("CREATE TABLE library_sync (source TEXT NOT NULL, library TEXT NOT NULL, synced_at INTEGER NOT NULL, reader TEXT, PRIMARY KEY (source, library))")
    }

    /** A scratch copy of the item table that a library is read into before it replaces the old one. */
    fun opened(sql: CatalogSql) {
        sql.exec("DROP TABLE IF EXISTS item_stage")
        createItems(sql, "item_stage")
    }

    /** The catalogue is a cache: drops everything and starts again. */
    fun rebuild(sql: CatalogSql) {
        sql.exec("DROP TABLE IF EXISTS item")
        sql.exec("DROP TABLE IF EXISTS library_sync")
        sql.exec("DROP TABLE IF EXISTS item_genre")
        create(sql)
    }

    /** An upgrade that fails (a full disk while an index is built) starts the cache again rather than stop the app opening. */
    fun upgradeOrRebuild(sql: CatalogSql, oldVersion: Int, failed: (RuntimeException) -> Unit = {}) {
        try {
            upgrade(sql, oldVersion)
        } catch (e: RuntimeException) {
            failed(e)
            rebuild(sql)
        }
    }

    fun upgrade(sql: CatalogSql, oldVersion: Int) {
        if (oldVersion < 2) {
            // v2: genres, rating and content rating for the library filters. Forget sync times so every library is
            // re-read and the new columns fill in.
            sql.exec("ALTER TABLE item ADD COLUMN genres TEXT")
            sql.exec("ALTER TABLE item ADD COLUMN rating REAL")
            sql.exec("ALTER TABLE item ADD COLUMN content_rating TEXT")
            sql.exec("DELETE FROM library_sync")
        }
        if (oldVersion < 3) {
            // v3: per-source scores, resolution and edition for poster overlays.
            sql.exec("ALTER TABLE item ADD COLUMN ratings TEXT")
            sql.exec("ALTER TABLE item ADD COLUMN resolution TEXT")
            sql.exec("ALTER TABLE item ADD COLUMN edition TEXT")
            sql.exec("DELETE FROM library_sync")
        }
        if (oldVersion < 4) {
            // v4: the rest of the poster badges (HDR, audio, CC, versions), show status and unwatched episodes.
            sql.exec("ALTER TABLE item ADD COLUMN hdr TEXT")
            sql.exec("ALTER TABLE item ADD COLUMN audio TEXT")
            sql.exec("ALTER TABLE item ADD COLUMN subtitles INTEGER NOT NULL DEFAULT 0")
            sql.exec("ALTER TABLE item ADD COLUMN version_count INTEGER")
            sql.exec("ALTER TABLE item ADD COLUMN show_status TEXT")
            sql.exec("ALTER TABLE item ADD COLUMN unwatched INTEGER")
            sql.exec("DELETE FROM library_sync")
        }
        if (oldVersion < 5) {
            // v5: film bitrates, for sorting.
            sql.exec("ALTER TABLE item ADD COLUMN bitrate INTEGER")
            sql.exec("DELETE FROM library_sync")
        }
        if (oldVersion < 6) {
            // v6: indexes on the external ids, so a list's titles are looked up instead of the catalogue being read.
            createIdIndexes(sql)
        }
        if (oldVersion < 7) {
            // v7: a stored name, indexed, for lists matched by title. Forget sync times so every library is read
            // again and the names fill in.
            sql.exec("ALTER TABLE item ADD COLUMN name_key TEXT")
            createNameIndex(sql)
            sql.exec("DELETE FROM library_sync")
        }
        if (oldVersion < 8) {
            // v8: each title's merged-title number, values for filters and sorts, and genres in their own table. In
            // place, without reading the servers again: CatalogStore.fill works the new values out afterwards, and
            // when each title was last watched arrives with its library's next read.
            // The index over every title's library and name is built by the fill, not here: on a large catalogue it
            // takes a while, and the database can't be opened until this returns.
            for (column in NEW_IN_8) sql.exec("ALTER TABLE item ADD COLUMN $column")
            // A newer build that was gone back from may have left these behind; the stage is made again on opening.
            sql.exec("DROP TABLE IF EXISTS item_genre")
            sql.exec("DROP TABLE IF EXISTS item_stage")
            createGroupTables(sql)
        }
        if (oldVersion < 9) {
            // v9: which of a server's users each library was read as. Unknown for libraries read before, which aren't
            // shown for a server whose user can change until they are read again (see CatalogStore.readByOthers).
            sql.exec("ALTER TABLE library_sync ADD COLUMN reader TEXT")
        }
    }

    /** What an upgrade leaves to [CatalogStore.fill]: indexes that take long to build. */
    fun finishUpgrade(sql: CatalogSql) {
        sql.exec("CREATE INDEX IF NOT EXISTS item_library ON item (source, library, sort_title)")
    }

    /** Whether [finishUpgrade] has run (a new catalogue runs it when it is made). */
    fun upgradeFinished(sql: CatalogSql): Boolean =
        sql.query("SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = 'item_library'") { it.next() }

    /** The columns version 8 added to the item table. */
    private val NEW_IN_8 = listOf("gid INTEGER", "res_rank INTEGER", "status_kind INTEGER", "critic REAL", "last_watched INTEGER")

    /** The merged-title number's index, and each title's genres (key in lower case, name as the server wrote it). */
    private fun createGroupTables(sql: CatalogSql) {
        sql.exec("CREATE INDEX item_type_gid ON item (type, gid)")
        sql.exec(
            "CREATE TABLE item_genre (source TEXT NOT NULL, id TEXT NOT NULL, key TEXT NOT NULL, name TEXT NOT NULL, " +
                "PRIMARY KEY (source, id, key)) WITHOUT ROWID",
        )
        sql.exec("CREATE INDEX item_genre_key ON item_genre (key)")
    }

    private fun createItems(sql: CatalogSql, table: String) {
        sql.exec(
            """CREATE TABLE $table (source TEXT NOT NULL, id TEXT NOT NULL, library TEXT NOT NULL, type TEXT NOT NULL,
               title TEXT NOT NULL, sort_title TEXT NOT NULL, year INTEGER, added_at INTEGER, poster TEXT, backdrop TEXT,
               overview TEXT, imdb TEXT, tmdb INTEGER, tvdb INTEGER, watched INTEGER NOT NULL DEFAULT 0,
               position INTEGER NOT NULL DEFAULT 0, duration INTEGER, genres TEXT, rating REAL, content_rating TEXT,
               ratings TEXT, resolution TEXT, edition TEXT, hdr TEXT, audio TEXT, subtitles INTEGER NOT NULL DEFAULT 0,
               version_count INTEGER, show_status TEXT, unwatched INTEGER, bitrate INTEGER, name_key TEXT, ${NEW_IN_8.joinToString(", ")},
               PRIMARY KEY (source, id))""",
        )
    }

    /** Lets a title be found by an external id without reading the whole table. */
    private fun createIdIndexes(sql: CatalogSql) {
        sql.exec("CREATE INDEX IF NOT EXISTS item_imdb ON item (type, imdb)")
        sql.exec("CREATE INDEX IF NOT EXISTS item_tmdb ON item (type, tmdb)")
        sql.exec("CREATE INDEX IF NOT EXISTS item_tvdb ON item (type, tvdb)")
    }

    /** Lets a title be found by its stored name ([TitleKey]) without reading the whole table. */
    private fun createNameIndex(sql: CatalogSql) {
        sql.exec("CREATE INDEX IF NOT EXISTS item_name ON item (type, name_key)")
    }
}
