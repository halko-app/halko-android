// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class ServerRepliesTest {
    private val refused = """{"user_info":{"username":"den","password":"example-pass","auth":0}}"""

    @Test
    fun `a reply that fits is read`() {
        assertEquals(listOf("a", "b"), Json.decodeReply(ListSerializer(String.serializer()), """["a","b"]"""))
    }

    @Test
    fun `a reply that doesn't fit never reaches the message`() {
        try {
            Json.decodeReply(ListSerializer(String.serializer()), refused, "Den")
            fail("expected a failure")
        } catch (e: IOException) {
            assertEquals("Den sent a reply Halko can't read.", e.message)
            assertNull(e.cause)
            assertFalse("example-pass" in e.stackTraceToString())
        }
    }

    @Test
    fun `a reply that isn't JSON at all is a plain failure too`() {
        try {
            Json.decodeReply(String.serializer(), "<html>example-pass</html>")
            fail("expected a failure")
        } catch (e: IOException) {
            assertFalse("example-pass" in e.stackTraceToString())
        }
    }
}
