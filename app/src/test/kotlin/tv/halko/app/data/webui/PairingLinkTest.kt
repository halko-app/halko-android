// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingLinkTest {
    private val running = WebUiStatus(enabled = true, running = true, addresses = listOf("http://192.168.1.20:8642"), code = "12345678")

    /** The code goes after '#', which a browser never sends to any server, so it stays out of requests and logs. */
    @Test fun theLinkCarriesTheCodeAfterTheHash() {
        assertEquals("http://192.168.1.20:8642/#pair=12345678", running.pairingLink)
    }

    @Test fun theFirstAddressIsUsed() {
        val two = running.copy(addresses = listOf("http://192.168.1.20:8642", "http://198.51.100.7:8642"))
        assertEquals("http://192.168.1.20:8642/#pair=12345678", two.pairingLink)
    }

    @Test fun noLinkWithoutAnAddressACodeOrARunningServer() {
        assertNull(running.copy(addresses = emptyList()).pairingLink)
        assertNull(running.copy(code = "").pairingLink)
        assertNull(running.copy(running = false).pairingLink)
    }
}
