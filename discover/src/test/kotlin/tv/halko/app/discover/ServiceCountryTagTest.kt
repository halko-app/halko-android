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
        val northern = StreamingService(230, "Northern Screen", null, region = "CA", origin = "CA")
        assertEquals("CA", northern.countryTag)
    }

    @Test
    fun theUkIsWrittenAsPeopleSayIt() {
        val riverside = StreamingService(38, "Riverside Play", null, region = "GB", origin = "GB")
        assertEquals("UK", riverside.countryTag)
    }

    @Test
    fun aServiceFromTheViewersOwnCountryHasNoTag() {
        val coastal = StreamingService(21, "Coastal TV", null, origin = "AU")
        assertNull(coastal.countryTag)
    }
}
