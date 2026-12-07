// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundFailuresTest {
    @Test
    fun `a failure in background work is recorded and the rest keeps running`() = runBlocking {
        val seen = mutableListOf<Throwable>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + backgroundFailures { seen += it })
        scope.launch { error("the settings file can't be read") }.join()
        assertEquals("the settings file can't be read", seen.single().message)
        assertEquals(42, scope.async { 42 }.await())
    }
}
