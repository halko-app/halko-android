// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterHttpsTest {
    @Test
    fun `an https address is accepted as it is`() {
        val url = "https://github.com/halko-app/halko/releases/download/v1.0.0/halko-1.0.0.apk"
        assertEquals(url, Updater.requireHttps(url))
        assertEquals("HTTPS://example.com/halko.apk", Updater.requireHttps("HTTPS://example.com/halko.apk"))
    }

    @Test
    fun `an address that isn't https is refused`() {
        listOf(
            "http://github.com/halko.apk",
            "HTTP://github.com/halko.apk",
            "ftp://example.com/halko.apk",
            "file:///sdcard/halko.apk",
            "//example.com/halko.apk",
            "example.com/halko.apk",
            "",
        ).forEach { url ->
            val e = assertThrows("$url should be refused", IllegalStateException::class.java) { Updater.requireHttps(url) }
            assertTrue(e.message.orEmpty().isNotBlank())
        }
    }

    @Test
    fun `the updater's client does not follow a redirect to another scheme`() {
        // The shared client follows https to http redirects (OkHttp's default), and the app allows cleartext for
        // servers on the home network, so the updater needs its own.
        val shared = OkHttpClient()
        assertTrue(shared.followSslRedirects)

        val updaters = Updater.httpsOnly(shared)
        assertFalse(updaters.followSslRedirects)
        // Same-scheme redirects (GitHub sends downloads on to its storage host) still work.
        assertTrue(updaters.followRedirects)
        // The shared client is left as it was, and its connections and limits are reused.
        assertTrue(shared.followSslRedirects)
        assertSame(shared.connectionPool, updaters.connectionPool)
        assertSame(shared.dispatcher, updaters.dispatcher)
        assertEquals(shared.readTimeoutMillis, updaters.readTimeoutMillis)
    }
}
