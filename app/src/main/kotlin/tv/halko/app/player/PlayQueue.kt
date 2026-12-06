// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import tv.halko.app.core.model.MediaRef

/**
 * A queue the player follows instead of the server's next episode: shuffle play of a show, season or collection.
 * Titles in it start from the beginning. It ends with its last title, or when something else is played.
 */
object PlayQueue {
    @Volatile private var refs: List<MediaRef> = emptyList()

    fun start(order: List<MediaRef>) {
        refs = order
    }

    fun clear() {
        refs = emptyList()
    }

    operator fun contains(ref: MediaRef): Boolean = ref in refs

    /** What follows [ref] in the queue; null at its end or when [ref] isn't queued. */
    fun after(ref: MediaRef): MediaRef? = refs.indexOf(ref).takeIf { it >= 0 }?.let { refs.getOrNull(it + 1) }

    fun before(ref: MediaRef): MediaRef? = refs.indexOf(ref).takeIf { it > 0 }?.let { refs[it - 1] }
}
