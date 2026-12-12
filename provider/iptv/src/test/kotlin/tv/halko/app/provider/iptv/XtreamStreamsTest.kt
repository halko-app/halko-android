// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.provider.StreamAllowance

class XtreamStreamsTest {

    private fun allowance(userInfo: String) =
        XtreamJson.decodeFromString(XcLogin.serializer(), """{"user_info":$userInfo}""").userInfo?.allowance()

    @Test
    fun `the limit and the streams open are read, as strings or numbers`() {
        assertEquals(StreamAllowance(1, 1), allowance("""{"auth":1,"max_connections":"1","active_cons":"1"}"""))
        assertEquals(StreamAllowance(2, 0), allowance("""{"auth":1,"max_connections":2,"active_cons":0}"""))
    }

    @Test
    fun `a limit without a count of open streams is still a limit`() {
        assertEquals(StreamAllowance(3, null), allowance("""{"auth":1,"max_connections":"3"}"""))
        assertEquals(StreamAllowance(3, null), allowance("""{"auth":1,"max_connections":"3","active_cons":""}"""))
    }

    @Test
    fun `no limit, a zero or nonsense is no limit`() {
        assertNull(allowance("""{"auth":1}"""))
        assertNull(allowance("""{"auth":1,"max_connections":"0","active_cons":"0"}"""))
        assertNull(allowance("""{"auth":1,"max_connections":"unlimited"}"""))
    }

    @Test
    fun `a refused or lapsed account gives no limit`() {
        assertNull(allowance("""{"auth":0,"max_connections":"1","active_cons":"1"}"""))
        assertNull(allowance("""{"auth":1,"status":"Expired","max_connections":"1","active_cons":"1"}"""))
        assertEquals(StreamAllowance(1, 0), allowance("""{"auth":1,"status":"Active","max_connections":"1","active_cons":"0"}"""))
    }

    @Test
    fun `an odd value is ignored, never a failed sign-in`() {
        val login = XtreamJson.decodeFromString(
            XcLogin.serializer(),
            """{"user_info":{"auth":1,"status":"Active","max_connections":[],"active_cons":{"a":1}}}""",
        )
        assertEquals("1", login.userInfo?.auth)
        assertNull(login.userInfo?.allowance())
        // A good limit with an odd count is still a limit, with the count unknown.
        assertEquals(StreamAllowance(1, null), allowance("""{"auth":1,"max_connections":"1","active_cons":{"a":1}}"""))
    }
}
