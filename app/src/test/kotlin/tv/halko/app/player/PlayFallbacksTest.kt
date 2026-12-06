// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId

class PlayFallbacksTest {
    private val next = MediaRef(SourceId("b"), "1")

    @Test
    fun `an unknown position hands over none, so the next server resumes from its own progress`() {
        PlayFallbacks.handOver(next, null, "Playing from B", resuming = true)
        assertNull(PlayFallbacks.takeStartAt(next))
        assertNull(PlayFallbacks.takeResume(next))
        PlayFallbacks.takeNotice(next)
    }

    @Test
    fun `a resume handed over stays a resume at the same place`() {
        PlayFallbacks.handOver(next, 4_200_000L, null, resuming = true)
        assertEquals(4_200_000L, PlayFallbacks.takeStartAt(next))
        assertEquals(4_200_000L, PlayFallbacks.takeResume(next))
    }

    @Test
    fun `a fresh play handed over is still fresh`() {
        PlayFallbacks.handOver(next, 3_000L, null, resuming = false)
        assertEquals(3_000L, PlayFallbacks.takeStartAt(next))
        assertNull(PlayFallbacks.takeResume(next))
    }
}
