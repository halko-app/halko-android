// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** What the viewer needs to approve a sign-in from another device: [userCode], entered at [verificationUrl]. */
data class ServiceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
)

/** A signed-in session with a tracking service. */
data class ServiceTokens(val access: String, val refresh: String?, val expiresAtEpochMs: Long?)

sealed interface SignInPoll {
    data object Pending : SignInPoll
    /** Polled too fast; wait longer between tries. */
    data object SlowDown : SignInPoll
    data class Approved(val tokens: ServiceTokens) : SignInPoll
    /** Refused or expired: start again. */
    data class Ended(val message: String) : SignInPoll
}

/** Sign-in for devices without a keyboard or browser: show a code, then poll until it's approved elsewhere. */
interface DeviceSignIn {
    suspend fun requestCode(): ServiceCode

    suspend fun poll(code: ServiceCode): SignInPoll

    /** A fresh session from [tokens]; the old ones may stop working at once, so store the result before using it. */
    suspend fun refresh(tokens: ServiceTokens): ServiceTokens

    suspend fun signOut(tokens: ServiceTokens) {}
}

/**
 * Polls until [code] is approved, at the pace the service asks for. A dropped connection is waited out; a refusal or
 * an expired code throws [ProviderException].
 */
suspend fun DeviceSignIn.awaitApproval(code: ServiceCode, clock: TimeSource = TimeSource.Monotonic): ServiceTokens {
    val start = clock.markNow()
    fun remaining() = code.expiresInSeconds.seconds - start.elapsedNow()
    var interval = code.intervalSeconds.coerceAtLeast(1).seconds
    while (remaining().isPositive()) {
        delay(minOf(interval, remaining()))
        val left = remaining()
        if (!left.isPositive()) break
        val reply = try {
            // A poll that never answers is ended by the HTTP client's own timeouts; a limit here would also fire in
            // tests, whose clock jumps ahead while a request runs on another thread.
            poll(code)
        } catch (e: ProviderException) {
            throw e
        } catch (e: IOException) {
            SignInPoll.Pending
        }
        when (reply) {
            SignInPoll.Pending -> Unit
            SignInPoll.SlowDown -> interval += SLOWER_BY_S.seconds
            is SignInPoll.Approved -> return reply.tokens
            is SignInPoll.Ended -> throw ProviderException(reply.message)
        }
    }
    throw ProviderException("The code expired. Start again.")
}

private const val SLOWER_BY_S = 5

/** The service no longer accepts the saved sign-in. */
class SignInExpiredException(message: String) : ProviderException(message)

/** A watchlist service that can't hold this title at all (a kind it doesn't list, or no id it knows): nothing to send. */
class WatchlistUnsupported(message: String) : ProviderException(message)
