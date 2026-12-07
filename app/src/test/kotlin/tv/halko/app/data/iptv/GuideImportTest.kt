// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Programme
import tv.halko.app.data.catalog.JdbcCatalogSql
import java.io.File
import java.sql.DriverManager

/** The guide import on a desktop SQLite driver: what readers see while a guide downloads, and after it fails. */
class GuideImportTest {
    private val file = File.createTempFile("iptv", ".db").also { it.deleteOnExit() }
    private val sql = JdbcCatalogSql("jdbc:sqlite:${file.path}")

    init {
        sql.exec(
            """CREATE TABLE programme (playlist TEXT NOT NULL, epg_id TEXT NOT NULL, start INTEGER NOT NULL,
               stop INTEGER NOT NULL, title TEXT NOT NULL, description TEXT, category TEXT, episode TEXT, icon TEXT)""",
        )
        sql.exec("CREATE INDEX programme_lookup ON programme (playlist, epg_id, start)")
        sql.exec(
            """CREATE TABLE channel (playlist TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, epg_id TEXT,
               PRIMARY KEY (playlist, id))""",
        )
        GuideImport.TABLES.forEach { sql.exec(it) }
    }

    @After fun close() {
        sql.close()
        file.delete()
    }

    private fun programme(epgId: String, hour: Int, title: String = "Show $hour") =
        Programme(epgId, startEpochMs = hour * HOUR, endEpochMs = (hour + 1) * HOUR, title = title)

    private fun titles(playlist: String = "p"): List<String> =
        sql.query("SELECT title FROM programme WHERE playlist = ? ORDER BY start", listOf(playlist)) { r ->
            buildList { while (r.next()) add(r.string(0)) }
        }

    private fun count(table: String): Int = sql.query("SELECT COUNT(*) FROM $table") { r -> r.next(); r.long(0).toInt() }

    private fun publish(vararg programmes: Programme, playlist: String = "p"): Int = GuideImport(sql, playlist).use { guide ->
        programmes.forEach(guide::add)
        guide.publish()
    }

    @Test fun publishingReplacesThePlaylistsGuideOnly() {
        publish(programme("den", 1, "Old"))
        publish(programme("den", 1, "Other playlist"), playlist = "q")
        assertEquals(2, publish(programme("den", 2, "New"), programme("den", 3, "Newer")))
        assertEquals(listOf("New", "Newer"), titles())
        assertEquals(listOf("Other playlist"), titles("q"))
        assertEquals(0, count("programme_staging"))
    }

    @Test fun aLargeGuideIsWrittenWhole() {
        assertEquals(2_345, publish(*Array(2_345) { programme("den", it) }))
        assertEquals(2_345, titles().size)
    }

    @Test fun aFailedDownloadKeepsTheLastGuide() {
        publish(programme("den", 1, "Old"))
        GuideImport(sql, "p", batchSize = 2).use { guide ->
            (1..5).forEach { guide.add(programme("den", it, "Half")) }
            // The download fails here: publish is never reached.
        }
        assertEquals(listOf("Old"), titles())
        assertEquals(0, count("programme_staging"))
    }

    @Test fun nothingIsHeldWhileTheDownloadRuns() {
        publish(programme("den", 1, "Old"))
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { other ->
            GuideImport(sql, "p", batchSize = 10).use { guide ->
                (1..25).forEach { guide.add(programme("den", it)) }
                // Between programmes no transaction is open, so another connection reads the old guide and can write.
                assertTrue(sql.connection.autoCommit)
                other.createStatement().use { st ->
                    st.executeQuery("SELECT title FROM programme").use { rs -> rs.next(); assertEquals("Old", rs.getString(1)) }
                    st.executeUpdate("INSERT INTO channel (playlist, id, name) VALUES ('p', 'x', 'Den')")
                }
                guide.publish()
            }
        }
        assertEquals(25, titles().size)
    }

    @Test fun anImportStoppedPartWayIsClearedByTheNext() {
        GuideImport(sql, "p", batchSize = 1).add(programme("den", 1, "Left behind")) // never closed: the app stopped
        assertEquals(1, count("programme_staging"))
        publish(programme("den", 2, "Fresh"))
        assertEquals(listOf("Fresh"), titles())
    }

    @Test fun channelsWithoutAGuideIdAreMatchedByName() {
        sql.exec("INSERT INTO channel (playlist, id, name) VALUES ('p', '7', 'Den One')")
        GuideImport(sql, "p").use { guide ->
            guide.name("den.one", "DEN ONE")
            guide.add(programme("den.one", 1))
            guide.publish()
        }
        assertEquals("den.one", sql.query("SELECT epg_id FROM channel WHERE id = '7'") { r -> r.next(); r.string(0) })
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
