// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import org.junit.Assert.assertEquals
import org.junit.Test

class HdrSupportTest {
    @Test
    fun dolbyVisionUsesTheLowerLevelWhenTheDisplayGivesOne() {
        val decoder = HdrFormats(dolbyVision = mapOf(4 to 6, 5 to 8, 7 to 5, 8 to 9))
        val display = HdrFormats(dolbyVision = mapOf(5 to 6, 7 to 8, 8 to 0))
        assertEquals(mapOf(5 to 6, 7 to 5, 8 to 9), HdrSupport(decoder, display).output.dolbyVision)
    }
}
