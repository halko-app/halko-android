// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.CodeExpiredException
import tv.halko.app.provider.DeviceCode
import tv.halko.app.provider.DeviceCodeAuth
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import java.io.IOException

class CodeLinkLoopTest {
    private val config = SourceConfig(SourceId("jellyfin:s1:u1"), "jellyfin", "Den", emptyMap())

    /** A fake sign-in whose codes last [lifeMs]; [answer] decides each poll from the number of polls so far. */
    private class FakeAuth(
        private val clock: () -> Long,
        private val lifeMs: Long,
        override val renewsExpiredCode: Boolean,
        private val answer: (Int) -> List<SourceConfig>?,
    ) : DeviceCodeAuth {
        var started = 0
        var polls = 0
        override suspend fun start(): DeviceCode {
            started++
            return DeviceCode("CODE$started", "http://192.168.1.20:8096/", clock() + lifeMs, 5_000)
        }
        override suspend fun poll(code: DeviceCode): List<SourceConfig>? = answer(++polls)
    }

    private fun TestScope.auth(renews: Boolean, lifeMs: Long = 600_000, answer: (Int) -> List<SourceConfig>?) =
        FakeAuth({ testScheduler.currentTime }, lifeMs, renews, answer)

    private fun TestScope.loop(auth: DeviceCodeAuth) = CodeLinkLoop(auth) { testScheduler.currentTime }

    @Test fun `polls every interval until the code is approved`() = runTest {
        val auth = auth(renews = false) { n -> if (n == 3) listOf(config) else null }
        val shown = ArrayList<String>()
        val result = loop(auth).run { shown += it.userCode }
        assertEquals(CodeLinkLoop.Outcome.Approved(listOf(config)), result)
        assertEquals(listOf("CODE1"), shown)
        assertEquals(3, auth.polls)
        assertEquals(15_000L, testScheduler.currentTime)
    }

    @Test fun `a code that isn't renewed stops polling when it runs out`() = runTest {
        val auth = auth(renews = false, lifeMs = 60_000) { null }
        val result = loop(auth).run {}
        assertEquals(CodeLinkLoop.Outcome.Expired, result)
        assertEquals(1, auth.started)
        // Polled at 5 s to 55 s; at 60 s the code has run out, so no more.
        assertEquals(11, auth.polls)
        assertTrue(testScheduler.currentTime <= 60_000L)
    }

    @Test fun `a code the server says has run out ends the sign-in`() = runTest {
        val auth = auth(renews = false) { throw CodeExpiredException("This code has expired.") }
        assertEquals(CodeLinkLoop.Outcome.Expired, loop(auth).run {})
        assertEquals(1, auth.polls)
    }

    @Test fun `a renewable code is replaced by a new one, as before`() = runTest {
        val auth = auth(renews = true, lifeMs = 60_000) { n -> if (n == 15) listOf(config) else null }
        val shown = ArrayList<String>()
        val result = loop(auth).run { shown += it.userCode }
        assertEquals(CodeLinkLoop.Outcome.Approved(listOf(config)), result)
        assertEquals(listOf("CODE1", "CODE2"), shown)
    }

    @Test fun `a dropped connection is waited out, but not three in a row`() = runTest {
        val waited = auth(renews = false) { n -> if (n < 3) throw IOException("dropped") else listOf(config) }
        assertEquals(CodeLinkLoop.Outcome.Approved(listOf(config)), loop(waited).run {})

        val gone = auth(renews = false) { throw IOException("dropped") }
        try {
            loop(gone).run {}
            fail("expected the connection failure")
        } catch (e: IOException) {
            assertFalse(e is ProviderException)
        }
        assertEquals(3, gone.polls)
    }

    @Test fun `a refusal ends the sign-in at once`() = runTest {
        val auth = auth(renews = false) { throw ProviderException("Jellyfin didn't accept the code.") }
        try {
            loop(auth).run {}
            fail("expected the refusal")
        } catch (e: ProviderException) {
            assertEquals(1, auth.polls)
        }
    }

    @Test fun `polling pauses while the app is in the background and picks up on return`() = runTest {
        val foreground = MutableStateFlow(true)
        val auth = auth(renews = false) { n -> if (n == 3) listOf(config) else null }
        val running = async { CodeLinkLoop(auth, foreground) { testScheduler.currentTime }.run {} }
        advanceTimeBy(6_000)
        assertEquals(1, auth.polls)
        foreground.value = false
        advanceTimeBy(120_000)
        assertEquals(1, auth.polls)
        foreground.value = true
        assertEquals(CodeLinkLoop.Outcome.Approved(listOf(config)), running.await())
        assertEquals(3, auth.polls)
    }

    @Test fun `a code that ran out in the background isn't polled on return`() = runTest {
        val foreground = MutableStateFlow(true)
        val auth = auth(renews = false, lifeMs = 60_000) { null }
        val running = async { CodeLinkLoop(auth, foreground) { testScheduler.currentTime }.run {} }
        advanceTimeBy(6_000)
        foreground.value = false
        advanceTimeBy(120_000)
        foreground.value = true
        assertEquals(CodeLinkLoop.Outcome.Expired, running.await())
        assertEquals(1, auth.polls)
    }

    @Test fun `closing the screen stops polling`() = runTest {
        val auth = auth(renews = false) { null }
        val running = async { loop(auth).run {} }
        advanceTimeBy(12_000)
        running.cancel()
        val polled = auth.polls
        advanceTimeBy(60_000)
        assertEquals(2, polled)
        assertEquals(polled, auth.polls)
    }
}
