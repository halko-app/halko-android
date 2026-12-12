// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitlePreferenceTest {
    @Test
    fun fullSubtitlesTakePrecedenceOverAnExactForcedTrack() {
        val tracks = listOf(SubtitlePreference.Track("en-US", forced = true), SubtitlePreference.Track("en"))
        val preference = SubtitlePreference(language = "en-US")
        assertEquals(1, preference.choose(tracks, "fr"))
        assertEquals(0, preference.choose(tracks, "en-US"))
    }
}
