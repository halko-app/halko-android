// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.core.model.MediaRef

/**
 * What to do when a title can't play from its server and other servers have it: a fresh play that hasn't
 * really started moves on by itself; a resume, or a play already under way, asks first.
 */
sealed interface FallbackStep {
    data class Auto(val next: MediaRef, val rest: List<MediaRef>) : FallbackStep
    data class Ask(val next: MediaRef, val rest: List<MediaRef>) : FallbackStep
    data object GiveUp : FallbackStep

    companion object {
        /** Under this far in, a fresh play hasn't really started. */
        const val STARTED_MS = 10_000L

        /** An [episode] always asks: once a show is started on a server, it only leaves it when the viewer says so. */
        fun next(fallbacks: List<MediaRef>, resuming: Boolean, positionMs: Long, episode: Boolean = false): FallbackStep {
            val next = fallbacks.firstOrNull() ?: return GiveUp
            val rest = fallbacks.drop(1)
            return if (episode || resuming || positionMs >= STARTED_MS) Ask(next, rest) else Auto(next, rest)
        }
    }
}
