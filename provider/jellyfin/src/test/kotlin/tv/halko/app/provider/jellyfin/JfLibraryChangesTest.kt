// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.provider.LibraryChange

class JfLibraryChangesTest {
    private fun library(added: String = "[]", updated: String = "[]", removed: String = "[]", folders: String = "[]") =
        """{"MessageType":"LibraryChanged","Data":{"FoldersAddedTo":$folders,"FoldersRemovedFrom":[],"ItemsAdded":$added,"ItemsUpdated":$updated,"ItemsRemoved":$removed}}"""

    @Test
    fun `added or changed titles are a change to look for, removed ones a reread`() {
        assertEquals(LibraryChange.ADDED, JfLibraryChanges.read(library(added = """["a1"]""")))
        assertEquals(LibraryChange.ADDED, JfLibraryChanges.read(library(updated = """["a1"]""")))
        assertEquals(LibraryChange.REMOVED, JfLibraryChanges.read(library(added = """["a1"]""", removed = """["b2"]""")))
        assertNull(JfLibraryChanges.read(library()))
    }

    @Test
    fun `other messages and keep-alive requests are not changes`() {
        assertNull(JfLibraryChanges.read("""{"MessageType":"UserDataChanged","Data":{}}"""))
        assertNull(JfLibraryChanges.read("""{"MessageType":"ForceKeepAlive","Data":60}"""))
        assertNull(JfLibraryChanges.read("not json"))
        assertEquals(60, JfLibraryChanges.keepAliveSeconds("""{"MessageType":"ForceKeepAlive","Data":60}"""))
        assertNull(JfLibraryChanges.keepAliveSeconds(library()))
    }

    @Test
    fun `Emby listens at its own address, Jellyfin under the server's`() {
        assertEquals("http://192.168.1.20:8096/embywebsocket", JfLibraryChanges.socketBase("http://192.168.1.20:8096/emby/", JfFlavour.EMBY))
        assertEquals("https://media.example.com/jellyfin/socket", JfLibraryChanges.socketBase("https://media.example.com/jellyfin/", JfFlavour.JELLYFIN))
    }
}
