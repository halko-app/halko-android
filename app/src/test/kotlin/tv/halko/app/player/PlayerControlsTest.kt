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

    @Test
    fun aTouchOnTheBarPicksThatPointOfTheTitle() {
        assertEquals(0L, seekTargetAt(0f, 1000f, 3_600_000))
        assertEquals(900_000L, seekTargetAt(250f, 1000f, 3_600_000))
        assertEquals(3_600_000L, seekTargetAt(1000f, 1000f, 3_600_000))
        // A finger past either end stays on the title.
        assertEquals(0L, seekTargetAt(-40f, 1000f, 3_600_000))
        assertEquals(3_600_000L, seekTargetAt(1200f, 1000f, 3_600_000))
        // Nothing to seek in yet.
        assertEquals(0L, seekTargetAt(500f, 0f, 3_600_000))
        assertEquals(0L, seekTargetAt(500f, 1000f, 0))
    }

    @Test
    fun screenReadersHearThePositionInWords() {
        assertEquals("12 minutes of 45", spokenPosition(12 * 60_000L + 20_000, 45 * 60_000L))
        assertEquals("1 minute of 45", spokenPosition(60_000, 45 * 60_000L))
        assertEquals("30 seconds of 45 minutes", spokenPosition(30_000, 45 * 60_000L))
        assertEquals("1 hour 5 minutes of 2 hours 10 minutes", spokenPosition(65 * 60_000L, 130 * 60_000L))
        assertEquals("40 minutes of 2 hours", spokenPosition(40 * 60_000L, 120 * 60_000L))
        assertEquals("12 minutes", spokenPosition(12 * 60_000L, 0))
    }
}
