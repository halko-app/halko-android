// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import kotlinx.serialization.Serializable

/**
 * A Halko user profile. Each profile owns its own set of linked source accounts
 * (e.g. a Plex home user, a Silo household profile), sync connections and settings.
 */
@Serializable
data class Profile(
    val id: String,
    val name: String,
    val avatar: String? = null,
    /** Hash of the profile PIN; null when the profile is unlocked. */
    val pinHash: String? = null,
    val isKids: Boolean = false,
)

/**
 * How two-way sync resolves a conflict when a media server and a sync service
 * (e.g. MDBList) disagree about an item's watched state. User-selectable.
 */
@Serializable
enum class SyncConflictPolicy {
    /** The change with the latest timestamp wins. */
    MOST_RECENT_WINS,

    /** The media server's state is authoritative. */
    SERVER_WINS,

    /** The sync service's state is authoritative. */
    SYNC_SERVICE_WINS,
}
