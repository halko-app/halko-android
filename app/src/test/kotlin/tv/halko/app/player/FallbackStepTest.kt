// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId

class FallbackStepTest {
    private val two = MediaRef(SourceId("two"), "1")
    private val three = MediaRef(SourceId("three"), "1")

    @Test
    fun `a fresh play that can't start moves on by itself`() {
        assertEquals(FallbackStep.Auto(two, listOf(three)), FallbackStep.next(listOf(two, three), resuming = false, positionMs = 0))
    }

    @Test
    fun `a resume asks first`() {
        assertEquals(FallbackStep.Ask(two, listOf(three)), FallbackStep.next(listOf(two, three), resuming = true, positionMs = 0))
    }

    @Test
    fun `a fresh play that failed part-way asks first`() {
        assertEquals(FallbackStep.Ask(two, emptyList()), FallbackStep.next(listOf(two), resuming = false, positionMs = 120_000))
    }

    @Test
    fun `nothing left means give up`() {
        assertEquals(FallbackStep.GiveUp, FallbackStep.next(emptyList(), resuming = false, positionMs = 0))
    }

    @Test
    fun `an episode always asks, even on a fresh play`() {
        assertEquals(FallbackStep.Ask(two, emptyList()), FallbackStep.next(listOf(two), resuming = false, positionMs = 0, episode = true))
    }
}
