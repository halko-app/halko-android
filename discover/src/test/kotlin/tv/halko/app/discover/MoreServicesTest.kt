// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreServicesTest {
    private fun service(id: Int, name: String, rank: Int = Int.MAX_VALUE) = StreamingService(id, name, null, rank = rank)

    @Test
    fun shopsThatOnlyRentAndSellAreLeftOut() {
        // The named shops are the ones the list holds; the rest are left out by the words in their names.
        listOf("Amazon Video", "Google Play Movies", "YouTube", "Rakuten TV", "Fandango At Home", "Corner Store",
            "Riverside TV Store", "Harbour TV Box Office").forEach {
            assertFalse(it, TmdbClient.isOffered(it, emptySet()))
        }
    }

    @Test
    fun theDataSourcesOwnChannelsAreLeftOut() {
        assertFalse(TmdbClient.isOffered("JustWatch TV Free", emptySet()))
        assertFalse(TmdbClient.isOffered("JustWatch TV Plus", emptySet()))
        assertFalse(TmdbClient.isOffered("Just Watch TV", emptySet()))
    }

    @Test
    fun aKidsVersionIsLeftOutOnlyBesideItsService() {
        assertFalse(TmdbClient.isOffered("Riverside Kids", setOf("riverside")))
        assertFalse(TmdbClient.isOffered("Riverside+ Kids", setOf(TmdbClient.serviceKey("Riverside+"))))
        // A vowel sign is part of the name: two services that differ only by one keep their own keys.
        assertNotEquals(TmdbClient.serviceKey("कल"), TmdbClient.serviceKey("काल"))
        assertTrue(TmdbClient.isOffered("Riverside Kids", setOf("harbour play")))
        assertTrue(TmdbClient.isOffered("Harbour Kids", setOf("harbour play")))
    }

    @Test
    fun subscriptionsWithSimilarNamesStay() {
        // Close to the names of shops the list holds, but subscriptions.
        listOf("Apple TV", "Apple TV+", "Amazon Prime Video", "YouTube Premium", "Riverside", "Harbour Play").forEach {
            assertTrue(it, TmdbClient.isOffered(it, setOf("riverside")))
        }
    }

    @Test
    fun wellKnownServicesComeFirstThenTheCataloguesOrder() {
        // Two names from the well-known list, which decides the order.
        val candidates = listOf(
            service(1, "JustWatch TV Free", rank = 0),
            service(2, "Docs Channel", rank = 1),
            service(3, "Stan", rank = 2),
            service(4, "Amazon Video", rank = 3),
            service(5, "Netflix Kids", rank = 4),
            service(6, "Netflix", rank = 5),
            service(7, "Indie Films", rank = 6),
        )
        val listed = candidates + service(8, "Harbour Play")
        assertEquals(listOf("Netflix", "Stan", "Docs Channel", "Indie Films"), TmdbClient.moreServices(candidates, listed).map { it.name })
    }

    @Test
    fun theCatalogueNumbersItsServicesInOrder() {
        val json = """[
            {"provider_id":8,"provider_name":"Riverside","display_priorities":{"AU":1}},
            {"provider_id":21,"provider_name":"Harbour Play","display_priorities":{"AU":2}}
        ]"""
        val au = TmdbJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(TmdbProvider.serializer()), json)
        assertEquals(listOf(0, 1), TmdbClient.catalogue(au, emptyMap(), "AU", limit = 10).map { it.rank })
    }
}
