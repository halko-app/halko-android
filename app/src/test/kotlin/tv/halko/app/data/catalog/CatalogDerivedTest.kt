// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.SourceId
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.QualityFilter
import tv.halko.app.ui.library.StatusFilter
import tv.halko.app.ui.library.criticScore

/** The values stored beside each title for filtering and sorting agree with the screens' own rules. */
class CatalogDerivedTest {
    private fun item(resolution: String? = null, status: String? = null, ratings: List<Rating> = emptyList()) =
        MediaItem(MediaRef(SourceId("a"), "1"), MediaType.MOVIE, "Alpha", resolution = resolution, showStatus = status, ratings = ratings)

    @Test
    fun `the stored resolution rank picks the same quality filter`() {
        for (label in listOf(null, "", "sd", "480p", "576i", "hd", "720p", "fhd", "1080p", "1080i", "1440p", "4k", "UHD", "2160p", "8K", "odd")) {
            val rank = CatalogDerived.resolutionRank(label)
            val filter = LibraryFilters.resolutionOf(item(resolution = label))
            assertEquals("for $label", filter, CatalogDerived.qualityOf(rank))
        }
    }

    @Test
    fun `a higher rank is a sharper picture`() {
        val ranks = listOf("480p", "720p", "1080p", "1440p", "2160p").map { CatalogDerived.resolutionRank(it)!! }
        assertEquals(ranks.sorted(), ranks)
        assertEquals(ranks.toSet().size, ranks.size)
    }

    @Test
    fun `the stored status kind picks the same status filter`() {
        for (status in listOf(null, "", "returning", "Returning Series", "continuing", "in production", "upcoming", "planned", "ended", "Canceled", "cancelled", "pilot")) {
            val kind = CatalogDerived.statusKind(status)
            assertEquals("for $status", LibraryFilters.statusOf(item(status = status)), kind?.let { StatusFilter.entries[it - 1] })
        }
    }

    @Test
    fun `the stored critic score is the one the critic sort uses`() {
        val rated = item(ratings = listOf(Rating(Rating.Source.IMDB, 7f), Rating(Rating.Source.RT_CRITIC, 88f)))
        assertEquals(rated.criticScore?.toDouble(), CatalogDerived.critic(rated.ratings))
        assertEquals(null, CatalogDerived.critic(emptyList()))
    }

    @Test
    fun `genres are stored once each, by their lower-case name`() {
        assertEquals(listOf("drama" to "Drama", "sci-fi" to "Sci-Fi"), CatalogDerived.genreKeys(listOf("Drama", " Sci-Fi ", "drama", " ")))
    }

    private fun CatalogDerived.qualityOf(rank: Int?): QualityFilter? = when (rank) {
        null -> null
        5 -> QualityFilter.UHD
        3, 4 -> QualityFilter.FHD
        2 -> QualityFilter.HD
        1 -> QualityFilter.SD
        else -> error("rank $rank")
    }
}
