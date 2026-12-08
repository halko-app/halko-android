// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ServiceAppsTest {
    @Test
    fun onlyRowsCheckedOnARealBoxOpenOnTheTv() {
        assertTrue(ServiceApps.TABLE.isNotEmpty())
        val checked = setOf("netflix", "amazon prime video", "apple tv", "youtube", "foxtel now")
        assertEquals(checked, ServiceApps.TABLE.filter { it.tvChecked }.map { it.key }.toSet())
        assertEquals(checked, ServiceApps.TABLE.filter { ServiceApps.enabledOn(it, tv = true) }.map { it.key }.toSet())
    }

    @Test
    fun providerNamesFindTheirRows() {
        assertEquals("youtube", ServiceApps.forService("YouTube Premium")?.key)
        assertEquals("apple tv", ServiceApps.forService("Apple TV+")?.key)
        assertEquals("foxtel now", ServiceApps.forService("Foxtel Now")?.key)
    }

    @Test
    fun aCheckedRowOpensOnTheTvAndEveryRowWithAPhoneAppOpensOnThePhone() {
        val row = ServiceApps.TABLE.first()
        assertTrue(ServiceApps.enabledOn(row.copy(tvChecked = true), tv = true))
        assertTrue(ServiceApps.TABLE.filter { it.phonePackage != null }.all { ServiceApps.enabledOn(it, tv = false) })
        assertFalse(ServiceApps.enabledOn(null, tv = false))
    }

    @Test
    fun plansAndOldNamesFindTheirService() {
        assertEquals("netflix", ServiceApps.forService("Netflix basic with Ads")?.key)
        assertEquals("amazon prime video", ServiceApps.forService("Amazon Prime Video with Ads")?.key)
        assertEquals("hbo max", ServiceApps.forService("Max")?.key)
        assertNull(ServiceApps.forService("A local service"))
    }

    @Test
    fun theStoreOpensTheAppForTheDevice() {
        val netflix = ServiceApps.forService("Netflix")!!
        assertEquals(netflix.tvPackage, ServiceApps.storeId(netflix, tv = true))
        assertEquals(netflix.phonePackage, ServiceApps.storeId(netflix, tv = false))
    }

    @Test
    fun theManifestNamesExactlyTheTablesPackagesAndNeverAllPackages() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("QUERY_ALL_PACKAGES"))
        val named = Regex("""<package android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        val table = ServiceApps.TABLE.flatMap { listOfNotNull(it.tvPackage, it.phonePackage) }.toSet()
        assertEquals(table, named)
    }
}
