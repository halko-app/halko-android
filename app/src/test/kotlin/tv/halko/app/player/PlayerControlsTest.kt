// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControlsTest {
    @Test
    fun timesFormatLikeOtherPlayers() {
        assertEquals("0:05", formatTime(5_000))
        assertEquals("12:34", formatTime(754_000))
        assertEquals("1:02:03", formatTime(3_723_000))
        assertEquals("0:00", formatTime(-1))
    }

    @Test
    fun closingAPanelGivesFocusBackToTheButtonThatOpenedIt() {
        assertEquals(DIALOG_AUDIO, panelButton(DIALOG_AUDIO))
        assertEquals(DIALOG_QUALITY, panelButton(DIALOG_QUALITY))
        assertEquals(DIALOG_CHAPTERS, panelButton(DIALOG_CHAPTERS))
        // Subtitle search is opened from the Subtitles menu, so it hands back to the Subtitles button.
        assertEquals(DIALOG_TEXT, panelButton(DIALOG_FIND))
        // Every panel lands on a button the controls draw.
        PANELS.forEach { assertTrue(it, panelButton(it) in PANEL_BUTTONS) }
    }
}
