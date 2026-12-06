// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.core.model.MediaRef

/** Cinema mode's running order: the trailers, then the film they were picked for. */
object CinemaQueue {
    @Volatile private var trailers: List<MediaRef> = emptyList()
    @Volatile private var film: MediaRef? = null

    fun start(film: MediaRef, trailers: List<MediaRef>) {
        this.film = film
        this.trailers = trailers
    }

    fun clear() {
        film = null
        trailers = emptyList()
    }

    fun isTrailer(ref: MediaRef): Boolean = ref in trailers

    /** What follows the trailer [ref]: the next one, then the film. */
    fun after(ref: MediaRef): MediaRef? = trailers.indexOf(ref).takeIf { it >= 0 }?.let { trailers.getOrNull(it + 1) ?: film }

    fun film(): MediaRef? = film

    /** True once, when the film's turn comes after its trailers; the queue ends there. */
    fun arrive(ref: MediaRef): Boolean = (ref == film).also { if (it) clear() }
}
