// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What [read] gives, or null if it fails or hasn't answered within [waitMs]: for something a screen waits for and can do
 * without. A slow read isn't cut short. It carries on in this scope, which has to outlive the caller and be supervised,
 * so a sign-in being renewed meanwhile isn't lost.
 */
suspend fun <T> CoroutineScope.readWithin(waitMs: Long, read: suspend () -> T): T? {
    val reading = async { runCatchingCancellable { read() }.getOrNull() }
    return withTimeoutOrNull(waitMs) { reading.await() }
}
