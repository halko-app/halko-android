// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import tv.halko.app.provider.SourceConfig

/**
 * Removes a Halko profile with what it kept on this device. A profile with a PIN needs it. Its servers are signed out
 * where no other profile uses the same sign-in, and its saved servers, sync sign-ins and settings, and favourites are
 * deleted. Other profiles' data is never touched. The profile in use, or the last one, isn't removed.
 */
class ProfileRemoval(
    private val profiles: ProfileManager,
    /** A profile's saved servers. */
    private val servers: suspend (profileId: String) -> List<SourceConfig>,
    /** Ends a server's sign-in on the server. Best effort: never throws. */
    private val signOut: suspend (SourceConfig) -> Unit,
    /** Deletes what a profile kept on this device: its servers, sync sign-ins and settings, and favourites. */
    private val forget: suspend (profileId: String) -> Unit,
) {
    enum class Outcome { REMOVED, WRONG_PIN, NOT_ALLOWED }

    suspend fun remove(id: String, pin: String?): Outcome {
        val profile = profiles.profile(id) ?: return Outcome.NOT_ALLOWED
        if (!profiles.checkPin(profile, pin.orEmpty())) return Outcome.WRONG_PIN
        // Read before anything is deleted.
        val theirs = servers(id)
        val others = profiles.profiles.value.filter { it.id != id }.flatMap { servers(it.id) }
        if (!profiles.delete(id)) return Outcome.NOT_ALLOWED
        forget(id)
        coroutineScope {
            theirs.filterNot { SignIns.shared(it, others) }.forEach { launch { signOut(it) } }
        }
        return Outcome.REMOVED
    }
}
