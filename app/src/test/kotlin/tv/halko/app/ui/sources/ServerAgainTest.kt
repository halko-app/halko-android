// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig

class ServerAgainTest {
    private fun config(id: String, name: String) = SourceConfig(SourceId(id), "jellyfin", name, mapOf("url" to "http://192.168.1.20:8096"))

    @Test
    fun `a sign-in to a server Halko has is a sign-in again, not an addition`() {
        val before = listOf(config("jf-1", "Den"))
        assertTrue(signedInAgain(listOf(config("jf-1", "Den")), before))
        assertFalse(signedInAgain(listOf(config("jf-2", "Media box")), before))
        assertFalse(signedInAgain(listOf(config("jf-1", "Den"), config("jf-2", "Media box")), before))
        assertFalse(signedInAgain(emptyList(), before))
    }

    @Test
    fun `the finished screen says which happened`() {
        assertEquals("Added Den", linkedTitle(LinkState.Linked(listOf("Den"))))
        assertEquals("Signed in again to Den", linkedTitle(LinkState.Linked(listOf("Den"), again = true)))
    }
}
