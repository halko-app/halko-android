// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.data.ServerReach
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServerRefusal

class StartFailedTest {
    private fun refusal(kind: ServerRefusal.Kind, detail: String? = null, temporary: Boolean = false) =
        ServerRefusal(kind, "HTTP 403 /playback", detail = detail, temporary = temporary)

    @Test
    fun `a server asking for the profile's PIN says so`() {
        assertEquals("Den wants this profile's PIN before it will play.", PlaybackProblem.startFailed("Den", null, refusal(ServerRefusal.Kind.PROFILE_PIN)))
    }

    @Test
    fun `a server that needs a newer Halko says where to update`() {
        assertEquals(
            "Den needs a newer version of Halko. Check for one in Settings › About & updates.",
            PlaybackProblem.startFailed("Den", null, refusal(ServerRefusal.Kind.UPDATE_NEEDED)),
        )
    }

    @Test
    fun `another refusal gives the server's own words`() {
        assertEquals("Den: Transcoding is turned off for this user.", PlaybackProblem.startFailed("Den", null, refusal(ServerRefusal.Kind.FEATURE_OFF, "Transcoding is turned off for this user.")))
        assertEquals("Den: Transcoding is not allowed!", PlaybackProblem.startFailed("Den", null, refusal(ServerRefusal.Kind.OTHER, "Transcoding is not allowed!")))
        assertEquals("Den wouldn't play this.", PlaybackProblem.startFailed("Den", null, refusal(ServerRefusal.Kind.OTHER, "   ")))
        assertEquals("Den wouldn't play this.", PlaybackProblem.startFailed("Den", null, refusal(ServerRefusal.Kind.OTHER)))
    }

    @Test
    fun `a busy server asks for another try`() {
        assertEquals("Den is busy. Try again in a moment.", PlaybackProblem.startFailed("Den", null, refusal(ServerRefusal.Kind.OTHER, temporary = true)))
    }

    @Test
    fun `an unreachable server and other failures read as before`() {
        assertEquals("Den is offline. Check it's switched on and on the same network.", PlaybackProblem.startFailed("Den", ServerReach.Why.OFFLINE, java.net.ConnectException()))
        assertEquals("Den isn't answering. Try again in a moment.", PlaybackProblem.startFailed("Den", ServerReach.Why.NOT_ANSWERING, java.io.IOException()))
        assertEquals("No copy of this title.", PlaybackProblem.startFailed("Den", null, ProviderException("No copy of this title.")))
        assertEquals("Couldn't start playback. Check the server is online.", PlaybackProblem.startFailed("Den", null, IllegalStateException()))
    }
}
