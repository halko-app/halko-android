// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideSpanTest {
    private val hour = 3_600_000L

    @Test
    fun `the timeline starts on the half hour before the window and ends twelve hours after now`() {
        val now = 100 * hour + 50 * 60_000L // 100:50
        val window = 98 * hour + 17 * 60_000L // 98:17, two and a half hours back
        val (start, end) = guideSpan(window, now)
        assertEquals(98 * hour, start)
        assertEquals(now + 12 * hour, end)
    }

    @Test
    fun `with no window loaded yet it starts at the half hour before now`() {
        val now = 100 * hour + 50 * 60_000L
        assertEquals(100 * hour + 30 * 60_000L, guideSpan(0, now).first)
    }
}
