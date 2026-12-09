// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.os.Handler
import android.os.Looper

/**
 * Keeps the TV's display mode while one player screen follows another (the next episode, a channel change), and puts
 * the mode from before playback back only once playback has been left. Each switch blanks a TV for a second or two, so
 * an autoplayed episode at the same frame rate should cause none.
 *
 * [later] runs a restore after a short pause; [cancel] drops one that hasn't run.
 */
internal class DisplayModeHold(
    private val later: (Runnable) -> Unit,
    private val cancel: (Runnable) -> Unit,
) {
    private var open = 0
    private var original: Int? = null
    private var pending: Runnable? = null

    /** A player screen opened while the window asks for display mode [current]. */
    fun open(current: Int) {
        pending?.let(cancel)
        pending = null
        if (open++ == 0 && original == null) original = current
    }

    /** A player screen closed: [restore] gets the mode from before playback, unless another player opens first. */
    fun close(restore: (Int) -> Unit) {
        if (open == 0 || --open > 0) return
        val mode = original ?: return
        val run = Runnable {
            pending = null
            original = null
            restore(mode)
        }
        pending = run
        later(run)
    }

    companion object {
        /** Long enough for the next player screen to open; short enough that leaving playback feels immediate. */
        private const val GRACE_MS = 800L

        private val main by lazy { Handler(Looper.getMainLooper()) }

        /** The one hold for the app's window. Main thread only. */
        val shared: DisplayModeHold by lazy {
            DisplayModeHold(later = { main.postDelayed(it, GRACE_MS) }, cancel = { main.removeCallbacks(it) })
        }
    }
}
