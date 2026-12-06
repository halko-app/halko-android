// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CountryTest {
    @Test
    fun `codes are tidied and UK becomes GB`() {
        assertEquals("AU", normaliseCountry(" au "))
        assertEquals("GB", normaliseCountry("UK"))
        assertEquals("GB", normaliseCountry("gb"))
        assertNull(normaliseCountry("A"))
        assertNull(normaliseCountry("AUS"))
        assertNull(normaliseCountry("1A"))
        assertNull(normaliseCountry(""))
        assertNull(normaliseCountry(null))
    }

    @Test
    fun `the saved country wins, then the old Discover region, then the device`() {
        assertEquals("NZ", resolveCountry("nz", "AU", "US"))
        assertEquals("AU", resolveCountry(null, "AU", "US"))
        assertEquals("GB", resolveCountry(null, "UK", "US"))
        assertEquals("US", resolveCountry(null, null, "US"))
        assertEquals("CA", resolveCountry("junk", "also junk", "CA"))
    }

    @Test
    fun `with nothing usable the country is US`() {
        assertEquals("US", resolveCountry(null, null, null))
        assertEquals("US", resolveCountry("", "", ""))
    }

    @Test
    fun `the list starts with the device then the short list then the rest by name`() {
        val iso = listOf("ZA", "DE", "AU", "GB", "US", "CA", "NZ", "IE", "FR", "SE")
        val list = countries("SE", isoCodes = iso).map { it.code }
        assertEquals(listOf("SE", "AU", "GB", "US", "CA", "NZ", "IE"), list.take(7))
        // The rest are in name order: Canada is above, so France, Germany, South Africa.
        assertEquals(listOf("FR", "DE", "ZA"), list.drop(7))
    }

    @Test
    fun `a device country already on the short list is not repeated`() {
        val list = countries("AU", isoCodes = listOf("AU", "GB", "US")).map { it.code }
        assertEquals(listOf("AU", "GB", "US"), list)
    }

    @Test
    fun `the current country stays in the list even if the platform lacks it`() {
        val list = countries(null, current = "XK", isoCodes = listOf("AU")).map { it.code }
        assertEquals(listOf("AU", "XK"), list)
    }

    @Test
    fun `names are in English`() {
        assertEquals("Australia", countryName("AU"))
        assertEquals("United Kingdom", countryName("GB"))
    }
}
