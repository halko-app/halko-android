// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class InOrderTest {
    private fun String.ordered(keys: String) =
        map { it.toString() }.inOrder(keys.map { it.toString() }) { it }.joinToString("")

    @Test
    fun `every item named goes where it is named`() {
        assertEquals("CABD", "ABCD".ordered("CABD"))
    }

    @Test
    fun `an item left out keeps its place`() {
        assertEquals("DBCA", "ABCD".ordered("DCA"))
    }

    @Test
    fun `names that have gone, or come twice, are ignored`() {
        assertEquals("CBA", "ABC".ordered("CXBCA"))
        assertEquals("ABC", "ABC".ordered(""))
    }
}
