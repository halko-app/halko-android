// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.ui.live.StallDetector.State
import tv.halko.app.ui.live.StallDetector.Verdict

class StallDetectorTest {

    private fun StallDetector.run(fromS: Int, toS: Int, state: State, playing: Boolean, position: (Int) -> Long): Verdict {
        var v = Verdict.OK
        for (s in fromS..toS) {
            v = check(s * 1000L, true, state, playing, position(s))
            if (v != Verdict.OK) return v
        }
        return v
    }

    @Test
    fun healthyPlaybackIsLeftAlone() {
        val d = StallDetector()
        assertEquals(Verdict.OK, d.run(0, 120, State.READY, true) { it * 1000L })
    }

    @Test
    fun longBufferingRestarts() {
        val d = StallDetector()
        assertEquals(Verdict.OK, d.run(0, 19, State.BUFFERING, false) { 0 })
        assertEquals(Verdict.RESTART, d.check(20_000, true, State.BUFFERING, false, 0))
    }

    @Test
    fun frozenPositionWhilePlayingRestarts() {
        val d = StallDetector()
        d.run(0, 5, State.READY, true) { it * 1000L }
        assertEquals(Verdict.RESTART, d.run(6, 30, State.READY, true) { 5_000 })
    }

    @Test
    fun pausedIsNotAStall() {
        val d = StallDetector()
        for (s in 0..60) assertEquals(Verdict.OK, d.check(s * 1000L, false, State.READY, false, 1_000))
    }

    @Test
    fun givesUpAfterRepeatedStallsAndRecoversAfterHealthyPlay() {
        val d = StallDetector(maxRestartsInARow = 2)
        var t = 0
        fun stall(): Verdict { var v: Verdict; do { v = d.check(t++ * 1000L, true, State.BUFFERING, false, 0) } while (v == Verdict.OK); return v }
        assertEquals(Verdict.RESTART, stall())
        assertEquals(Verdict.RESTART, stall())
        assertEquals(Verdict.GIVE_UP, stall())

        val fresh = StallDetector(maxRestartsInARow = 2)
        t = 0
        fun stallFresh(): Verdict { var v: Verdict; do { v = fresh.check(t++ * 1000L, true, State.BUFFERING, false, 0) } while (v == Verdict.OK); return v }
        stallFresh(); stallFresh()
        val start = t
        while (t < start + 31) { fresh.check(t * 1000L, true, State.READY, true, t * 1000L); t++ }
        assertEquals(0, fresh.restartsInARow)
        assertEquals(Verdict.RESTART, stallFresh())
    }
}
