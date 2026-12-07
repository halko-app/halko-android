// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Programme

class CatchupRowsTest {
    private fun programme(start: Long, title: String = "News") = Programme("den.uk", start, start + 1_800_000, title)

    @Test
    fun `a programme the guide lists twice is shown once`() {
        // Two overlapping guides for one channel: the same half hour arrives from each.
        val rows = catchupRows(listOf(programme(3_600_000), programme(1_800_000), programme(1_800_000, "News at six")))

        assertEquals(listOf(3_600_000L, 1_800_000L), rows.map { it.startEpochMs })
        assertEquals("News", rows.last().title)
    }
}
