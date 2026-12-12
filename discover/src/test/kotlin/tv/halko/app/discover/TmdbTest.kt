// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.discover.TmdbClient.Companion.toTitle

class TmdbTest {

    @Test
    fun trendingMixesMoviesAndShowsAndSkipsPeople() {
        val json = """{"page":1,"results":[
            {"id":1,"media_type":"movie","title":"A Film","release_date":"2026-11-20","poster_path":"/a.jpg","vote_average":7.4},
            {"media_type":"movie","title":"No id"},
            {"id":2,"media_type":"tv","name":"A Show","first_air_date":"2025-01-02","backdrop_path":"/b.jpg"},
            {"id":3,"media_type":"person","name":"Someone"}
        ]}"""
        val titles = TmdbJson.decodeFromString(TmdbPage.serializer(), json).results.mapNotNull { it.toTitle(null) }
        assertEquals(listOf(MediaType.MOVIE, MediaType.SHOW), titles.map { it.type })
        assertEquals(2026, titles[0].year)
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", titles[0].poster)
        assertEquals("https://image.tmdb.org/t/p/w1280/b.jpg", titles[1].backdrop)
        assertNull(titles[1].rating)
    }

    @Test
    fun servicesKeepTheirOwnAlphabetsAndUseIdsForSymbols() {
        val providers = listOf("影", "映", "!", "?").mapIndexed { i, name -> TmdbProvider(i, name) }
        assertEquals(listOf(0, 1, 2, 3), TmdbClient.orderServices(providers, "AU").map { it.id })
        assertEquals("кино٣", TmdbClient.serviceKey("КИНО٣"))
    }

    @Test
    fun servicesFollowTheRegionsDisplayOrder() {
        val json = """[
            {"provider_id":8,"provider_name":"Netflix","display_priorities":{"AU":2,"US":1}},
            {"provider_id":21,"provider_name":"Stan","display_priorities":{"AU":1}},
            {"provider_id":1796,"provider_name":"Netflix basic with Ads","display_priorities":{"AU":3}},
            {"provider_id":528,"provider_name":"AMC+ Amazon Channel","display_priorities":{"AU":4}},
            {"provider_id":337,"provider_name":"Disney Plus","display_priority":9}
        ]"""
        val providers = TmdbJson.decodeFromString(ListSerializer(TmdbProvider.serializer()), json)
        val ordered = TmdbClient.orderServices(providers, "AU").map { it.name }
        assertEquals(listOf("Stan", "Netflix", "Disney Plus"), ordered)
    }

    @Test
    fun seerrAddressNormalisation() {
        assertEquals("http://nas:5055/", SeerrClient.normalize("nas:5055")?.toString())
        assertEquals("https://req.example.com/seerr/", SeerrClient.normalize("https://req.example.com/seerr")?.toString())
        assertNull(SeerrClient.normalize(" "))
    }

    @Test
    fun catalogueKeepsFeaturedServicesAndAddsOtherRegionsWellKnownOnes() {
        fun list(json: String) = TmdbJson.decodeFromString(ListSerializer(TmdbProvider.serializer()), json)
        val au = list("""[
            {"provider_id":8,"provider_name":"Netflix","display_priorities":{"AU":1}},
            {"provider_id":500,"provider_name":"Some Free Service","display_priorities":{"AU":2}},
            {"provider_id":501,"provider_name":"Another Niche One","display_priorities":{"AU":3}},
            {"provider_id":21,"provider_name":"Stan","display_priorities":{"AU":4}}
        ]""")
        val us = list("""[
            {"provider_id":8,"provider_name":"Netflix","display_priorities":{"US":1}},
            {"provider_id":15,"provider_name":"Hulu","display_priorities":{"US":2}},
            {"provider_id":600,"provider_name":"US Niche","display_priorities":{"US":3}},
            {"provider_id":531,"provider_name":"Paramount+","display_priorities":{"US":4}}
        ]""")
        val gb = list("""[
            {"provider_id":38,"provider_name":"BBC iPlayer","display_priorities":{"GB":1}},
            {"provider_id":531,"provider_name":"Paramount Plus","display_priorities":{"GB":2}}
        ]""")
        val services = TmdbClient.catalogue(au, mapOf("US" to us, "GB" to gb), "AU", limit = 2)
        // Stan is past the limit but kept; niche ones past it are cut; Netflix and Paramount aren't repeated.
        // The region's own first, then the rest by overall popularity (BBC iPlayer is listed after Hulu and Paramount+).
        assertEquals(listOf("Netflix", "Some Free Service", "Stan", "Hulu", "Paramount+", "BBC iPlayer"), services.map { it.name })
        assertEquals(listOf(null, null, null, "US", "US", "GB"), services.map { it.region })
        val gbFirst = TmdbClient.catalogue(au, linkedMapOf("GB" to gb, "US" to us), "AU", limit = 2)
        assertEquals(listOf("Hulu", "Paramount Plus", "BBC iPlayer"), gbFirst.drop(3).map { it.name })
        assertEquals(listOf(true, false, true, true, true, true), services.map { it.featured })
        // Each is its home country's version or the only one, so Discover shows no country.
        assertEquals("Hulu", services[3].label)
        assertEquals(listOf("US", null, "AU", "US", "US", "GB"), services.map { it.origin })
        assertEquals("From the UK", services[5].originLabel)
    }

    @Test
    fun serviceKeysIgnorePlusSignsAndAdTiers() {
        assertEquals("disney plus", TmdbClient.serviceKey("Disney+"))
        assertEquals("netflix", TmdbClient.serviceKey("Netflix Standard with Ads"))
        assertEquals("apple tv", TmdbClient.serviceKey("Apple TV+"))
        assertEquals("peacock", TmdbClient.serviceKey("Peacock Premium Plus"))
        assertEquals("hbo max", TmdbClient.serviceKey("Max"))
        assertEquals("paramount plus", TmdbClient.serviceKey("Paramount+ Premium"))
        assertEquals("tvnz plus", TmdbClient.serviceKey("TVNZ+"))
    }
}
