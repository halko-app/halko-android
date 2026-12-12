// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSignInTest {
    private val code = ServiceCode("dev", "ABCD", "https://example.test", expiresInSeconds = 3, intervalSeconds = 1)

    private fun signIn(reply: suspend () -> SignInPoll) = object : DeviceSignIn {
        override suspend fun requestCode() = code
        override suspend fun poll(code: ServiceCode) = reply()
        override suspend fun refresh(tokens: ServiceTokens) = tokens
    }

    @Test
    fun noPollStartsWhenTheWaitReachesExpiry() = runTest {
        var polls = 0
        val service = signIn {
            polls++
            SignInPoll.Pending
        }
        val shortCode = code.copy(expiresInSeconds = 1)
        val failure = runCatching { service.awaitApproval(shortCode, testScheduler.timeSource) }.exceptionOrNull()
        assertEquals("The code expired. Start again.", failure?.message)
        assertEquals(0, polls)
    }

    @Test
    fun timeSpentPollingCountsTowardsExpiry() = runTest {
        var polls = 0
        val service = signIn {
            polls++
            delay(1_500)
            SignInPoll.Pending
        }
        val failure = runCatching { service.awaitApproval(code, testScheduler.timeSource) }.exceptionOrNull()
        assertEquals("The code expired. Start again.", failure?.message)
        assertEquals(1, polls)
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun aRefusalEndsPollingAtOnce() = runTest {
        val refusal = SignInExpiredException("Refused")
        val service = signIn { throw refusal }
        val failure = runCatching { service.awaitApproval(code, testScheduler.timeSource) }.exceptionOrNull()
        assertSame(refusal, failure)
        assertEquals(1_000L, currentTime)
    }
}
