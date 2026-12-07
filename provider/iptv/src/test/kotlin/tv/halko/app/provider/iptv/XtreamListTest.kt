// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.iptv

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class XtreamListTest {

    private val list = """[{"category_id":"1","category_name":"Café"},{"category_id":2,"category_name":"News"}]"""

    private fun names(bytes: ByteArray, type: String = "application/json") =
        IptvHttp.decodeList(bytes.toResponseBody(type.toMediaType()), XcCategory.serializer(), XtreamJson)
            .map { it.categoryName }

    @Test
    fun `a list is read, with numbers as strings or numbers`() {
        assertEquals(listOf("Café", "News"), names(list.toByteArray()))
    }

    @Test
    fun `a byte order mark is skipped`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals(listOf("Café", "News"), names(bom + list.toByteArray()))
    }

    @Test
    fun `another character set is honoured`() {
        assertEquals(listOf("Café", "News"), names(list.toByteArray(Charsets.ISO_8859_1), "application/json; charset=iso-8859-1"))
    }

    @Test
    fun `a refused account's reply is not quoted in the error`() {
        val refused = """{"user_info":{"username":"den","password":"example-pass","auth":0}}"""
        try {
            names(refused.toByteArray())
            fail("expected a failure")
        } catch (e: IOException) {
            assertFalse("example-pass" in e.stackTraceToString())
        }
    }
}
