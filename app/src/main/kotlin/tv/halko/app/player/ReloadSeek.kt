// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * A seek made while a quality change loads its new stream. The old stream is still in the player then, so the seek
 * lands on it and would be lost when the new stream starts from where the change began. This keeps the latest target
 * (on the title's timeline) from [begin] until the new stream is in, which [take]s it.
 */
class ReloadSeek {
    private var active = false
    private var target: Long? = null

    /** A new stream has been asked for; seeks from now on are kept. */
    @Synchronized
    fun begin() {
        active = true
        target = null
    }

    /** The viewer (or a remote) seeked to [titleMs]. */
    @Synchronized
    fun seeked(titleMs: Long) {
        if (active) target = titleMs
    }

    /** The new stream is in: the seek to apply to it, if any. Seeks after this go to the new stream directly. */
    @Synchronized
    fun take(): Long? {
        val t = target
        active = false
        target = null
        return t
    }

    /** The change was abandoned (it failed, or the viewer left). */
    @Synchronized
    fun cancel() {
        active = false
        target = null
    }
}
