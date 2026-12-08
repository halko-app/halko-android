// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinPromptTest {
    private val wrong = "That PIN isn't right."

    @Test
    fun theErrorShowsForThePinThatWasTried() {
        val tried = PinPrompt().typed("1111").tried()
        assertEquals(wrong, tried.error(wrong))
    }

    @Test
    fun changingThePinClearsTheError() {
        val tried = PinPrompt().typed("1111").tried()
        assertNull(tried.typed("111").error(wrong))
        assertNull(tried.typed("1234").error(wrong))
    }

    @Test
    fun aFreshPromptShowsNoErrorLeftFromBefore() {
        assertNull(PinPrompt().error(wrong))
        assertNull(PinPrompt().typed("1111").error(wrong))
    }
}
