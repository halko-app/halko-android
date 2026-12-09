// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import tv.halko.app.provider.SourceConfig

/**
 * Removes a Halko profile with what it kept on this device. A profile with a PIN needs it. Its servers are signed out
 * where no other profile uses the same sign-in, and its saved servers, sync sign-ins and settings, favourites, watch
 * history, side menu choices and series notes are deleted. Other profiles' data is never touched. The profile in use,
 * or the last one, isn't removed.
 *
 * Each clear-up step runs even when another fails. A profile with a failed step stays noted in [ProfileManager], and
 * [finishUnfinished] (at start-up) runs every step again: each one is safe to repeat.
 */
class ProfileRemoval(
    private val profiles: ProfileManager,
    /** A profile's saved servers. */
    private val servers: suspend (profileId: String) -> List<SourceConfig>,
    /** Ends a server's sign-in on the server. Best effort, and tried once. */
    private val signOut: suspend (SourceConfig) -> Unit,
    /** The steps that delete what a profile kept on this device, one per store. */
    private val forget: List<suspend (profileId: String) -> Unit>,
    /**
     * Steps that delete what profiles not in the given set kept, for stores that removal didn't always clear. Run once,
     * by [finishUnfinished], for profiles removed before it did.
     */
    private val keepOnly: List<suspend (profileIds: () -> Set<String>) -> Unit> = emptyList(),
    /** Where a failed step is reported. */
    private val log: (String, Throwable) -> Unit = { _, _ -> },
    /** Raised whenever a [keepOnly] step is added, so a device swept before it is swept once more. */
    private val sweep: Int = SWEEP,
) {
    enum class Outcome { REMOVED, WRONG_PIN, NOT_ALLOWED }

    companion object {
        /** The leftovers sweep in use: 2 added the Seerr sign-ins. */
        const val SWEEP = 2
    }

    suspend fun remove(id: String, pin: String?): Outcome {
        val profile = profiles.profile(id) ?: return Outcome.NOT_ALLOWED
        if (!profiles.checkPin(profile, pin.orEmpty())) return Outcome.WRONG_PIN
        // Read before anything is deleted.
        val theirs = attempt("reading a removed profile's servers") { servers(id) }.orEmpty()
        val others = profiles.profiles.value.filter { it.id != id }
            .flatMap { attempt("reading a profile's servers") { servers(it.id) }.orEmpty() }
        if (!profiles.delete(id)) return Outcome.NOT_ALLOWED
        clearUp(id)
        coroutineScope {
            theirs.filterNot { SignIns.shared(it, others) }.forEach { launch { attempt("signing out of a server") { signOut(it) } } }
        }
        return Outcome.REMOVED
    }

    /**
     * Finishes clearing up profiles removed earlier whose clear-up didn't all succeed, and once, what profiles removed
     * before removal cleared everything left behind.
     */
    suspend fun finishUnfinished() {
        val unfinished = attempt("reading removed profiles") { profiles.unfinishedRemovals() }.orEmpty()
        unfinished.filter { profiles.profile(it) == null }.forEach { clearUp(it) }
        sweepLeftovers()
    }

    private suspend fun sweepLeftovers() {
        if (keepOnly.isEmpty() || attempt("reading the leftovers note") { profiles.leftoversSwept(sweep) } != false) return
        // Only on a profile list read from saved data: a guessed list would delete real profiles' data.
        if (profiles.settledIds().isNullOrEmpty()) return
        // Each step reads the list again at the moment it deletes, so a profile made meanwhile keeps its data; an
        // empty list deletes nothing.
        val current = { profiles.settledIds().orEmpty() }
        var allDone = true
        keepOnly.forEach { step -> if (attempt("clearing up removed profiles' leftovers") { step(current) } == null) allDone = false }
        if (allDone) attempt("noting leftovers cleared up") { profiles.markLeftoversSwept(sweep) }
    }

    private suspend fun clearUp(id: String) {
        var allDone = true
        forget.forEach { step -> if (attempt("clearing up a removed profile") { step(id) } == null) allDone = false }
        if (allDone) attempt("noting a profile cleared up") { profiles.removalFinished(id) }
    }

    /** Runs [block]; null if it failed, after logging. Cancellation still cancels. */
    private suspend fun <T : Any> attempt(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log(what, e)
        null
    }
}
