// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.search

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId

class GuideRowsTest {
    private val den = Channel(SourceId("den"), "1", 1, "Den News", epgId = "den.uk")
    private val box = Channel(SourceId("den"), "2", 2, "Media box", epgId = "den.uk")
    private fun news(start: Long) = Programme("den.uk", start, start + 1_800_000, "News")

    @Test
    fun `a programme the guide lists twice is one result, with one key`() {
        val rows = distinctGuideRows(listOf(den to news(0), den to news(0), den to news(1_800_000)))

        assertEquals(2, rows.size)
        assertEquals(rows.size, rows.map(::guideRowKey).toSet().size)
    }

    @Test
    fun `two channels showing one programme stay two results`() {
        assertEquals(2, distinctGuideRows(listOf(den to news(0), box to news(0))).size)
    }
}
