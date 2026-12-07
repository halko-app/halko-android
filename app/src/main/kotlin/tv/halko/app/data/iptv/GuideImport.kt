// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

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

    init {
        // Left by an import that was stopped part-way.
        sql.change("DELETE FROM programme_staging WHERE playlist = ?", listOf(playlist))
    }

    fun add(programme: Programme) {
        pending += programme
        if (pending.size >= batchSize) flush()
    }

    /** A channel's name in the guide, for playlist channels that give no guide id. The first id for a name wins. */
    fun name(epgId: String, name: String) {
        names.putIfAbsent(name.lowercase(), epgId)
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
            val count = sql.change(
                "INSERT INTO programme (playlist, epg_id, start, stop, title, description, category, episode, icon) " +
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

    /** Channels without a guide id are matched to the guide by display name. */
    private fun matchByName() {
        val unmatched = sql.query("SELECT id, name FROM channel WHERE playlist = ? AND epg_id IS NULL", listOf(playlist)) { r ->
            buildList { while (r.next()) add(r.string(0) to r.string(1)) }
        }
        unmatched.forEach { (id, name) ->
            val epgId = names[name.lowercase()] ?: return@forEach
            sql.change("UPDATE channel SET epg_id = ? WHERE playlist = ? AND id = ?", listOf(epgId, playlist, id))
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

        /** The staging table, added at version 5. It has no index: rows are only ever read back in full. */
        val TABLES = listOf(
            """CREATE TABLE IF NOT EXISTS programme_staging (playlist TEXT NOT NULL, epg_id TEXT NOT NULL,
               start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL, description TEXT, category TEXT,
               episode TEXT, icon TEXT)""",
        )
    }
}
