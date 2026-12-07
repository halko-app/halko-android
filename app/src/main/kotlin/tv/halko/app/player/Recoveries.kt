// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * How many times a playback error may be met by asking the server for another stream, before falling back. A stretch
 * of good playback since the last one gives them all back, so errors far apart in a long film don't add up.
 */
class Recoveries(private val max: Int, private val resetAfterMs: Long) {
    private var used = 0
    private var playedMs = 0L

    /** True, and one is used, when another recovery may be tried. */
    fun take(): Boolean {
        if (used >= max) return false
        used++
        playedMs = 0
        return true
    }

    /** [ms] more of playback without an error. */
    fun played(ms: Long) {
        playedMs += ms
        if (playedMs >= resetAfterMs) reset()
    }

    fun reset() {
        used = 0
        playedMs = 0
    }
}
