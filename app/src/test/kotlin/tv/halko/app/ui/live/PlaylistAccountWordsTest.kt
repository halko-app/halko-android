// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.provider.SourceConfig

class PlaylistAccountWordsTest {
    private val zone = ZoneId.of("Australia/Sydney")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private val now = at("2026-12-12T20:00:00")

    private fun line(ends: Long?, trial: Boolean = false) = PlaylistStatus(expiresEpochMs = ends, trial = trial).accountLine(now, zone)

    @Test
    fun `the playlist page says when the account ends`() {
        assertEquals("Active until 3 Jan 2027", line(at("2027-01-03T10:00:00")))
        assertEquals("Runs out in 5 days, on 17 Dec 2026", line(at("2026-12-17T01:00:00")))
        assertEquals("Runs out tomorrow, on 13 Dec 2026", line(at("2026-12-13T08:00:00")))
        assertEquals("Runs out today, on 12 Dec 2026", line(at("2026-12-12T23:00:00")))
        assertEquals("Ended on 12 Dec 2026", line(at("2026-12-12T19:00:00")))
        assertEquals("Trial · Active until 3 Jan 2027", line(at("2027-01-03T10:00:00"), trial = true))
        assertEquals("Trial", line(null, trial = true))
        assertNull(line(null))
    }

    @Test
    fun `a stopped account is never shown as active`() {
        val disabled = PlaylistStatus(expiresEpochMs = at("2027-01-03T10:00:00"), inactive = "disabled")
        assertEquals("Account disabled", disabled.accountLine(now, zone))
        val expired = PlaylistStatus(expiresEpochMs = at("2026-12-10T10:00:00"), inactive = "expired")
        assertEquals("Ended on 10 Dec 2026", expired.accountLine(now, zone))
        assertEquals("Account banned", PlaylistStatus(inactive = "banned").accountLine(now, zone))
    }

    @Test
    fun `seven days out is the first day of warning`() {
        assertEquals("Runs out in 7 days, on 19 Dec 2026", line(at("2026-12-19T09:00:00")))
        assertEquals("Active until 20 Dec 2026", line(at("2026-12-20T09:00:00")))
    }

    private fun playlist(id: String, name: String) = SourceConfig(SourceId(id), "xtream", name, emptyMap())

    @Test
    fun `the bell warns of the account ending soonest, by its name`() {
        val den = playlist("a", "Den")
        val loft = playlist("b", "Loft")
        val status = mapOf(
            den.id to PlaylistStatus(expiresEpochMs = at("2026-12-17T09:00:00")),
            loft.id to PlaylistStatus(expiresEpochMs = at("2026-12-14T09:00:00")),
        )
        val ending = playlistEnding(listOf(den, loft), status, now, zone)!!
        assertEquals(loft.id, ending.playlist)
        assertEquals("Loft runs out in 2 days", ending.words(now, zone))
    }

    @Test
    fun `one still to come is told before one already over`() {
        val den = playlist("a", "Den")
        val loft = playlist("b", "Loft")
        val status = mapOf(
            den.id to PlaylistStatus(expiresEpochMs = at("2026-12-10T09:00:00")),
            loft.id to PlaylistStatus(expiresEpochMs = at("2026-12-18T09:00:00")),
        )
        assertEquals("Loft runs out in 6 days", playlistEnding(listOf(den, loft), status, now, zone)!!.words(now, zone))
        assertEquals("Den has run out", playlistEnding(listOf(den), status, now, zone)!!.words(now, zone))
    }

    @Test
    fun `nothing to warn of when no end is near or known`() {
        val den = playlist("a", "Den")
        assertNull(playlistEnding(listOf(den), mapOf(den.id to PlaylistStatus(expiresEpochMs = at("2027-02-01T09:00:00"))), now, zone))
        assertNull(playlistEnding(listOf(den), mapOf(den.id to PlaylistStatus(expiresEpochMs = at("2026-11-30T09:00:00"))), now, zone))
        assertNull(playlistEnding(listOf(den), mapOf(den.id to PlaylistStatus()), now, zone))
        // A playlist removed meanwhile leaves its status behind for a moment: it isn't warned of.
        assertNull(playlistEnding(emptyList(), mapOf(den.id to PlaylistStatus(expiresEpochMs = at("2026-12-14T09:00:00"))), now, zone))
    }
}
