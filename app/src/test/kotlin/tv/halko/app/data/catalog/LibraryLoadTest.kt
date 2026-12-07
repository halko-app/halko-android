// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryLoadTest {
    @Test
    fun `a lot is the same number of titles on every device`() {
        assertFalse(LibraryLoad.isLarge(titles = 250_000))
        assertTrue(LibraryLoad.isLarge(titles = 250_001))
    }

    @Test
    fun `the note counts the titles and names the device`() {
        assertEquals(
            "Your servers hold 312,000 titles. Reading them all takes a long time, and Halko's copy of them uses a lot of " +
                "storage on this phone. Turn off the libraries you don't browse here.",
            LibraryLoad.warning(312_000, television = false),
        )
        assertTrue(LibraryLoad.warning(312_000, television = true).contains("on this device"))
    }

    @Test
    fun `a dip just under the line is not clearly under it`() {
        assertFalse(LibraryLoad.isWellUnder(240_000))
        assertFalse(LibraryLoad.isWellUnder(200_000))
        assertTrue(LibraryLoad.isWellUnder(199_999))
    }
}
