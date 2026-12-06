// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.discover

import tv.halko.app.core.model.MediaType
import tv.halko.app.discover.TmdbClient.Companion.serviceParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class ServiceParamsTest {
    private val today = LocalDate.of(2026, 12, 5)

    @Test
    fun everyRowIsLimitedToTheServiceInTheRegion() {
        val p = serviceParams(8, MediaType.MOVIE, ServiceSort.POPULAR, null, "AU", today)
        assertEquals("8", p["with_watch_providers"])
        assertEquals("AU", p["watch_region"])
        assertEquals("flatrate", p["with_watch_monetization_types"])
        assertEquals("popularity.desc", p["sort_by"])
        assertFalse(p.containsKey("with_genres"))
    }

    @Test
    fun trendingLooksAtRecentFilmsAndShowsOnAir() {
        val movie = serviceParams(8, MediaType.MOVIE, ServiceSort.TRENDING, null, "AU", today)
        assertEquals("2026-06-08", movie["primary_release_date.gte"])
        val show = serviceParams(8, MediaType.SHOW, ServiceSort.TRENDING, null, "AU", today)
        assertEquals("2026-11-21", show["air_date.gte"])
    }

    @Test
    fun newestStopsAtTodayAndNeedsSomeVotes() {
        val show = serviceParams(8, MediaType.SHOW, ServiceSort.NEWEST, 35, "AU", today)
        assertEquals("first_air_date.desc", show["sort_by"])
        assertEquals("2026-12-05", show["first_air_date.lte"])
        assertEquals("35", show["with_genres"])
        assertEquals("10", show["vote_count.gte"])
    }

    @Test
    fun topRatedNeedsEnoughVotes() {
        assertEquals("300", serviceParams(8, MediaType.MOVIE, ServiceSort.TOP_RATED, null, "AU", today)["vote_count.gte"])
        assertEquals("150", serviceParams(8, MediaType.SHOW, ServiceSort.TOP_RATED, null, "AU", today)["vote_count.gte"])
    }
}
