// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaType

class TitleLinkTest {
    @Test
    fun `a title link takes only a film or show and a plain number`() {
        assertEquals(MediaType.MOVIE to 438631L, DeepLinks.titleTarget(listOf("MOVIE", "438631")))
        assertEquals(MediaType.SHOW to 1399L, DeepLinks.titleTarget(listOf("SHOW", "1399")))
        assertNull(DeepLinks.titleTarget(listOf("EPISODE", "1")))
        assertNull(DeepLinks.titleTarget(listOf("MOVIE", "12/../3")))
        assertNull(DeepLinks.titleTarget(listOf("MOVIE", "-4")))
        assertNull(DeepLinks.titleTarget(listOf("MOVIE", "0")))
        assertNull(DeepLinks.titleTarget(listOf("MOVIE", "1234567890123")))
        assertNull(DeepLinks.titleTarget(listOf("MOVIE")))
        assertNull(DeepLinks.titleTarget(listOf("MOVIE", "1", "x")))
    }
}
