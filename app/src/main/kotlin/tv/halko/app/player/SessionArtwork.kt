// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

/**
 * The artwork address for the system's "now playing", which other apps can read: the backdrop, else the poster, as the
 * opaque address [public] gives for it. A server's image address can carry its token (Plex's does), so it is never
 * shared itself.
 */
internal fun sessionArtwork(backdrop: String?, poster: String?, public: (String) -> String): String? =
    listOf(backdrop, poster).firstOrNull { !it.isNullOrBlank() }?.let(public)
