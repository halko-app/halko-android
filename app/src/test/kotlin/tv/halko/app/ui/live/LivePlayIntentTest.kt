// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePlayIntentTest {

    @Test
    fun `a channel opened on screen plays`() {
        assertTrue(LivePlayIntent().playOnLoad())
    }

    @Test
    fun `a channel that finishes loading after Home is held back, then plays on return`() {
        val intent = LivePlayIntent()
        intent.onStop(hasPlayer = false)
        assertFalse(intent.playOnLoad())
        assertTrue(intent.onStart(playerWants = false, live = true))
        assertTrue(intent.playOnLoad())
    }

    @Test
    fun `a reconnect while away does not start playback`() {
        val intent = LivePlayIntent()
        intent.onStop(hasPlayer = true)
        intent.viewerChose(false) // the pause made on the way out
        assertFalse(intent.playOnLoad())
        assertFalse(intent.playOnLoad())
    }

    @Test
    fun `a live channel playing when Halko went away plays again on return`() {
        val intent = LivePlayIntent()
        intent.onStop(hasPlayer = true)
        assertTrue(intent.onStart(playerWants = false, live = true))
        assertTrue(intent.playOnLoad())
    }

    @Test
    fun `a catch-up programme stays paused on return`() {
        val intent = LivePlayIntent()
        intent.onStop(hasPlayer = true)
        assertFalse(intent.onStart(playerWants = false, live = false))
        assertFalse(intent.playOnLoad())
    }

    @Test
    fun `a stream already paused when Halko went away stays paused on return`() {
        val intent = LivePlayIntent()
        intent.viewerChose(false)
        intent.onStop(hasPlayer = true)
        assertFalse(intent.onStart(playerWants = false, live = true))
    }

    @Test
    fun `a new channel asked for plays after a pause`() {
        val intent = LivePlayIntent()
        intent.viewerChose(false)
        assertFalse(intent.playOnLoad())
        intent.viewerAsked()
        assertTrue(intent.playOnLoad())
    }

    @Test
    fun `a channel asked for just before Home waits for the viewer`() {
        val intent = LivePlayIntent()
        intent.viewerAsked()
        intent.onStop(hasPlayer = true)
        assertFalse(intent.playOnLoad())
        assertTrue(intent.onStart(playerWants = false, live = true))
    }
}
