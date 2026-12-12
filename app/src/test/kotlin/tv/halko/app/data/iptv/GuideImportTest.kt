// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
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
        GuideImport.VERSION_5.forEach { sql.exec(it) }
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

    @Test fun aGuideThatFailsPartWayLeavesNothingBehind() {
        val count = GuideImport(sql, "p", batchSize = 2).use { guide ->
            guide.add(programme("den", 1, "Kept"))
            guide.guideEnd(true)
            repeat(3) { guide.add(programme("den", 2 + it, "Broken")) } // two of them written already
            guide.guideEnd(false)
            guide.add(programme("den", 2, "Second guide"))
            guide.guideEnd(true)
            guide.publish()
        }
        assertEquals(2, count)
        assertEquals(listOf("Kept", "Second guide"), titles())
    }

    @Test fun anEmptyGuideNeverEmptiesOneWithProgrammes() {
        // No guide read at all (a playlist without one): nothing to keep.
        GuideImport(sql, "p").use { assertEquals(false, it.wouldEmpty()) }
        publish(programme("den", 1, "Old"))
        GuideImport(sql, "p").use { guide ->
            assertEquals(false, guide.wouldEmpty())
            guide.guideEnd(true)
            assertTrue(guide.wouldEmpty())
            guide.add(programme("den", 2))
            assertEquals(false, guide.wouldEmpty())
        }
    }

    @Test fun aGuideThatFailsTakesItsChannelNamesWithIt() {
        sql.exec("INSERT INTO channel (playlist, id, name, epg_id) VALUES ('p', 'c1', 'News', NULL)")
        GuideImport(sql, "p").use { guide ->
            guide.name("old.news", "News")
            guide.guideEnd(false)
            guide.name("new.news", "News")
            guide.add(programme("new.news", 1))
            guide.guideEnd(true)
            guide.publish()
        }
        assertEquals("new.news", sql.query("SELECT epg_id FROM channel WHERE id = 'c1'") { r -> r.next(); r.string(0) })
    }

    @Test fun aProgrammeListedTwiceIsKeptOnce() {
        assertEquals(2, publish(programme("den", 1, "First copy"), programme("den", 1, "Second copy"), programme("den", 2)))
        assertEquals(listOf("First copy", "Show 2"), titles())
    }

    @Test fun theUpgradeDropsCopiesAlreadyStored() {
        sql.exec("DROP INDEX programme_slot")
        repeat(2) { sql.exec("INSERT INTO programme (playlist, epg_id, start, stop, title) VALUES ('p', 'den', 0, 1, 'Twice')") }
        GuideImport.VERSION_5.forEach { sql.exec(it) }
        assertEquals(listOf("Twice"), titles())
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

    private fun epgIds(): Map<String, String?> = sql.query("SELECT id, epg_id FROM channel WHERE playlist = 'p' ORDER BY id") { r ->
        buildMap { while (r.next()) put(r.string(0), r.stringOrNull(1)) }
    }

    /** What a playlist refresh does to the channel table before the guide downloads. */
    private fun replaceChannels(vararg channels: Channel) = sql.transaction {
        val matched = GuideImport.keepNameMatches(sql, "p", channels.toList())
        sql.change("DELETE FROM channel WHERE playlist = 'p'")
        channels.forEach { c ->
            sql.exec("INSERT INTO channel (playlist, id, name, epg_id) VALUES ('p', ?, ?, ?)", listOf(c.id, c.name, c.epgId ?: matched[c.id]))
        }
    }

    private fun channel(id: String, name: String, epgId: String? = null) = Channel(SourceId("p"), id, number = null, name = name, epgId = epgId)

    private fun importWithNames(vararg names: Pair<String, String>) = GuideImport(sql, "p").use { guide ->
        names.forEach { (name, epgId) -> guide.name(epgId, name) }
        guide.add(programme(names.first().second, 1))
        guide.publish()
    }

    @Test fun channelsMatchedByNameKeepTheirGuideWhenADownloadFails() {
        val playlist = arrayOf(channel("1", "Den One"), channel("2", "Den Two", epgId = "two.den"))
        replaceChannels(*playlist)
        importWithNames("Den One" to "one.den")
        assertEquals(mapOf("1" to "one.den", "2" to "two.den"), epgIds())

        replaceChannels(*playlist)
        GuideImport(sql, "p").use { it.add(programme("one.den", 2)) } // the download fails
        assertEquals(mapOf("1" to "one.den", "2" to "two.den"), epgIds())
    }

    @Test fun aNewGuideMatchesNamedChannelsAgainButNotOnesWithAnId() {
        replaceChannels(channel("1", "Den One"), channel("2", "Den Two", epgId = "two.den"))
        importWithNames("Den One" to "one.den")
        replaceChannels(channel("1", "Den One"), channel("2", "Den Two", epgId = "two.den"))
        importWithNames("Den One" to "one.den.v2", "Den Two" to "other")
        assertEquals(mapOf("1" to "one.den.v2", "2" to "two.den"), epgIds())

        // The playlist now gives channel 1 its own id: the name match is forgotten.
        replaceChannels(channel("1", "Den One", epgId = "own"), channel("2", "Den Two", epgId = "two.den"))
        importWithNames("Den One" to "one.den.v3")
        assertEquals(mapOf("1" to "own", "2" to "two.den"), epgIds())
    }

    @Test fun aNameThatLeavesTheGuideLosesItsMatch() {
        replaceChannels(channel("1", "Den One"))
        importWithNames("Den One" to "one.den")
        replaceChannels(channel("1", "Den One"))
        importWithNames("Somewhere else" to "else")
        assertEquals(mapOf("1" to null), epgIds())
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
