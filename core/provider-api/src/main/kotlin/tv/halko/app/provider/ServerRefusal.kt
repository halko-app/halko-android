// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

/** A server's refusal of a request, with the reason when it gives one, so the player and screens can act on it. */
open class ServerRefusal(
    val kind: Kind,
    message: String,
    /** The server's own words for what happened; shown when Halko has no better ones. */
    val detail: String? = null,
    /** How long the server asked to be left before trying again. */
    val retryAfterMs: Long? = null,
    /** The server is failing or busy: the same request may work later. */
    val temporary: Boolean = false,
) : java.io.IOException(message) {
    enum class Kind { SESSION_ENDED, PAUSED_TOO_LONG, UPDATE_NEEDED, PROFILE_PIN, FEATURE_OFF, OTHER }

    /** The server ended this playback for good: leave the player and start nothing. */
    val ended: Boolean get() = kind == Kind.SESSION_ENDED || kind == Kind.PAUSED_TOO_LONG
}
