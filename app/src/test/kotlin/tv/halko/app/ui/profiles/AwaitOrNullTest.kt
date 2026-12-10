// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.profiles

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AwaitOrNullTest {
    @Test
    fun `a switch that fails gives null and is reported, rather than crash the screen waiting for it`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob())
        val failures = ArrayList<Throwable>()

        val failed = scope.async<Boolean> { error("the profile's store couldn't be read") }.awaitOrNull { failures += it }
        val done = scope.async { true }.awaitOrNull { failures += it }

        assertNull(failed)
        assertEquals(true, done)
        assertEquals(listOf("the profile's store couldn't be read"), failures.map { it.message })
    }
}
