// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.BrowseQuery

class SiloSortTest {
    private val mapper = SiloMapper(SourceId("silo:den:p1"), "http://192.168.1.20:8090".toHttpUrl())

    @Test
    fun sortsUseTheNamesTheServerAccepts() {
        fun sort(sort: BrowseQuery.Sort, descending: Boolean = true) = SiloSource.sortParam(BrowseQuery(sort, descending))
        assertEquals("title", sort(BrowseQuery.Sort.TITLE, descending = false))
        assertEquals("-added_at", sort(BrowseQuery.Sort.ADDED))
        assertEquals("-release_date", sort(BrowseQuery.Sort.RELEASED))
        assertEquals("-rating_imdb", sort(BrowseQuery.Sort.RATING))
        assertEquals("-date_viewed", sort(BrowseQuery.Sort.LAST_WATCHED))
    }

    @Test
    fun aListingThatWantsBitratesIsSortedByThem() {
        // The server only sends a title's bitrate in a listing sorted by it.
        assertEquals("-bitrate", SiloSource.sortParam(BrowseQuery(withBitrate = true)))
    }

    @Test
    fun cardsCarryTheBitrateWhenTheListingHasIt() {
        val sorted = SiloJson.decodeFromString(
            CatalogItem.serializer(),
            """{"content_id":"m1","type":"movie","title":"Film","sort_metrics":{"bitrate_kbps":42000}}""",
        )
        assertEquals(42_000, mapper.item(sorted).bitrateKbps)
        assertNull(mapper.item(sorted.copy(sortMetrics = null)).bitrateKbps)
    }
}
