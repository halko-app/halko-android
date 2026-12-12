// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.provider.PlaylistAccount
import tv.halko.app.provider.StreamAllowance

class XtreamAccountTest {

    private fun account(userInfo: String) =
        XtreamJson.decodeFromString(XcLogin.serializer(), """{"user_info":$userInfo}""").userInfo?.account()

    @Test
    fun `the end date is read as seconds, as a string or a number`() {
        assertEquals(1_798_761_600_000L, account("""{"auth":1,"exp_date":"1798761600"}""")?.expiresEpochMs)
        assertEquals(1_798_761_600_000L, account("""{"auth":1,"exp_date":1798761600}""")?.expiresEpochMs)
    }

    @Test
    fun `no end, or one that can't be read plainly, is no date`() {
        listOf("null", "\"\"", "\"0\"", "0", "\"unlimited\"", "\"2027-01-01\"", "\"1798761600000\"", "\"-5\"", "{\"a\":1}").forEach {
            val read = account("""{"auth":1,"exp_date":$it}""")
            assertEquals(it, PlaylistAccount(), read)
        }
        assertEquals(PlaylistAccount(), account("""{"auth":1}"""))
    }

    @Test
    fun `a trial is read in each form panels send`() {
        assertTrue(account("""{"auth":1,"is_trial":"1"}""")!!.trial)
        assertTrue(account("""{"auth":1,"is_trial":1}""")!!.trial)
        assertTrue(account("""{"auth":1,"is_trial":"true"}""")!!.trial)
        assertTrue(account("""{"auth":1,"is_trial":" true "}""")!!.trial)
        assertFalse(account("""{"auth":1,"is_trial":"0"}""")!!.trial)
        assertFalse(account("""{"auth":1}""")!!.trial)
    }

    @Test
    fun `an ended account still says when it ended, without a stream limit`() {
        val read = account("""{"auth":1,"status":"Expired","exp_date":"1798761600","max_connections":"1"}""")!!
        assertEquals(1_798_761_600_000L, read.expiresEpochMs)
        assertNull(read.streams)
        assertEquals("expired", read.inactive)
    }

    @Test
    fun `a stopped account says so`() {
        assertEquals("disabled", account("""{"auth":1,"status":"Disabled","exp_date":"1798761600"}""")!!.inactive)
        assertNull(account("""{"auth":1,"status":"Active"}""")!!.inactive)
    }

    @Test
    fun `an active account carries its stream limit too`() {
        val read = account("""{"auth":1,"status":"Active","exp_date":"1798761600","max_connections":"2","active_cons":"0"}""")
        assertEquals(PlaylistAccount(1_798_761_600_000L, false, StreamAllowance(2, 0)), read)
    }

    @Test
    fun `a refused sign-in says nothing`() {
        assertNull(account("""{"auth":0,"exp_date":"1798761600"}"""))
    }
}
