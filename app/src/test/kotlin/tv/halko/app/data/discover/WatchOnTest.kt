// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.discover.OfferKind
import tv.halko.app.discover.ServiceOffer
import tv.halko.app.discover.StreamingService

class WatchOnTest {
    private fun offer(id: Int, name: String) = ServiceOffer(StreamingService(id, name, null), OfferKind.SUBSCRIPTION, "AU", null)

    private val netflix = offer(8, "Netflix")
    private val disney = offer(337, "Disney Plus")
    private val hulu = offer(15, "Hulu")
    private val local = offer(9999, "A local service")

    private val netflixApp = ServiceApps.forService("Netflix")!!
    private val disneyApp = ServiceApps.forService("Disney Plus")!!

    // As the TV sees it once a row has been checked on a real box.
    private val checked: (ServiceApp) -> ServiceApp = { it.copy(tvChecked = true) }

    @Test
    fun nothingIsOfferedUntilTheViewerHasChosenTheirServices() {
        assertFalse(WatchOn.applies(hasKey = true, chosen = null))
        assertFalse(WatchOn.applies(hasKey = true, chosen = emptyList()))
        assertFalse(WatchOn.applies(hasKey = false, chosen = listOf(netflix.service)))
        assertTrue(WatchOn.applies(hasKey = true, chosen = listOf(netflix.service)))
    }

    @Test
    fun onTheTvAServiceNotYetCheckedIsInformationOnly() {
        val options = WatchOn.options(listOf(hulu, disney), tv = true, installed = { true })
        assertTrue(options.all { it.infoOnly })
        assertNull(WatchOn.main(options, onServer = false))
        assertTrue(WatchOn.forMenu(options).isEmpty())
    }

    @Test
    fun switchingOneRowOnIsAllItTakesOnTheTv() {
        val options = WatchOn.options(listOf(netflix, disney), tv = true, installed = { true }, appFor = { name -> ServiceApps.forService(name)?.let(checked) })
        assertTrue(options.none { it.infoOnly })
        assertEquals("Netflix", WatchOn.main(options, onServer = false)?.name)
    }

    @Test
    fun availableOnListsOnlyServicesThatCanPlayIt() {
        val options = WatchOn.options(listOf(netflix, disney, local), tv = false, installed = { it == netflixApp })
        // Disney Plus's app is missing and the local service has no app: neither can play it here.
        assertEquals(listOf("Netflix"), WatchOn.playable(options).map { it.name })
    }

    @Test
    fun thePhoneOpensTheAppsNow() {
        val options = WatchOn.options(listOf(netflix, local), tv = false, installed = { true })
        assertEquals(listOf(false, true), options.map { it.infoOnly })
        assertEquals("Netflix", WatchOn.main(options, onServer = false)?.name)
    }

    @Test
    fun theViewersOrderHoldsWithInstalledAppsFirstAndInformationLast() {
        val options = WatchOn.options(
            listOf(local, netflix, disney),
            tv = false,
            installed = { it == disneyApp },
        )
        assertEquals(listOf("Disney Plus", "Netflix", "A local service"), options.map { it.name })
        assertEquals(listOf(true, false, false), options.map { it.installed })
    }

    @Test
    fun menusLeaveOutServicesWhoseAppIsMissing() {
        val options = WatchOn.options(listOf(netflix, disney, local), tv = false, installed = { it == netflixApp })
        assertEquals(listOf("Netflix"), WatchOn.forMenu(options).map { it.name })
    }

    @Test
    fun theHideSettingTakesMissingAppsOffTheTitlePage() {
        val options = WatchOn.options(listOf(netflix, disney, local), tv = false, installed = { it == netflixApp }, hideMissing = true)
        assertEquals(listOf("Netflix", "A local service"), options.map { it.name })
    }

    @Test
    fun aServiceNeverLeadsWhileAServerHasTheTitle() {
        val options = WatchOn.options(listOf(netflix), tv = false, installed = { true })
        assertNull(WatchOn.main(options, onServer = true))
    }

    @Test
    fun theMainActionCanBeAMissingAppWhichThenExplainsItself() {
        val options = WatchOn.options(listOf(netflix), tv = false, installed = { false })
        val main = WatchOn.main(options, onServer = false)!!
        assertFalse(main.installed)
    }

    @Test
    fun theChosenListIsKeptWithEachServicesCountry() {
        val mine = listOf(StreamingService(8, "Netflix", null), StreamingService(38, "BBC iPlayer: Live", null, region = "GB"))
        val decoded = decodeMyServices(encodeMyServices(mine))
        assertEquals(mine.map { Triple(it.id, it.name, it.region) }, decoded.map { Triple(it.id, it.name, it.region) })
        assertTrue(decodeMyServices("").isEmpty())
        assertTrue(decodeMyServices("junk\n").isEmpty())
    }
}
