// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.data.settings.WhenBuffering
import tv.halko.app.player.BufferWatch.Decision

class BufferWatchTest {
    private fun watch(choice: WhenBuffering = WhenBuffering.AUTOMATICALLY, picked: Boolean = false) =
        BufferWatch(choice, viewerPicked = { picked })

    /** Long enough into the play for stalls to count. */
    private val settled = BufferWatch.SETTLE_MS

    private fun BufferWatch.stall(nowMs: Long, current: Int?, measured: Int?) = stall(nowMs, current, measured, settled)

    /** Three stalls 10 s apart, as a struggling connection gives. */
    private fun BufferWatch.struggle(current: Int?, measured: Int? = null): Decision {
        stall(0, current, measured)
        stall(10_000, current, measured)
        return stall(20_000, current, measured)
    }

    @Test
    fun `stalls while a stream is starting up don't count`() {
        val w = watch()
        // Three stalls in the first seconds of play, as a server conversion warming up gives.
        assertEquals(Decision.None, w.stall(0, null, 500, playedMs = 1_000))
        assertEquals(Decision.None, w.stall(2_000, null, 500, playedMs = 2_000))
        assertEquals(Decision.None, w.stall(4_000, null, 500, playedMs = 4_000))
        // Once it has played a while, they do.
        w.stall(30_000, null, 500, playedMs = settled)
        w.stall(40_000, null, 500, playedMs = settled + 5_000)
        assertEquals(Decision.Lower(2_000), w.stall(50_000, null, 500, playedMs = settled + 9_000))
    }

    @Test
    fun `a measured rate under every step still lowers to the lowest one`() {
        // 70 % of 1 Mbps is under the lowest step: it can still go lower than no limit, or than 8 Mbps.
        assertEquals(Decision.Lower(2_000), watch().struggle(current = null, measured = 1_000))
        assertEquals(Decision.Lower(2_000), watch().struggle(current = 8_000, measured = 1_000))
    }

    @Test
    fun `it says it can't go lower only at the lowest step`() {
        assertEquals(Decision.CantLower, watch().struggle(current = 2_000, measured = 1_000))
        assertEquals(Decision.CantLower, watch().struggle(current = 1_000))
    }

    @Test
    fun `one or two stalls are left alone`() {
        val w = watch()
        assertEquals(Decision.None, w.stall(0, null, null))
        assertEquals(Decision.None, w.stall(10_000, null, null))
    }

    @Test
    fun `stalls spread out over more than a minute are left alone`() {
        val w = watch()
        w.stall(0, null, null)
        w.stall(40_000, null, null)
        assertEquals(Decision.None, w.stall(80_000, null, null))
    }

    @Test
    fun `repeated stalls lower to about 70 percent of the measured rate, on a step`() {
        // 70 % of 10 Mbps is 7 Mbps: the step at or under it is 4 Mbps.
        assertEquals(Decision.Lower(4_000), watch().struggle(current = null, measured = 10_000))
        // 70 % of 20 Mbps is 14 Mbps: 12 Mbps.
        assertEquals(Decision.Lower(12_000), watch().struggle(current = null, measured = 20_000))
    }

    @Test
    fun `without a measured rate it steps down once`() {
        assertEquals(Decision.Lower(8_000), watch().struggle(current = 12_000))
        assertEquals(Decision.Lower(BufferWatch.FROM_NO_LIMIT), watch().struggle(current = null))
    }

    @Test
    fun `the measured rate never raises the cap`() {
        assertEquals(Decision.Lower(2_000), watch().struggle(current = 4_000, measured = 50_000))
    }

    @Test
    fun `at the lowest step it says it can't go lower, once`() {
        val w = watch()
        assertEquals(Decision.CantLower, w.struggle(current = 2_000))
        assertEquals(Decision.None, w.struggle(current = 2_000))
    }

    @Test
    fun `never means never, and ask first asks`() {
        assertEquals(Decision.None, watch(WhenBuffering.NEVER).struggle(current = 12_000))
        assertEquals(Decision.Ask(8_000), watch(WhenBuffering.ASK_FIRST).struggle(current = 12_000))
    }

    @Test
    fun `a quality the viewer picked is only lowered after asking`() {
        assertEquals(Decision.Ask(8_000), watch(picked = true).struggle(current = 12_000))
        assertEquals(Decision.None, watch(WhenBuffering.NEVER, picked = true).struggle(current = 12_000))
    }

    @Test
    fun `after a decision the count starts again, and keep quality stops the asking`() {
        val w = watch(WhenBuffering.ASK_FIRST)
        assertEquals(Decision.Ask(8_000), w.struggle(current = 12_000))
        assertEquals(Decision.None, w.stall(25_000, 12_000, null))
        w.keep()
        assertEquals(Decision.None, w.struggle(current = 12_000))
    }

    @Test
    fun `a quality picked in the player after the watch began is only lowered after asking`() {
        var picked = false
        val w = BufferWatch(WhenBuffering.AUTOMATICALLY, viewerPicked = { picked })
        w.stall(0, null, null)
        // The viewer chooses 12 Mbps from the player's Quality menu.
        picked = true
        w.stall(10_000, 12_000, null)
        assertEquals(Decision.Ask(8_000), w.stall(20_000, 12_000, null))
    }

    @Test
    fun `a lowering is kept for the Quality menu until the viewer chooses`() {
        val w = watch()
        assertEquals(null, w.lowered)
        assertEquals(Decision.Lower(8_000), w.struggle(current = 12_000))
        assertEquals(8_000, w.lowered)
        // Lowered again from there.
        w.stall(30_000, 8_000, null)
        w.stall(40_000, 8_000, null)
        assertEquals(Decision.Lower(4_000), w.stall(50_000, 8_000, null))
        assertEquals(4_000, w.lowered)
        // The viewer picks Original in the player.
        w.viewerChose(null)
        assertEquals(null, w.lowered)
    }

    @Test
    fun `asking doesn't count as lowering`() {
        val w = watch(WhenBuffering.ASK_FIRST)
        assertEquals(Decision.Ask(8_000), w.struggle(current = 12_000))
        assertEquals(null, w.lowered)
    }

    @Test
    fun `answering the question with a higher quality keeps it for the rest of the play`() {
        val w = watch(WhenBuffering.ASK_FIRST)
        assertEquals(Decision.Ask(8_000), w.struggle(current = 12_000))
        // The viewer chooses the ticked 12 Mbps again: keep it.
        w.viewerChose(12_000)
        assertEquals(Decision.None, w.struggle(current = 12_000))
        val original = watch(picked = true)
        assertEquals(Decision.Ask(BufferWatch.FROM_NO_LIMIT), original.struggle(current = null))
        original.viewerChose(null)
        assertEquals(Decision.None, original.struggle(current = null))
    }

    @Test
    fun `taking the suggestion leaves the watch running`() {
        val w = watch(WhenBuffering.ASK_FIRST)
        assertEquals(Decision.Ask(8_000), w.struggle(current = 12_000))
        w.viewerChose(8_000)
        assertEquals(Decision.Ask(4_000), w.struggle(current = 8_000))
    }

    @Test
    fun `a choice made before any question isn't a keep`() {
        val w = watch()
        w.viewerChose(12_000)
        assertEquals(Decision.Lower(8_000), w.struggle(current = 12_000))
    }
}
