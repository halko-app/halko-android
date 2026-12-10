// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * "Still watching?": how many episodes have started by themselves in a row with nobody pressing anything, across player
 * screens. Once the viewer's limit is reached, the next episode waits for them, as it does with "Ask me".
 */
class StillWatching {
    @Volatile private var inARow = 0
    @Volatile private var startingByItself = false

    /** The next episode starts by itself (the up-next countdown ran out). */
    fun startedByItself() {
        inARow++
        startingByItself = true
    }

    /** A player screen opens: one the viewer started themselves (not by [startedByItself]) starts the count again. */
    fun opened() {
        if (startingByItself) startingByItself = false else inARow = 0
    }

    /** A key or touch on the player: someone is there. */
    fun viewerHere() {
        inARow = 0
    }

    /** Whether the next episode waits and asks: [after] episodes have started by themselves in a row (0: never). */
    fun asks(after: Int): Boolean = after > 0 && inARow >= after

    companion object {
        /** One for the whole app: the count carries from each episode's player screen to the next. */
        val shared = StillWatching()

        /** The setting's choices: never (0), or after that many episodes in a row. */
        val CHOICES = listOf(0, 2, 3, 4)

        fun label(after: Int): String = if (after <= 0) "Never" else "After $after episodes in a row"

        fun next(after: Int): Int {
            val at = CHOICES.indexOf(after)
            return if (at < 0) CHOICES[1] else CHOICES[(at + 1) % CHOICES.size]
        }
    }
}
