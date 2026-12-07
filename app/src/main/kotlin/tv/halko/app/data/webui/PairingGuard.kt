// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

/**
 * Limits guessing the pairing code across every browser and connection at once: after [maxFailures] wrong codes in a
 * row, pairing is closed for a while, twice as long each time (up to [longestLockMs]), and opens again for a right code
 * after that. A per-connection delay alone doesn't stop many guesses sent side by side.
 */
internal class PairingGuard(
    private val now: () -> Long = System::currentTimeMillis,
    private val maxFailures: Int = 5,
    private val firstLockMs: Long = 60_000L,
    private val longestLockMs: Long = 60 * 60_000L,
) {
    private var failures = 0
    private var locks = 0
    private var lockedUntil = 0L

    /** How long pairing stays closed, in milliseconds, or 0 when a code may be tried. */
    @Synchronized
    fun waitMs(): Long = (lockedUntil - now()).coerceAtLeast(0L)

    /** Records a wrong code; true when it closed pairing (the caller shows a new code). */
    @Synchronized
    fun failed(): Boolean {
        failures++
        if (failures < maxFailures) return false
        failures = 0
        val lock = (firstLockMs shl locks.coerceAtMost(30)).coerceAtMost(longestLockMs)
        locks++
        lockedUntil = now() + lock
        return true
    }

    /** A right code: everything starts again. */
    @Synchronized
    fun succeeded() {
        failures = 0
        locks = 0
        lockedUntil = 0L
    }
}
