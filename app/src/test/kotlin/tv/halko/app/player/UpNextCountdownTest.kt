// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextCountdownTest {

    @Test
    fun `counts down while the credits play`() {
        val countdown = UpNextCountdown(10)
        assertEquals(10, countdown.tick(nowMs = 0, inCredits = true, autoPlay = true, playing = true))
        assertEquals(6, countdown.tick(nowMs = 4_000, inCredits = true, autoPlay = true, playing = true))
        assertEquals(0, countdown.tick(nowMs = 12_000, inCredits = true, autoPlay = true, playing = true))
    }

    @Test
    fun `a pause in the credits starts the countdown again on Play`() {
        val countdown = UpNextCountdown(10)
        countdown.tick(nowMs = 0, inCredits = true, autoPlay = true, playing = true)
        assertNull(countdown.tick(nowMs = 3_000, inCredits = true, autoPlay = true, playing = false))
        assertEquals(10, countdown.tick(nowMs = 120_000, inCredits = true, autoPlay = true, playing = true))
    }

    @Test
    fun `no countdown outside the credits or with autoplay off`() {
        val countdown = UpNextCountdown(10)
        assertNull(countdown.tick(nowMs = 0, inCredits = false, autoPlay = true, playing = true))
        assertNull(countdown.tick(nowMs = 0, inCredits = true, autoPlay = false, playing = true))
        countdown.tick(nowMs = 1_000, inCredits = true, autoPlay = true, playing = true)
        countdown.tick(nowMs = 2_000, inCredits = false, autoPlay = true, playing = true)
        assertEquals(10, countdown.tick(nowMs = 30_000, inCredits = true, autoPlay = true, playing = true))
    }
}
