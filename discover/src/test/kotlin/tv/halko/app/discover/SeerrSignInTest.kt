// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeerrSignInTest {
    @Test
    fun `the session cookie comes from its Set-Cookie header`() {
        val headers = listOf(
            "other=1; Path=/",
            "connect.sid=s%3Aabc.def; Path=/; Expires=Fri, 08 Jan 2027 00:00:00 GMT; HttpOnly; SameSite=Lax",
        )
        assertEquals("s%3Aabc.def", SeerrClient.sessionCookie(headers))
        assertNull(SeerrClient.sessionCookie(listOf("connect.sid=; Path=/")))
        assertNull(SeerrClient.sessionCookie(emptyList()))
    }

    @Test
    fun `with CSRF protection on, the cookie and the token are both read`() {
        val headers = listOf("_csrf=secret1; Path=/; HttpOnly", "XSRF-TOKEN=tok%2Fen; Path=/")
        assertEquals("secret1" to "tok/en", SeerrClient.csrfTokens(headers))
        assertNull(SeerrClient.csrfTokens(listOf("connect.sid=abc; Path=/")))
    }

    @Test
    fun `public settings say how to sign in`() {
        assertEquals(
            SeerrLogins(mediaServer = SeerrLogins.JELLYFIN, mediaServerLogin = true, localLogin = false),
            SeerrClient.parseLogins("""{"initialized":true,"localLogin":false,"mediaServerLogin":true,"mediaServerType":2}"""),
        )
        assertEquals(
            SeerrLogins(mediaServer = SeerrLogins.EMBY, mediaServerLogin = false, localLogin = true),
            SeerrClient.parseLogins("""{"localLogin":true,"mediaServerLogin":false,"mediaServerType":3}"""),
        )
    }

    @Test
    fun `the address its admin gave for the media server comes with it, when there is one`() {
        assertEquals(
            "http://192.168.1.20:8096",
            SeerrClient.parseLogins("""{"localLogin":false,"mediaServerType":2,"jellyfinExternalHost":" http://192.168.1.20:8096 "}""")?.externalHost,
        )
        assertNull(SeerrClient.parseLogins("""{"localLogin":false,"mediaServerType":2,"jellyfinExternalHost":""}""")?.externalHost)
    }

    @Test
    fun `an older Plex-only Seerr leaves out the media server`() {
        assertEquals(
            SeerrLogins(mediaServer = SeerrLogins.PLEX, mediaServerLogin = true, localLogin = true),
            SeerrClient.parseLogins("""{"initialized":true,"localLogin":true,"newPlexLogin":true}"""),
        )
    }

    @Test
    fun `something else at the address isn't Seerr`() {
        assertNull(SeerrClient.parseLogins("""{"status":"ok"}"""))
        assertNull(SeerrClient.parseLogins("<html></html>"))
    }

    @Test
    fun `the signed-in user's name is the one Seerr shows`() {
        assertEquals(7L to "Sam", SeerrClient.parseUser("""{"id":7,"displayName":"Sam","email":"sam@example.com"}"""))
        assertEquals(8L to "den-tv", SeerrClient.parseUser("""{"id":8,"jellyfinUsername":"den-tv"}"""))
        assertEquals(9L to "User 9", SeerrClient.parseUser("""{"id":9}"""))
        assertNull(SeerrClient.parseUser("""{"displayName":"No id"}"""))
    }
}
