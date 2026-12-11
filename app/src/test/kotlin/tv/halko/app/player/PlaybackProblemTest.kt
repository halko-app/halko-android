// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackProblemTest {

    private fun http(status: Int) =
        PlaybackProblem.message("Playback failed", PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, "ERROR_CODE_IO_BAD_HTTP_STATUS", status)

    private fun code(errorCode: Int) = PlaybackProblem.message("Playback failed", errorCode, "CODE", null)

    @Test
    fun `an answer from the server is explained, with its number`() {
        assertEquals("Playback failed: the server couldn't find it (404).", http(404))
        assertEquals("Playback failed: the server couldn't find it (410).", http(410))
        assertEquals("Playback failed: the server wouldn't allow it (401).", http(401))
        assertEquals("Playback failed: the server wouldn't allow it (403).", http(403))
        assertEquals("Playback failed: the server is too busy (429).", http(429))
        assertEquals("Playback failed: the server had an error (503).", http(503))
        assertEquals("Playback failed: the server answered with an error (400).", http(400))
    }

    @Test
    fun `other failures are explained, with the player's code for reports`() {
        assertEquals("Playback failed: the server couldn't be reached (CODE).", code(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals("Playback failed: the server couldn't be reached (CODE).", code(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertEquals("Playback failed: the file couldn't be found (CODE).", code(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertEquals("Playback failed: this device can't decode the video or sound (CODE).", code(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertEquals("Playback failed: this device couldn't play the sound (CODE).", code(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
        assertEquals("Playback failed: the stream couldn't be read (CODE).", code(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
        assertEquals("Playback failed: it is protected and can't be played here (CODE).", code(PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR))
    }

    @Test
    fun `anything else keeps only the code`() {
        assertEquals("Playback failed (CODE).", code(PlaybackException.ERROR_CODE_UNSPECIFIED))
    }

    @Test
    fun `a live channel starts with its own words`() {
        assertEquals(
            "The channel isn't playing: the server couldn't find it (404).",
            PlaybackProblem.message("The channel isn't playing", PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, "CODE", 404),
        )
    }

    @Test
    fun `a move to another server says why`() {
        val offline = PlaybackProblem.because("Den", tv.halko.app.data.ServerReach.Why.OFFLINE)
        assertEquals("Den is offline. Playing from Media box.", PlaybackProblem.movedTo(offline, "Media box"))
        assertEquals("Den isn't answering.", PlaybackProblem.because("Den", tv.halko.app.data.ServerReach.Why.NOT_ANSWERING))
        // Reached, but the copy wouldn't play: no blame on the server.
        assertEquals("Couldn't play this from Den.", PlaybackProblem.because("Den", null))
        assertEquals("Playing from Media box.", PlaybackProblem.movedTo(null, "Media box"))
    }

    @Test
    fun `subtitles a server won't make give its own reason`() {
        val refusal = tv.halko.app.provider.ServerRefusal(
            tv.halko.app.provider.ServerRefusal.Kind.OTHER, "Den returned HTTP 429", "You've reached your limit. Try again later.",
        )
        assertEquals("You've reached your limit. Try again later.", PlaybackProblem.subtitlesNotMade(refusal))
        val silent = tv.halko.app.provider.ServerRefusal(tv.halko.app.provider.ServerRefusal.Kind.OTHER, "Den returned HTTP 429")
        assertEquals("The server couldn't make them.", PlaybackProblem.subtitlesNotMade(silent))
        val file = tv.halko.app.provider.ProviderException("This file has no subtitles to translate.")
        assertEquals("This file has no subtitles to translate.", PlaybackProblem.subtitlesNotMade(file))
        assertEquals("The server couldn't be reached.", PlaybackProblem.subtitlesNotMade(java.io.IOException("timeout")))
    }

    @Test
    fun `a play the server ended after a long pause offers to resume`() {
        val paused = PlaybackProblem.ended("Den", tv.halko.app.provider.ServerRefusal.Kind.PAUSED_TOO_LONG)
        assertEquals(PlayerUiState.Failed("Den stopped this after a long pause.", retry = "Resume", checkSetUp = false), paused)
        val ended = PlaybackProblem.ended("Den", tv.halko.app.provider.ServerRefusal.Kind.SESSION_ENDED)
        assertEquals(PlayerUiState.Failed("Den ended this playback.", checkSetUp = false), ended)
    }
}
