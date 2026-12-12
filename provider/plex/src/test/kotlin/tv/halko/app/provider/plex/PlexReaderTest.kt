// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Which Plex user a server's titles are read as, so one user's catalogue isn't shown to another. */
class PlexReaderTest {
    private val signedIn = PlexAuth.configFor(PlexResource(name = "Den", clientIdentifier = "abc", provides = "server", owned = true), "TOKEN")

    @Test
    fun eachHomeUserIsADifferentReader() {
        val kids = PlexKeys.readerOf(signedIn.values + (PlexKeys.HOME_USER to "kids-uuid"))
        val alex = PlexKeys.readerOf(signedIn.values + (PlexKeys.HOME_USER to "alex-uuid"))

        assertNotEquals(kids, alex)
        assertNotEquals(PlexKeys.readerOf(signedIn.values), kids)
        assertEquals(kids, PlexKeys.readerOf(signedIn.values + (PlexKeys.HOME_USER to "kids-uuid")))
        assertEquals("home:kids-uuid", kids)
    }

    @Test
    fun eachSignedInAccountIsADifferentReader() {
        val other = PlexAuth.configFor(PlexResource(name = "Den", clientIdentifier = "abc", provides = "server", owned = false, accessToken = "shared"), "OTHER")

        assertNotEquals(PlexKeys.readerOf(signedIn.values), PlexKeys.readerOf(other.values))
        assertEquals(PlexKeys.readerOf(signedIn.values), PlexKeys.readerOf(signedIn.values.toMap()))
    }

    @Test
    fun theAccountTokenIsNotKeptInTheReader() {
        val reader = PlexKeys.readerOf(signedIn.values)

        assertFalse(reader.contains("TOKEN"))
        assertTrue(reader.matches(Regex("account:[0-9a-f]{16}")))
    }
}
