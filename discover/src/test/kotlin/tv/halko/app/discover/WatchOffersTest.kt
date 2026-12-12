// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchOffersTest {
    // Made-up ids and names in TMDB's shape: one reply holds every country.
    private val reply = parseWatchProviders(
        TmdbJson.parseToJsonElement(
            """{"id":1,"results":{
                "AU":{"link":"https://www.themoviedb.org/movie/1/watch?locale=AU",
                      "flatrate":[{"provider_id":1796,"provider_name":"Netflix basic with Ads"},{"provider_id":21,"provider_name":"Stan"}],
                      "rent":[{"provider_id":2,"provider_name":"Apple TV"}],
                      "buy":[{"provider_id":2,"provider_name":"Apple TV"}]},
                "GB":{"link":"https://www.themoviedb.org/movie/1/watch?locale=GB",
                      "free":[{"provider_id":38,"provider_name":"BBC iPlayer"}],
                      "flatrate":[{"provider_id":38,"provider_name":"BBC iPlayer"}]},
                "US":{"link":"https://www.themoviedb.org/movie/1/watch?locale=US",
                      "ads":[{"provider_id":73,"provider_name":"Tubi TV"}]}
            }}""",
        ).jsonObject["results"]?.jsonObject,
    )

    private val netflix = StreamingService(8, "Netflix", null)
    private val stan = StreamingService(21, "Stan", null)
    private val iplayer = StreamingService(38, "BBC iPlayer", null, region = "GB")
    private val tubi = StreamingService(73, "Tubi TV", null, region = "US")
    private val apple = StreamingService(2, "Apple TV", null)

    @Test
    fun everyCountryIsReadWithFreeAndAdsAndTheLink() {
        assertEquals(setOf("AU", "GB", "US"), reply.regions.keys)
        assertEquals(listOf("BBC iPlayer"), reply.regions.getValue("GB").free.map { it.name })
        assertEquals(listOf("Tubi TV"), reply.regions.getValue("US").ads.map { it.name })
        assertEquals("https://www.themoviedb.org/movie/1/watch?locale=AU", reply.regions.getValue("AU").link)
    }

    @Test
    fun offersFollowTheViewersOrderNotTmdbs() {
        val offers = offersFor(reply, listOf(stan, netflix), "AU")
        assertEquals(listOf("Stan", "Netflix"), offers.map { it.service.name })
    }

    @Test
    fun aPlanVariantCountsAsItsService() {
        val offer = offersFor(reply, listOf(netflix), "AU").single()
        assertEquals(OfferKind.SUBSCRIPTION, offer.kind)
        assertEquals("AU", offer.region)
        assertEquals("https://www.themoviedb.org/movie/1/watch?locale=AU", offer.link)
    }

    @Test
    fun aServiceFromAnotherCountryIsReadInItsOwnCatalogue() {
        val offers = offersFor(reply, listOf(iplayer, tubi), "AU")
        assertEquals(listOf("BBC iPlayer", "Tubi TV"), offers.map { it.service.name })
        assertEquals(listOf("GB", "US"), offers.map { it.region })
    }

    @Test
    fun freeBeatsWithAdsBeatsSubscription() {
        val plan = listOf(ProviderEntry(netflix.id, netflix.name))
        fun kind(entry: RegionProviders) =
            offersFor(WatchProviders(mapOf("AU" to entry)), listOf(netflix), "AU").single().kind
        val all = RegionProviders(free = plan, ads = plan, flatrate = plan)
        assertEquals(OfferKind.FREE, kind(all))
        assertEquals(OfferKind.ADS, kind(all.copy(free = emptyList())))
        assertEquals(OfferKind.SUBSCRIPTION, kind(all.copy(free = emptyList(), ads = emptyList())))
    }

    @Test
    fun offersKeepDistinctNamesAndUnnamedProvidersApart() {
        val mine = listOf("影", "映", "?", "!").mapIndexed { i, name -> StreamingService(i, name, null) }
        val entry = RegionProviders(free = listOf(ProviderEntry(9, "映"), ProviderEntry(3, "!")))
        assertEquals(listOf(1, 3), offersFor(WatchProviders(mapOf("AU" to entry)), mine, "AU").map { it.service.id })
    }

    @Test
    fun rentAndBuyAreNeverOffers() {
        assertTrue(offersFor(reply, listOf(apple), "AU").isEmpty())
    }

    @Test
    fun aCountryWithNoEntryOrNoServicesGivesNothing() {
        assertTrue(offersFor(reply, listOf(netflix), "NZ").isEmpty())
        assertTrue(offersFor(reply, emptyList(), "AU").isEmpty())
        assertTrue(offersFor(WatchProviders.NONE, listOf(netflix), "AU").isEmpty())
    }

    @Test
    fun aServiceChosenTwiceIsOfferedOnce() {
        val offers = offersFor(reply, listOf(netflix, StreamingService(1796, "Netflix basic with Ads", null)), "AU")
        assertEquals(1, offers.size)
    }
}
