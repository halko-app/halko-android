// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.iptv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.sql.DriverManager

/** A hidden channel leaves every list a viewer picks from, Favourites and Recent included; the player can still open it. */
class HiddenChannelsTest {
    private val db = DriverManager.getConnection("jdbc:sqlite::memory:")

    init {
        listOf(IptvSql.CHANNEL_TABLE, IptvSql.FAVOURITE_TABLE, IptvSql.CHANNEL_PREF_TABLE, IptvSql.CHANNEL_VIEW).forEach { sql ->
            db.createStatement().use { it.execute(sql) }
        }
        listOf("news", "film", "sport").forEachIndexed { i, id ->
            run("INSERT INTO channel (playlist, id, name, sort) VALUES (?, ?, ?, ?)", "p", id, id.uppercase(), "$i")
            run("INSERT INTO favourite (profile, playlist, channel_id, sort) VALUES (?, ?, ?, ?)", "default", "p", id, "$i")
        }
        run("INSERT INTO channel_pref (playlist, channel_id, hidden) VALUES (?, ?, 1)", "p", "film")
    }

    @After fun close() = db.close()

    private fun run(sql: String, vararg args: String) {
        db.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setString(i + 1, a) }
            st.execute()
        }
    }

    private fun ids(sql: String, vararg args: String): List<String> = db.prepareStatement(sql).use { st ->
        args.forEachIndexed { i, a -> st.setString(i + 1, a) }
        st.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString("id")) } }
    }

    @Test fun favouritesLeaveOutHiddenChannels() {
        assertEquals(listOf("news", "sport"), ids(IptvSql.FAVOURITES, "default"))
    }

    @Test fun aRecentChannelThatIsHiddenIsNotFound() {
        assertEquals(emptyList<String>(), ids(IptvSql.VISIBLE_CHANNEL, "p", "film"))
        assertEquals(listOf("news"), ids(IptvSql.VISIBLE_CHANNEL, "p", "news"))
    }

    @Test fun thePlayerStillFindsAHiddenChannel() {
        assertEquals(listOf("film"), ids(IptvSql.CHANNEL, "p", "film"))
    }

    @Test fun showingAChannelAgainBringsItBack() {
        run("UPDATE channel_pref SET hidden = 0 WHERE channel_id = ?", "film")
        assertEquals(listOf("news", "film", "sport"), ids(IptvSql.FAVOURITES, "default"))
    }
}
