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

    @Test
    fun `a chosen track is found by its place in the list`() {
        val languages = listOf("en", "en", "fr")
        assertEquals(1, PlayerTracks.pick(languages, 1, "eng"))
        assertEquals(2, PlayerTracks.pick(languages, 2, null))
    }

    @Test
    fun `an untagged track is still found by its place`() {
        assertEquals(1, PlayerTracks.pick(listOf("en", null), 1, null))
    }

    @Test
    fun `a place that disagrees with the language falls back to the language`() {
        assertEquals(2, PlayerTracks.pick(listOf("en", "de", "fr"), 0, "fr"))
        assertEquals(1, PlayerTracks.pick(listOf("en", "fr"), 5, "fr"))
        assertEquals(null, PlayerTracks.pick(listOf("en"), 5, null))
    }

    @Test
    fun `a playing TrueHD track gives way to a same-language Dolby track the output takes`() {
        val avoided = setOf("truehd")
        val passthrough = setOf("ac3", "eac3")
        val mimes = listOf("audio/true-hd", "audio/eac3-joc", "audio/ac3")
        val languages = listOf("en", "en", "en")
        assertEquals(1, PlayerTracks.passthroughAlternative(mimes, languages, 0, avoided, passthrough))
        // Nothing to do when the playing track already goes out as it is, or the other track is in another language.
        assertEquals(null, PlayerTracks.passthroughAlternative(mimes, languages, 1, avoided, passthrough))
        assertEquals(null, PlayerTracks.passthroughAlternative(mimes.take(2), listOf("en", "fr"), 0, avoided, passthrough))
        // No format avoided (passthrough off, or the output takes TrueHD): the track stays.
        assertEquals(null, PlayerTracks.passthroughAlternative(mimes, languages, 0, emptySet(), passthrough))
    }

    @Test
    fun `Media3 sound formats map to the names servers use`() {
        assertEquals("truehd", PlayerTracks.serverAudioName("audio/true-hd"))
        assertEquals("eac3", PlayerTracks.serverAudioName("audio/eac3-joc"))
        assertEquals("eac3", PlayerTracks.serverAudioName("audio/eac3"))
        assertEquals("ac3", PlayerTracks.serverAudioName("audio/ac3"))
        assertEquals("dca", PlayerTracks.serverAudioName("audio/vnd.dts.hd"))
        assertEquals(null, PlayerTracks.serverAudioName(null))
    }

    @Test
    fun `a label saying forced marks the track forced, one saying not forced doesn't`() {
        assertTrue(PlayerTracks.labelSaysForced("English (Forced)"))
        assertTrue(PlayerTracks.labelSaysForced("Forced"))
        assertFalse(PlayerTracks.labelSaysForced("Not forced"))
        assertFalse(PlayerTracks.labelSaysForced("English non-forced"))
        assertFalse(PlayerTracks.labelSaysForced("Full (Non Forced)"))
        assertFalse(PlayerTracks.labelSaysForced("English"))
    }

    @Test
    fun `forced joined by underscores still counts, and any dash before it still negates`() {
        assertTrue(PlayerTracks.labelSaysForced("English_Forced"))
        assertTrue(PlayerTracks.labelSaysForced("forced_en"))
        assertTrue(PlayerTracks.labelSaysForced("EN_FORCED_SDH"))
        assertFalse(PlayerTracks.labelSaysForced("Non\u2011forced"))
        assertFalse(PlayerTracks.labelSaysForced("not_forced"))
        assertFalse(PlayerTracks.labelSaysForced("Unforced errors"))
        assertFalse(PlayerTracks.labelSaysForced("NON -- FORCED"))
        assertFalse(PlayerTracks.labelSaysForced("Not ( Forced)"))
        assertFalse(PlayerTracks.labelSaysForced("\u00e9forced"))
        assertTrue(PlayerTracks.labelSaysForced("Deutsch (Forced)"))
    }
}
