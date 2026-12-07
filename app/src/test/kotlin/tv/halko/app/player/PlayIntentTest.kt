// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayIntentTest {

    @Test
    fun `a stream loaded while the screen is showing plays`() {
        val intent = PlayIntent()
        assertFalse(intent.onStart(playerWants = null))
        assertTrue(intent.playOnLoad())
    }

    @Test
    fun `nothing plays before the screen is showing, and it starts once it is`() {
        val intent = PlayIntent()
        assertFalse(intent.playOnLoad())
        assertTrue(intent.onStart(playerWants = false))
    }

    @Test
    fun `leaving while the stream loads holds it back until the viewer returns`() {
        val intent = PlayIntent()
        intent.onStart(playerWants = null)
        intent.onStop(hasPlayer = false)
        assertFalse(intent.playOnLoad())
        assertFalse(intent.playOnLoad())
        assertTrue(intent.onStart(playerWants = false))
    }

    @Test
    fun `a reconnect after leaving mid-film stays paused, also on return`() {
        val intent = PlayIntent()
        intent.onStart(playerWants = null)
        assertTrue(intent.playOnLoad())
        intent.viewerChose(true)
        intent.onStop(hasPlayer = true)
        intent.viewerChose(false) // the pause made for leaving
        assertFalse(intent.playOnLoad())
        assertFalse(intent.onStart(playerWants = false))
        assertFalse(intent.playOnLoad())
    }

    @Test
    fun `a stream reloaded while the viewer has paused stays paused`() {
        val intent = PlayIntent()
        intent.onStart(playerWants = null)
        intent.viewerChose(false)
        assertFalse(intent.playOnLoad())
        intent.viewerChose(true)
        assertTrue(intent.playOnLoad())
    }

    @Test
    fun `playing chosen while away counts once back`() {
        val intent = PlayIntent()
        intent.onStart(playerWants = null)
        intent.onStop(hasPlayer = true)
        assertFalse(intent.onStart(playerWants = true))
        assertTrue(intent.playOnLoad())
    }

    @Test
    fun `asking to try again plays even after a pause`() {
        val intent = PlayIntent()
        intent.onStart(playerWants = null)
        intent.viewerChose(false)
        intent.viewerAsked()
        assertTrue(intent.playOnLoad())
    }
}
