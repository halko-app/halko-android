// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

/** All servers says which servers it is still waiting for, when some libraries are being read again as this user. */
class StillReadingTest {
    private val names = mapOf("den" to "Den", "loft" to "Loft", "attic" to "Attic")
    private fun lib(server: String, id: String) = Library(MediaRef(SourceId(server), id), id, MediaType.MOVIE)
    private fun note(vararg waiting: Library) = LibraryViewModel.stillReading(waiting.toList()) { names.getValue(it.value) }

    @Test
    fun `nothing to say when every library can be shown`() = assertNull(note())

    @Test
    fun `one server is named once, however many of its libraries wait`() =
        assertEquals("Still reading Den…", note(lib("den", "films"), lib("den", "kids")))

    @Test
    fun `two servers`() = assertEquals("Still reading Den and Loft…", note(lib("den", "films"), lib("loft", "films")))

    @Test
    fun `three servers`() =
        assertEquals("Still reading Den, Loft and Attic…", note(lib("den", "films"), lib("loft", "films"), lib("attic", "films")))
}
