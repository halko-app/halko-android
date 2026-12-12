// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.sync.trakt

import tv.halko.app.provider.DeviceSignIn
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.ServiceCode
import tv.halko.app.provider.ServiceTokens
import tv.halko.app.provider.SignInPoll
import tv.halko.app.provider.awaitApproval
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/** Waiting for a code to be approved, shared by the device sign-ins. */
@OptIn(ExperimentalCoroutinesApi::class)
class ApprovalTest {

    private val code = ServiceCode("dev", "ABCD", "https://example.test", expiresInSeconds = 60, intervalSeconds = 5)

    private fun signIn(vararg replies: () -> SignInPoll) = object : DeviceSignIn {
        var next = 0
        override suspend fun requestCode() = code
        override suspend fun poll(code: ServiceCode) = replies[minOf(next++, replies.lastIndex)]()
        override suspend fun refresh(tokens: ServiceTokens) = tokens
    }

    @Test
    fun slowsDownAndRidesOutADroppedConnection() = runTest {
        val tokens = ServiceTokens("a", null, null)
        val service = signIn({ SignInPoll.SlowDown }, { throw IOException("offline") }, { SignInPoll.Approved(tokens) })
        val got = service.awaitApproval(code, testScheduler.timeSource)
        assertEquals(tokens, got)
        assertEquals(25_000L, currentTime) // 5 s, then 10 s twice
    }

    @Test
    fun givesUpWhenTheCodeExpires() = runTest {
        var message: String? = null
        try {
            signIn({ SignInPoll.Pending }).awaitApproval(code, testScheduler.timeSource)
        } catch (e: ProviderException) {
            message = e.message
        }
        assertEquals("The code expired. Start again.", message)
        assertEquals(60_000L, currentTime)
    }
}
