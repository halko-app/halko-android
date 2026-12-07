// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlin.coroutines.cancellation.CancellationException

/**
 * [runCatching] for code that suspends: a failure becomes a [Result], but a cancelled caller is still told. The plain
 * [runCatching] also catches [CancellationException], so work that was cancelled carries on with its fallback value
 * instead of stopping. Like most code that handles failures it catches [Exception], not every [Throwable]: an [Error]
 * (out of memory, a missing class) is not turned into a fallback value.
 */
suspend inline fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
