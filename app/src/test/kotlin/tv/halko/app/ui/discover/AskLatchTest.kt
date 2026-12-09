// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Test

class AskLatchTest {

    private val asked = mutableListOf<String?>()
    private val latch = AskLatch()

    @Test
    fun aRequestBeforeThePlacesAreKnownWaitsForThem() {
        latch.ask("server:1") { asked += it }
        assertEquals(emptyList<String?>(), asked)
        latch.known { asked += it }
        assertEquals(listOf<String?>("server:1"), asked)
    }

    @Test
    fun aRequestOnceThePlacesAreKnownGoesAtOnce() {
        latch.known { asked += it }
        latch.ask(null) { asked += it }
        assertEquals(listOf<String?>(null), asked)
    }

    @Test
    fun aWaitingRequestGoesOnlyOnce() {
        latch.ask("seerr:2") { asked += it }
        latch.known { asked += it }
        latch.known { asked += it }
        assertEquals(listOf<String?>("seerr:2"), asked)
    }

    @Test
    fun aFailedPageDropsTheWaitingRequest() {
        latch.ask("server:1") { asked += it }
        latch.drop()
        latch.reset()
        latch.known { asked += it }
        assertEquals(emptyList<String?>(), asked)
    }

    @Test
    fun reloadingWaitsAgain() {
        latch.known { asked += it }
        latch.reset()
        latch.ask("server:1") { asked += it }
        assertEquals(emptyList<String?>(), asked)
        latch.known { asked += it }
        assertEquals(listOf<String?>("server:1"), asked)
    }
}
