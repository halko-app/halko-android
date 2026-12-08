// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlRowTest {
    @Test
    fun televisionKeepsOneRow() {
        // 960 dp canvas less the safe margins, with every button a media title can show.
        assertTrue(controlsFitOneRow(15, 880f, REMOTE_BUTTON_DP, BUTTON_GAP_DP))
    }

    @Test
    fun phoneOnItsSideKeepsOneRow() {
        // A 1080 × 2400 phone at 420 dpi is about 914 dp wide on its side.
        assertTrue(controlsFitOneRow(11, 834f, TOUCH_BUTTON_DP, BUTTON_GAP_DP))
    }

    @Test
    fun uprightPhoneSplitsTheRow() {
        // The same phone upright is about 411 dp wide: a film's ten buttons don't fit.
        assertFalse(controlsFitOneRow(10, 331f, TOUCH_BUTTON_DP, BUTTON_GAP_DP))
    }

    @Test
    fun exactFitCounts() {
        assertTrue(controlsFitOneRow(3, 3 * 48f + 2 * 6f, 48f, 6f))
        assertFalse(controlsFitOneRow(3, 3 * 48f + 2 * 6f - 1f, 48f, 6f))
    }

    @Test
    fun noButtonsAlwaysFit() {
        assertTrue(controlsFitOneRow(0, 0f, 48f, 6f))
    }
}
