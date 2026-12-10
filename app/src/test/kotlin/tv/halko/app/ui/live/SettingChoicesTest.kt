// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingChoicesTest {
    @Test
    fun `every value is offered in order, the one in use ticked, and picking one sets that one`() {
        val picked = ArrayList<Int>()
        val choices = settingChoices(listOf(0, 5, 10), current = 5, label = { if (it == 0) "Never" else "$it s" }) { picked += it }

        assertEquals(listOf("Never", "5 s", "10 s"), choices.map { it.label })
        assertEquals(listOf(false, true, false), choices.map { it.chosen })

        choices[2].pick()
        assertEquals(listOf(10), picked)
    }
}
