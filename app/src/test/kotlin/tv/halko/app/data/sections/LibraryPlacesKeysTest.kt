// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryPlacesKeysTest {
    @Test
    fun `a server's choices follow it to its new id`() {
        assertEquals("silo-p2/1", LibraryPlaces.moved("silo-p1/1", "silo-p1", "silo-p2"))
        assertEquals("plex/1", LibraryPlaces.moved("plex/1", "silo-p1", "silo-p2"))
        // Only whole server ids: "silo-p1x" is another server.
        assertEquals("silo-p1x/1", LibraryPlaces.moved("silo-p1x/1", "silo-p1", "silo-p2"))
    }
}
