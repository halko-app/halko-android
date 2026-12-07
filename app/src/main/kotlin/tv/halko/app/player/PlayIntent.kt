// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * Whether a stream should play by itself: only while the player is on screen, and only when the viewer wants it
 * playing. A stream that finishes loading while Halko is out of sight waits, paused, for the viewer to come back.
 */
class PlayIntent {
    /** The player screen is showing (between its start and stop). */
    var foreground = false
        private set

    /** The viewer wants playback running, or starting once the stream loads. */
    private var wanted = true

    /** A stream loaded while away was held back; it starts when the viewer returns. */
    private var heldBack = false

    /** Whether a stream being loaded now should play when ready. */
    fun playOnLoad(): Boolean {
        if (!foreground && wanted) heldBack = true
        return foreground && wanted
    }

    /** The player was played or paused: by the viewer, a remote, or another app taking the sound. */
    fun viewerChose(playWhenReady: Boolean) {
        if (!foreground) return
        wanted = playWhenReady
        heldBack = false
    }

    /** The viewer asked to play (Try again, or another server): it plays whatever came before. */
    fun viewerAsked() {
        wanted = true
    }

    /** The screen stopped showing. A stream already loaded is paused there and stays paused; one still loading waits. */
    fun onStop(hasPlayer: Boolean) {
        foreground = false
        if (hasPlayer) {
            wanted = false
            heldBack = false
        }
    }

    /**
     * The screen is showing again. [playerWants] is the player's own play state, null before there is a player.
     * True when a stream held back while away should start now.
     */
    fun onStart(playerWants: Boolean?): Boolean {
        foreground = true
        if (heldBack) {
            heldBack = false
            return true
        }
        if (playerWants != null) wanted = playerWants
        return false
    }
}
