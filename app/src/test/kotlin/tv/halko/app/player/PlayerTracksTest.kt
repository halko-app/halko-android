// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerTracksTest {
    @Test
    fun `languages match across two and three letter codes`() {
        assertTrue(PlayerTracks.matches("en", "eng"))
        assertTrue(PlayerTracks.matches("eng", "en"))
        assertTrue(PlayerTracks.matches("en-US", "en"))
        assertFalse(PlayerTracks.matches("fr", "en"))
        assertFalse(PlayerTracks.matches(null, "en"))
    }

    @Test
    fun `seek steps grow while the key is held`() {
        assertEquals(10_000L, seekStep(0))
        assertEquals(30_000L, seekStep(6))
        assertEquals(60_000L, seekStep(25))
    }

    @Test
    fun `language names become tags`() {
        assertEquals("eng", PlayOptions.languageTag("eng"))
        assertEquals("en", PlayOptions.languageTag("English"))
        assertEquals(null, PlayOptions.languageTag(" "))
    }
}
