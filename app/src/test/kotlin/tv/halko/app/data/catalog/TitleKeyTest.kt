// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.data.lists.ListMatcher

class TitleKeyTest {
    @Test
    fun `case, the, and and punctuation are ignored`() {
        assertEquals("tomandjerry", TitleKey.of("Tom & Jerry"))
        assertEquals("matrix", TitleKey.of("The Matrix"))
        assertEquals("spiderman2", TitleKey.of("Spider-Man 2"))
    }

    @Test
    fun `a title with no letters or digits has no stored key`() {
        assertEquals("", TitleKey.of("!!!"))
        assertNull(TitleKey.stored("!!!"))
        assertEquals("matrix", TitleKey.stored("The Matrix"))
    }

    @Test
    fun `the list matcher uses the same key`() {
        listOf("The Matrix", "Tom & Jerry", "Amélie", "300").forEach { assertEquals(TitleKey.of(it), ListMatcher.normalise(it)) }
    }
}
