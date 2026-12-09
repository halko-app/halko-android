// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.data.settings.WhenBuffering

/**
 * Decides when buffering has gone on long enough to lower the quality, and to what. [stall] is told of each time playback
 * stops to buffer after it has started (not the first load or a seek). Stalls in a stream's first [SETTLE_MS] of
 * playing (the play's, or the new one a lowering or quality change starts) don't count: a stream that is starting (a
 * server conversion warming up) often stalls then. After [STALLS] stalls within [WINDOW_MS] it answers: lower to about 70 % of the rate the stream was getting ([measuredKbps]), or one step down when
 * that isn't known, and never below the lowest step; ask first when the setting says so or the viewer picked the quality
 * themselves; or, already at the lowest step, say so once.
 */
class BufferWatch(
    private val choice: WhenBuffering,
    /**
     * Whether the viewer chose the quality now playing: never lowered without asking. Asked at each decision, since the
     * viewer can pick a quality in the player after the watch began.
     */
    private val viewerPicked: () -> Boolean,
) {
    sealed interface Decision {
        data object None : Decision
        data class Lower(val kbps: Int) : Decision
        data class Ask(val kbps: Int) : Decision
        data object CantLower : Decision
    }

    private val stalls = ArrayDeque<Long>()
    private var kept = false
    private var toldCant = false
    /** The quality last suggested by an [Decision.Ask] the viewer hasn't answered yet. */
    private var asked: Int? = null

    /**
     * The cap this watch lowered the stream to, for the player's Quality menu to show; null when it hasn't, or when the
     * viewer has chosen a quality since.
     */
    var lowered: Int? = null
        private set

    /**
     * A stall at [nowMs], with the cap in use ([currentKbps]; null or 0 is no limit), the rate the stream was getting
     * when known, and how long the current stream has been playing so far ([playedMs]).
     */
    fun stall(nowMs: Long, currentKbps: Int?, measuredKbps: Int?, playedMs: Long): Decision {
        if (choice == WhenBuffering.NEVER || kept) return Decision.None
        if (playedMs < SETTLE_MS) return Decision.None
        stalls.addLast(nowMs)
        while (stalls.isNotEmpty() && nowMs - stalls.first() > WINDOW_MS) stalls.removeFirst()
        if (stalls.size < STALLS) return Decision.None
        stalls.clear()
        val target = target(currentKbps?.takeIf { it > 0 }, measuredKbps)
        if (target == null) {
            if (toldCant) return Decision.None
            toldCant = true
            return Decision.CantLower
        }
        if (choice == WhenBuffering.ASK_FIRST || viewerPicked()) {
            asked = target
            return Decision.Ask(target)
        }
        lowered = target
        return Decision.Lower(target)
    }

    /**
     * The viewer chose a quality in the player ([kbps]; null is the original). It replaces any lowering, and answers a
     * question: a quality above the one suggested means keep it, so the asking stops for this play.
     */
    fun viewerChose(kbps: Int?) {
        lowered = null
        val suggested = asked ?: return
        asked = null
        if (kbps == null || kbps > suggested) keep()
    }

    /** The viewer chose to keep the quality: no more asking during this play. */
    fun keep() {
        kept = true
    }

    companion object {
        const val STALLS = 3
        const val WINDOW_MS = 60_000L
        /** How long a play must have played before its stalls count. */
        const val SETTLE_MS = 20_000L
        /** Where a stream with no limit goes first when its rate isn't known. */
        const val FROM_NO_LIMIT = 8_000

        /** The steps, highest first, from the quality settings' bitrate limits. */
        private val STEPS = QualityPlan.BITRATES.filter { it > 0 }.sortedDescending()

        /**
         * The highest step under both the cap in use and 70 % of the measured rate, or the lowest step when the measured
         * rate is under every step; null only when the cap in use is already at the lowest step or under it.
         */
        internal fun target(currentKbps: Int?, measuredKbps: Int?): Int? {
            val lowest = STEPS.last()
            if (currentKbps != null && currentKbps <= lowest) return null
            val ceiling = listOfNotNull(
                currentKbps?.let { it - 1 },
                measuredKbps?.let { it * 7 / 10 },
                if (currentKbps == null && measuredKbps == null) FROM_NO_LIMIT else null,
            ).min()
            return STEPS.firstOrNull { it <= ceiling } ?: lowest
        }
    }
}
