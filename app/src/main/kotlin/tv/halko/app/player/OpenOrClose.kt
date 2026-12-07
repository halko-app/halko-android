// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Runs [open] to the end even if the caller is cancelled meanwhile, and hands what it opened to [close] when the
 * caller no longer wants it, so a server session started just as the viewer leaves isn't left running.
 */
internal suspend fun <T : Any> openOrClose(open: suspend () -> T, close: (T) -> Unit): T {
    val opened = withContext(NonCancellable) { open() }
    try {
        currentCoroutineContext().ensureActive()
    } catch (e: CancellationException) {
        close(opened)
        throw e
    }
    return opened
}
