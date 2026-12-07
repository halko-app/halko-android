// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PosterFocusKeyTest {
    @Test fun theSameTitleInTwoRowsIsRememberedApart() {
        assertNotEquals(posterFocusKey("Recently added", "Den", "12"), posterFocusKey("Watchlist", "Den", "12"))
    }

    @Test fun aCardOutsideAnyRowKeepsItsPlainKey() {
        assertEquals("p:Den/12", posterFocusKey(null, "Den", "12"))
    }
}
