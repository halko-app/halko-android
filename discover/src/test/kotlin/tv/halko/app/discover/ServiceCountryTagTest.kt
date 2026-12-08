// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServiceCountryTagTest {
    @Test
    fun aServiceFromAnotherCountryIsTaggedWithThatCountry() {
        val crave = StreamingService(230, "Crave", null, region = "CA", origin = "CA")
        assertEquals("CA", crave.countryTag)
    }

    @Test
    fun theUkIsWrittenAsPeopleSayIt() {
        val iplayer = StreamingService(38, "BBC iPlayer", null, region = "GB", origin = "GB")
        assertEquals("UK", iplayer.countryTag)
    }

    @Test
    fun aServiceFromTheViewersOwnCountryHasNoTag() {
        val stan = StreamingService(21, "Stan", null, origin = "AU")
        assertNull(stan.countryTag)
    }
}
