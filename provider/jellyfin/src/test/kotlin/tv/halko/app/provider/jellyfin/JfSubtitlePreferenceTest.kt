// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.provider.SubtitlePreference
import tv.halko.app.provider.SubtitlePreference.Track

class JfSubtitlePreferenceTest {
    private fun pref(mode: String?, language: String? = "eng") =
        JellyfinPlayback.subtitlePreference(JfUserConfiguration(mode, language))

    @Test
    fun `smart is only when the audio is in another language`() {
        val p = pref("Smart")!!
        assertEquals(SubtitlePreference.Mode.AUTO, p.mode)
        val tracks = listOf(Track("eng"), Track("eng", forced = true))
        assertNull(SubtitlePreference(SubtitlePreference.Mode.AUTO, "eng").choose(emptyList(), "eng"))
        assertEquals(1, p.choose(tracks, "eng"))
        assertEquals(0, p.choose(tracks, "jpn"))
    }

    @Test
    fun `only forced shows forced tracks and nothing else`() {
        val p = pref("OnlyForced")!!
        val tracks = listOf(Track("eng"), Track("eng", forced = true))
        assertEquals(1, p.choose(tracks, "eng"))
        assertNull(p.choose(listOf(Track("eng")), "jpn"))
    }

    @Test
    fun `none turns subtitles off even for forced tracks`() {
        assertNull(pref("None")!!.choose(listOf(Track("eng", forced = true)), "eng"))
    }

    @Test
    fun `always picks the language's track`() {
        assertEquals(0, pref("Always")!!.choose(listOf(Track("eng")), "eng"))
    }

    @Test
    fun `default and unknown modes leave the choice to the file`() {
        assertNull(pref("Default"))
        assertNull(pref(null))
        assertNull(JellyfinPlayback.subtitlePreference(null))
    }
}
