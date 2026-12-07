// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RowStartTest {
    @Test fun focusedCardMovedToTheFrontOfAScrolledRowScrollsItBack() {
        // The title just watched comes first again while the row still shows from its second card.
        assertTrue(scrollRowToStart(focusedKey = "film", firstKey = "film", firstVisibleIndex = 1, firstVisibleOffset = 0))
        // Or the row is part-way into its first card, which then sits under the side rail.
        assertTrue(scrollRowToStart(focusedKey = "film", firstKey = "film", firstVisibleIndex = 0, firstVisibleOffset = 120))
    }

    @Test fun rowAlreadyAtItsStartStays() {
        assertFalse(scrollRowToStart(focusedKey = "film", firstKey = "film", firstVisibleIndex = 0, firstVisibleOffset = 0))
    }

    @Test fun focusElsewhereLeavesTheScrollAlone() {
        // The viewer is further along the row: a new first card mustn't pull the row away from them.
        assertFalse(scrollRowToStart(focusedKey = "episode", firstKey = "film", firstVisibleIndex = 2, firstVisibleOffset = 0))
        // Nothing in the row has focus.
        assertFalse(scrollRowToStart(focusedKey = null, firstKey = "film", firstVisibleIndex = 2, firstVisibleOffset = 0))
        assertFalse(scrollRowToStart(focusedKey = null, firstKey = null, firstVisibleIndex = 0, firstVisibleOffset = 0))
    }
}
