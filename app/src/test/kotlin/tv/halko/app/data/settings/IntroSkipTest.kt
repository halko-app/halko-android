// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroSkipTest {
    @Test
    fun `a new install shows a button`() {
        assertEquals(IntroSkip.ASK, IntroSkip.read(saved = null, earlierAutomatic = null))
        assertEquals(IntroSkip.ASK, PlayerSettings().introSkip)
    }

    @Test
    fun `the earlier on-off setting carries over`() {
        assertEquals(IntroSkip.ALWAYS, IntroSkip.read(saved = null, earlierAutomatic = true))
        assertEquals(IntroSkip.ASK, IntroSkip.read(saved = null, earlierAutomatic = false))
    }

    @Test
    fun `a saved choice wins, and an unknown one falls back`() {
        assertEquals(IntroSkip.NEVER, IntroSkip.read(saved = "NEVER", earlierAutomatic = true))
        assertEquals(IntroSkip.ALWAYS, IntroSkip.read(saved = "SOMETHING_LATER", earlierAutomatic = true))
        assertEquals(IntroSkip.ASK, IntroSkip.read(saved = "SOMETHING_LATER", earlierAutomatic = null))
    }

    @Test
    fun `Show a button offers it once per intro`() {
        assertTrue(IntroSkip.ASK.offersButton(skippedAlready = false))
        assertFalse(IntroSkip.ASK.offersButton(skippedAlready = true))
        assertFalse(IntroSkip.ASK.jumpsPast(skippedAlready = false))
    }

    @Test
    fun `Automatically jumps past each intro once and never shows the button`() {
        assertTrue(IntroSkip.ALWAYS.jumpsPast(skippedAlready = false))
        assertFalse(IntroSkip.ALWAYS.jumpsPast(skippedAlready = true))
        assertFalse(IntroSkip.ALWAYS.offersButton(skippedAlready = false))
    }

    @Test
    fun `Never leaves intros alone`() {
        assertFalse(IntroSkip.NEVER.jumpsPast(skippedAlready = false))
        assertFalse(IntroSkip.NEVER.offersButton(skippedAlready = false))
    }

    @Test
    fun `a tap steps through the choices and comes round`() {
        assertEquals(IntroSkip.ALWAYS, IntroSkip.ASK.next())
        assertEquals(IntroSkip.NEVER, IntroSkip.ALWAYS.next())
        assertEquals(IntroSkip.ASK, IntroSkip.NEVER.next())
    }
}
