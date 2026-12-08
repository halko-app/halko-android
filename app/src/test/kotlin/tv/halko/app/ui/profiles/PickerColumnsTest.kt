// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PickerColumnsTest {
    @Test
    fun aNarrowPhoneDialogGetsAsManyWholeCellsAsFit() {
        // 48 dp cells with 8 dp between them: 264 dp holds four (4 * 48 + 3 * 8 = 216), not five (5 * 48 + 4 * 8 = 272).
        assertEquals(4, pickerColumns(availableDp = 264f, most = 6))
        assertEquals(5, pickerColumns(availableDp = 272f, most = 6))
    }

    @Test
    fun aWideDialogKeepsItsUsualLine() {
        assertEquals(6, pickerColumns(availableDp = 900f, most = 6))
        assertEquals(5, pickerColumns(availableDp = 900f, most = 5))
    }

    @Test
    fun everyCellFitsAndThereIsAlwaysAtLeastOne() {
        assertEquals(1, pickerColumns(availableDp = 10f, most = 6))
        for (width in 48..600) {
            val columns = pickerColumns(availableDp = width.toFloat(), most = 6)
            assertTrue("width $width", columns * PICK_CELL_DP + (columns - 1) * PICK_GAP_DP <= width)
        }
    }

    @Test
    fun allTwentyFourPicturesAreInTheGrid() {
        val lines = pictureLines(pickerColumns(availableDp = 264f, most = 6))
        assertEquals(tv.halko.app.data.profiles.ProfilePicture.entries.size, lines.sumOf { it.size })
        assertTrue(lines.all { it.size <= 4 })
    }
}
