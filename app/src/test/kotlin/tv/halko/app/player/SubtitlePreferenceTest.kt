// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.provider.SubtitlePreference
import tv.halko.app.provider.SubtitlePreference.Mode
import tv.halko.app.provider.SubtitlePreference.Track

class SubtitlePreferenceTest {
    private val tracks = listOf(
        Track("en", forced = true, label = "English forced"),
        Track("en", hearingImpaired = true, label = "English SDH"),
        Track("en", label = "English"),
        Track("fr", label = "Français"),
        Track("pt-BR", label = "Português (Brasil)"),
    )

    @Test
    fun `auto shows full subtitles for foreign audio and only forced ones for the subtitle language`() {
        val english = SubtitlePreference(language = "eng")
        assertEquals(2, english.choose(tracks, "ja"))
        assertEquals(0, english.choose(tracks, "en-US"))
        assertNull(english.copy(showForced = false).choose(tracks, "en"))
    }

    @Test
    fun `auto with no language set shows only forced, and none chosen shows nothing`() {
        assertEquals(0, SubtitlePreference().choose(tracks, "en"))
        assertNull(SubtitlePreference().choose(tracks, "ja"))
        assertNull(SubtitlePreference(language = "").choose(tracks, "en"))
    }

    @Test
    fun `always shows the language whatever the audio, off keeps to forced`() {
        assertEquals(2, SubtitlePreference(Mode.ALWAYS, "en").choose(tracks, "en"))
        assertEquals(3, SubtitlePreference(Mode.ALWAYS, "fre").choose(tracks, null))
        assertNull(SubtitlePreference(Mode.ALWAYS, "de").choose(tracks, "en"))
        assertEquals(0, SubtitlePreference(Mode.OFF, "fr").choose(tracks, "en"))
        assertNull(SubtitlePreference(Mode.OFF, "fr").choose(tracks, "ja"))
    }

    @Test
    fun `regional variants count, and the track chosen last wins`() {
        assertEquals(4, SubtitlePreference(language = "pt").choose(tracks, "en"))
        val last = Track("eng", hearingImpaired = true, label = "English SDH")
        assertEquals(1, SubtitlePreference(language = "en", lastTrack = last).choose(tracks, "ja"))
        // A differently named track like it still beats the plain one.
        assertEquals(1, SubtitlePreference(language = "en", lastTrack = last.copy(label = "SDH")).choose(tracks, "ja"))
    }
}
