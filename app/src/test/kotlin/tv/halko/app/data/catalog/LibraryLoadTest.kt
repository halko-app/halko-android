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
    fun `how much is a lot depends on the memory the device allows`() {
        assertFalse(LibraryLoad.isLarge(titles = 76_800, memoryClassMb = 192))
        assertTrue(LibraryLoad.isLarge(titles = 76_801, memoryClassMb = 192))
        assertFalse(LibraryLoad.isLarge(titles = 93_500, memoryClassMb = 256))
    }

    @Test
    fun `the warning counts the titles and names the device`() {
        assertEquals(
            "Your servers hold 93,500 titles. On this phone that can make Halko slow or close unexpectedly. " +
                "Turn off the libraries you don't browse here.",
            LibraryLoad.warning(93_500, television = false),
        )
        assertTrue(LibraryLoad.warning(93_500, television = true).contains("On this device"))
    }

    @Test
    fun `a dip just under the line is not clearly under it`() {
        // 192 MB: the line is 76,800 titles.
        assertTrue(LibraryLoad.isLarge(80_000, 192))
        assertFalse(LibraryLoad.isLarge(76_000, 192))
        assertFalse(LibraryLoad.isWellUnder(76_000, 192))
        assertFalse(LibraryLoad.isWellUnder(65_000, 192))
        assertTrue(LibraryLoad.isWellUnder(40_000, 192))
    }

    @Test
    fun `a read fits only when its rows leave the reserve free`() {
        val mb = 1_048_576L
        // 192 MB heap, 40 MB in use, 32 MB kept back: 120 MB for rows, 1.5 KB each, about 83,000 titles.
        assertTrue(LibraryLoad.fits(LibraryLoad.bytesFor(80_000), 192 * mb, 40 * mb))
        assertFalse(LibraryLoad.fits(LibraryLoad.bytesFor(126_000), 192 * mb, 40 * mb))
        assertFalse(LibraryLoad.fits(LibraryLoad.bytesFor(1), 192 * mb, 170 * mb))
        assertTrue(LibraryLoad.fits(LibraryLoad.bytesFor(0), 192 * mb, 170 * mb))
    }
}
