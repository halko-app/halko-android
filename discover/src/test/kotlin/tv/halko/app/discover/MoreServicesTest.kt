// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreServicesTest {
    private fun service(id: Int, name: String, rank: Int = Int.MAX_VALUE) = StreamingService(id, name, null, rank = rank)

    @Test
    fun shopsThatOnlyRentAndSellAreLeftOut() {
        listOf("Apple TV Store", "Amazon Video", "Google Play Movies", "YouTube", "Microsoft Store", "Sky Store",
            "Telstra TV Box Office", "Rakuten TV", "Fandango At Home").forEach {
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
        assertFalse(TmdbClient.isOffered("Netflix Kids", setOf("netflix")))
        assertTrue(TmdbClient.isOffered("Netflix Kids", setOf("stan")))
        assertTrue(TmdbClient.isOffered("ABC Kids", setOf("abc iview")))
    }

    @Test
    fun subscriptionsWithSimilarNamesStay() {
        listOf("Apple TV", "Apple TV+", "Amazon Prime Video", "YouTube Premium", "SBS On Demand", "Netflix", "Stan").forEach {
            assertTrue(it, TmdbClient.isOffered(it, setOf("netflix")))
        }
    }

    @Test
    fun wellKnownServicesComeFirstThenTheCataloguesOrder() {
        val candidates = listOf(
            service(1, "JustWatch TV Free", rank = 0),
            service(2, "Docs Channel", rank = 1),
            service(3, "Stan", rank = 2),
            service(4, "Amazon Video", rank = 3),
            service(5, "Netflix Kids", rank = 4),
            service(6, "Netflix", rank = 5),
            service(7, "Indie Films", rank = 6),
        )
        val listed = candidates + service(8, "Disney Plus")
        assertEquals(listOf("Netflix", "Stan", "Docs Channel", "Indie Films"), TmdbClient.moreServices(candidates, listed).map { it.name })
    }

    @Test
    fun theCatalogueNumbersItsServicesInOrder() {
        val json = """[
            {"provider_id":8,"provider_name":"Netflix","display_priorities":{"AU":1}},
            {"provider_id":21,"provider_name":"Stan","display_priorities":{"AU":2}}
        ]"""
        val au = TmdbJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(TmdbProvider.serializer()), json)
        assertEquals(listOf(0, 1), TmdbClient.catalogue(au, emptyMap(), "AU", limit = 10).map { it.rank })
    }
}
