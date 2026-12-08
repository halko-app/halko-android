// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceColoursTest {
    @Test
    fun `every service's text reads on its colour at 4_5 to 1 or better`() {
        SERVICE_LOOKS.forEach { (keys, look) ->
            val a = look.container.luminance()
            val b = look.content.luminance()
            val contrast = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
            assertTrue("$keys: $contrast", contrast >= 4.5f)
        }
    }

    @Test
    fun `services are known by TMDB's names, case ignored`() {
        assertNotNull(serviceLook("Netflix"))
        assertEquals(serviceLook("Netflix"), serviceLook("Netflix Standard with Ads"))
        assertEquals(serviceLook("Disney Plus"), serviceLook("disney plus"))
        assertNotNull(serviceLook("Amazon Prime Video"))
        assertNotNull(serviceLook("Max"))
        assertNotNull(serviceLook("Stan"))
    }

    @Test
    fun `a short name is matched whole, not inside another`() {
        assertNull(serviceLook("Cinemax"))
        assertNull(serviceLook("Now Showing"))
        assertNull(serviceLook("Kazakhstan TV"))
    }

    @Test
    fun `an unknown service keeps the plain chip`() {
        assertNull(serviceLook("Some Local Channel"))
    }
}
