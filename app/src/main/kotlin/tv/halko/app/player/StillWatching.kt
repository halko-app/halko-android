// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * "Still watching?": how many episodes have started by themselves in a row with nobody pressing anything, across player
 * screens. Once the viewer's limit is reached, the next episode waits for them, as it does with "Ask me".
 */
class StillWatching(private val now: () -> Long = System::currentTimeMillis) {
    @Volatile private var inARow = 0
    /** When the next player screen was started by itself or handed over (0: it wasn't), and for which episode. */
    @Volatile private var startingAt = 0L
    @Volatile private var carryCount = false
    @Volatile private var startingNext: Any? = null

    /**
     * The next episode, [next], starts by itself (the up-next countdown ran out, or the episode ended during it). Told twice
     * for one episode before its screen opens, it counts once.
     */
    fun startedByItself(next: Any? = null) {
        if (startingAt != 0L && !carryCount && next != null && next == startingNext) return
        inARow++
        mark(next)
    }

    /** The same episode moves to another server's copy: the count carries to its screen unchanged. */
    fun handedOver() = mark(null)

    private fun mark(next: Any?) {
        startingNext = next
        carryCount = next == null
        startingAt = now()
    }

    /**
     * A player screen opens. One the viewer started themselves starts the count again; so does one that follows a start by
     * itself that never opened a screen (the viewer pressed Home in between), told apart by [STALE_MS].
     */
    fun opened() {
        val carried = startingAt != 0L && now() - startingAt < STALE_MS
        startingAt = 0L
        startingNext = null
        carryCount = false
        if (!carried) inARow = 0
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

        /** How long a start by itself waits for its player screen to open before it no longer counts. */
        const val STALE_MS = 30_000L

        fun label(after: Int): String = if (after <= 0) "Never" else "After $after episodes in a row"

        fun next(after: Int): Int {
            val at = CHOICES.indexOf(after)
            return if (at < 0) CHOICES[1] else CHOICES[(at + 1) % CHOICES.size]
        }
    }
}
