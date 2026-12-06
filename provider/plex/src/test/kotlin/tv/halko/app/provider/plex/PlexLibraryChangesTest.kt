// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.provider.LibraryChange

class PlexLibraryChangesTest {
    private fun timeline(vararg entries: String) =
        """{"NotificationContainer":{"type":"timeline","size":${entries.size},"TimelineEntry":[${entries.joinToString(",")}]}}"""

    private fun entry(type: Int, state: Int) =
        """{"identifier":"com.plexapp.plugins.library","sectionID":"1","itemID":"42","type":$type,"title":"T","state":$state}"""

    @Test
    fun `a film, show or episode finished or deleted is a change`() {
        assertEquals(LibraryChange.ADDED, PlexLibraryChanges.read(timeline(entry(type = 1, state = 5))))
        assertEquals(LibraryChange.ADDED, PlexLibraryChanges.read(timeline(entry(type = 4, state = 5))))
        assertEquals(LibraryChange.REMOVED, PlexLibraryChanges.read(timeline(entry(type = 1, state = 5), entry(type = 2, state = 9))))
    }

    @Test
    fun `work in progress, other kinds and other messages are not`() {
        assertNull(PlexLibraryChanges.read(timeline(entry(type = 1, state = 0))))
        assertNull(PlexLibraryChanges.read(timeline(entry(type = 8, state = 5)))) // an artist
        assertNull(PlexLibraryChanges.read("""{"NotificationContainer":{"type":"playing","size":1}}"""))
        assertNull(PlexLibraryChanges.read("not json"))
    }
}
