// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

/**
 * Switches the whole app to another Halko profile. A profile removed meanwhile (from the web set-up page while the
 * picker still showed it) is refused, and the profile in use keeps its servers.
 */
class ProfileSwitch(
    private val profiles: ProfileManager,
    /** Takes the servers in use out, so none of the old profile's are used while the switch is under way. */
    private val withdraw: suspend () -> Unit,
    /** Loads a profile's servers. */
    private val useServersOf: suspend (String) -> Unit,
    /** Everything else that follows the profile (playlists' per-profile state). */
    private val changed: suspend () -> Unit,
) {
    /** False when [profileId] is no longer a profile; nothing changes then. */
    suspend fun to(profileId: String): Boolean {
        if (profiles.profile(profileId) == null) return false
        // Old servers out first: while the switch is under way there are no servers rather than the wrong ones.
        withdraw()
        // Removed between the check and now: put back the servers of the profile still in use.
        val switched = profiles.activate(profileId)
        useServersOf(if (switched) profileId else profiles.active.value)
        changed()
        return switched
    }
}
