// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.series

import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.catalog.CopyChoice

/**
 * Where an episode plays when its show is being watched on a server (its [SeriesNote]): there, without asking, unless
 * that server lacks the episode, doesn't answer, or only has it in a lower quality than the show was watched in. Then
 * the viewer is asked; an episode never moves to another server by itself.
 */
sealed interface EpisodeRoute {
    /** The episode is on the show's server already. */
    data object PlayHere : EpisodeRoute
    /** Play the show's server's copy, [ref], instead. */
    data class Move(val ref: MediaRef) : EpisodeRoute
    /** The show's server has the episode only in a lower quality than the show was watched in: ask. */
    data class Lower(val ref: MediaRef) : EpisodeRoute
    /** The show's server doesn't have this episode: ask before playing it here. */
    data object Missing : EpisodeRoute
    /** The show's server didn't answer: ask before playing it here. */
    data object Unreachable : EpisodeRoute

    companion object {
        /**
         * [here] is the episode asked for; [there] the same episode on the note's server (null when not found), and
         * [thereFound] whether that server could be asked at all.
         */
        fun decide(here: MediaItem, note: SeriesNote, there: MediaItem?, thereFound: Boolean): EpisodeRoute {
            if (note.source == here.ref.source.value) return PlayHere
            if (!thereFound) return Unreachable
            if (there == null) return Missing
            val wanted = note.resolution?.let { CopyChoice.resolutionScore(it, allow4k = true) }
            val thereScore = there.resolution?.let { CopyChoice.resolutionScore(it, allow4k = true) }
            val hereScore = here.resolution?.let { CopyChoice.resolutionScore(it, allow4k = true) }
            val lower = wanted != null && thereScore != null && hereScore != null && thereScore < wanted && hereScore >= wanted
            return if (lower) Lower(there.ref) else Move(there.ref)
        }
    }
}
