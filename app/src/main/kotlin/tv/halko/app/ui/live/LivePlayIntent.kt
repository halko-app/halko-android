// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

/**
 * Whether a live channel or catch-up programme should play by itself: only while the player is on screen, and only
 * when the viewer wants it playing. A stream that loads, or reconnects, while Halko is out of sight waits for the
 * viewer to come back.
 *
 * Unlike a film, a live channel that was playing when Halko went out of sight plays again on return, from live: the
 * viewer can't pause a live channel, so it was only stopped for being away. A catch-up programme stays paused.
 */
class LivePlayIntent {
    /** The player screen is showing. It opens on screen, so this starts true. */
    var foreground = true
        private set

    /** The viewer wants playback running, or starting once the stream loads. */
    private var wanted = true

    /** A stream loaded while away was held back; it starts when the viewer returns. */
    private var heldBack = false

    /** Playback was running when the screen stopped showing. */
    private var runningAtStop = false

    /** Whether a stream being loaded now (a channel, a reconnect, a restart) should play when ready. */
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

    /** The viewer asked for a channel or programme: it plays, whatever came before. */
    fun viewerAsked() {
        wanted = true
    }

    /** The screen stopped showing. A stream already loaded is paused there; one still loading waits. */
    fun onStop(hasPlayer: Boolean) {
        foreground = false
        if (hasPlayer) {
            runningAtStop = wanted
            wanted = false
            heldBack = false
        }
    }

    /**
     * The screen is showing again. [playerWants] is the player's own play state, null before there is a player, and
     * [live] is true for a live channel (false for catch-up). True when playback should start now.
     */
    fun onStart(playerWants: Boolean?, live: Boolean): Boolean {
        foreground = true
        val resume = heldBack || (live && runningAtStop)
        heldBack = false
        runningAtStop = false
        if (resume) wanted = true else if (playerWants != null) wanted = playerWants
        return resume
    }
}
