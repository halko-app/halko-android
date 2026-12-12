// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.data.catalog.CatalogSql

/**
 * Replaces one playlist's guide without holding the database while the guide downloads. Programmes go into a
 * staging table in short transactions as they arrive; [publish] swaps them in at the end, in one transaction that
 * never waits on the network. Until then, and for good if the download fails, the last complete guide stays.
 *
 * Use it from one thread at a time. It runs on [CatalogSql], so the tests run it on a desktop SQLite driver.
 */
internal class GuideImport(
    private val sql: CatalogSql,
    private val playlist: String,
    private val batchSize: Int = BATCH,
) : AutoCloseable {
    private val pending = ArrayList<Programme>(batchSize)
    private val names = HashMap<String, String>()
    private var done = false
    /** The last staged row of the guides kept so far: a guide that fails part-way drops the rows after it. */
    private var kept = 0L
    /** Guides kept so far, and the names the guide being read added (dropped with it if it fails). */
    private var guidesKept = 0
    private val newNames = ArrayList<String>()

    init {
        // Left by an import that was stopped part-way.
        sql.change("DELETE FROM programme_staging WHERE playlist = ?", listOf(playlist))
    }

    fun add(programme: Programme) {
        pending += programme
        if (pending.size >= batchSize) flush()
    }

    /** After each guide: [keep] its programmes, or drop those it staged before it failed. */
    fun guideEnd(keep: Boolean) {
        if (keep) {
            guidesKept++
            newNames.clear()
            flush()
            kept = sql.query("SELECT COALESCE(MAX(rowid), 0) FROM programme_staging WHERE playlist = ?", listOf(playlist)) { r ->
                r.next(); r.long(0)
            }
        } else {
            pending.clear()
            sql.change("DELETE FROM programme_staging WHERE playlist = ? AND rowid > ?", listOf(playlist, kept))
            newNames.forEach(names::remove)
            newNames.clear()
        }
    }

    /**
     * Whether publishing would empty a guide that has programmes: guides were read, but none brought any. A playlist
     * with no guide address reads none, and publishes its (empty) guide as before.
     */
    fun wouldEmpty(): Boolean {
        flush()
        if (guidesKept == 0) return false
        val staged = sql.query("SELECT 1 FROM programme_staging WHERE playlist = ? LIMIT 1", listOf(playlist)) { r -> r.next() }
        return !staged && sql.query("SELECT 1 FROM programme WHERE playlist = ? LIMIT 1", listOf(playlist)) { r -> r.next() }
    }

    /** A channel's name in the guide, for playlist channels that give no guide id. The first id for a name wins. */
    fun name(epgId: String, name: String) {
        if (names.putIfAbsent(name.lowercase(), epgId) == null) newNames += name.lowercase()
    }

    private fun flush() {
        if (pending.isEmpty()) return
        sql.transaction {
            // Many rows per statement: Android prepares a statement for every call. 9 values a row stays under the
            // 999 values a statement that Android 9's SQLite allows.
            pending.chunked(ROWS_PER_INSERT).forEach { rows ->
                sql.exec(
                    "INSERT INTO programme_staging (playlist, epg_id, start, stop, title, description, category, episode, icon) VALUES " +
                        rows.joinToString(",") { "(?,?,?,?,?,?,?,?,?)" },
                    rows.flatMap { p ->
                        listOf(playlist, p.channelEpgId, p.startEpochMs, p.endEpochMs, p.title, p.description, p.category, p.episodeLabel, p.icon)
                    },
                )
            }
        }
        pending.clear()
    }

    /** Makes the staged guide the playlist's guide and returns how many programmes it holds. */
    fun publish(): Int {
        flush()
        val count = sql.transaction {
            sql.change("DELETE FROM programme WHERE playlist = ?", listOf(playlist))
            // A guide that lists a programme twice keeps the first: one row per channel and start.
            val count = sql.change(
                "INSERT OR IGNORE INTO programme (playlist, epg_id, start, stop, title, description, category, episode, icon) " +
                    "SELECT playlist, epg_id, start, stop, title, description, category, episode, icon FROM programme_staging " +
                    "WHERE playlist = ? ORDER BY rowid",
                listOf(playlist),
            )
            sql.change("DELETE FROM programme_staging WHERE playlist = ?", listOf(playlist))
            matchByName()
            count
        }
        done = true
        return count
    }

    /**
     * Channels the playlist gives no guide id are matched to the guide by display name, again for each new guide. The
     * matches are kept in name_match, so a refresh whose guide download fails still has them ([keepNameMatches]).
     */
    private fun matchByName() {
        val byName = sql.query("SELECT channel_id FROM name_match WHERE playlist = ?", listOf(playlist)) { r ->
            buildSet { while (r.next()) add(r.string(0)) }
        }
        val channels = sql.query("SELECT id, name, epg_id FROM channel WHERE playlist = ?", listOf(playlist)) { r ->
            buildList { while (r.next()) add(Triple(r.string(0), r.string(1), r.stringOrNull(2))) }
        }
        sql.change("DELETE FROM name_match WHERE playlist = ?", listOf(playlist))
        channels.forEach { (id, name, epgId) ->
            if (epgId != null && id !in byName) return@forEach // the playlist's own id
            val matched = names[name.lowercase()]
            if (matched != epgId) sql.change("UPDATE channel SET epg_id = ? WHERE playlist = ? AND id = ?", listOf(matched, playlist, id))
            if (matched != null) sql.exec("INSERT INTO name_match (playlist, channel_id, epg_id) VALUES (?, ?, ?)", listOf(playlist, id, matched))
        }
    }

    /** Drops what was staged unless it was published; the playlist keeps its last complete guide. */
    override fun close() {
        if (done) return
        pending.clear()
        try {
            sql.change("DELETE FROM programme_staging WHERE playlist = ?", listOf(playlist))
        } catch (e: RuntimeException) {
            // A full disk, say: the next import clears it.
        }
    }

    companion object {
        /** Programmes written per transaction: short enough that other writers barely wait. */
        const val BATCH = 1_000
        private const val ROWS_PER_INSERT = 100

        /**
         * For a playlist refresh, before its channels are replaced: the guide ids the last good guide matched by name,
         * for the [channels] that still have no id of their own. Matches for any other channel are forgotten. Run it
         * inside the refresh's transaction.
         */
        fun keepNameMatches(sql: CatalogSql, playlist: String, channels: List<Channel>): Map<String, String> {
            val earlier = sql.query("SELECT channel_id, epg_id FROM name_match WHERE playlist = ?", listOf(playlist)) { r ->
                buildMap { while (r.next()) put(r.string(0), r.string(1)) }
            }
            val withoutId = channels.filter { it.epgId == null }.mapTo(HashSet()) { it.id }
            val kept = earlier.filterKeys { it in withoutId }
            if (kept.size != earlier.size) {
                sql.change("DELETE FROM name_match WHERE playlist = ?", listOf(playlist))
                kept.forEach { (id, epgId) ->
                    sql.exec("INSERT INTO name_match (playlist, channel_id, epg_id) VALUES (?, ?, ?)", listOf(playlist, id, epgId))
                }
            }
            return kept
        }

        /**
         * Added at version 5: the staging table (no index: rows are only ever read back in full), the channels matched
         * to the guide by name, and one programme per channel and start (screens key their rows by it), with any copies
         * already stored removed first.
         */
        val VERSION_5 = listOf(
            "DELETE FROM programme WHERE rowid NOT IN (SELECT MIN(rowid) FROM programme GROUP BY playlist, epg_id, start)",
            "DROP INDEX IF EXISTS programme_lookup",
            "CREATE UNIQUE INDEX IF NOT EXISTS programme_slot ON programme (playlist, epg_id, start)",
            """CREATE TABLE IF NOT EXISTS programme_staging (playlist TEXT NOT NULL, epg_id TEXT NOT NULL,
               start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL, description TEXT, category TEXT,
               episode TEXT, icon TEXT)""",
            """CREATE TABLE IF NOT EXISTS name_match (playlist TEXT NOT NULL, channel_id TEXT NOT NULL, epg_id TEXT NOT NULL,
               PRIMARY KEY (playlist, channel_id))""",
        )
    }
}
