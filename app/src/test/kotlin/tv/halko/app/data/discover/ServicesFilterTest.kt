// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.discover.ServiceSort

class ServicesFilterTest {
    @Test
    fun theDefaultIsTrendingEverythingNothingHidden() {
        val f = ServicesFilter()
        assertEquals(ServicesSort.TRENDING, f.sort)
        assertEquals(ServicesKind.ALL, f.kind)
        assertFalse(f.hideOwned)
    }

    @Test
    fun encodingRoundTrips() {
        val f = ServicesFilter(ServicesSort.TOP_RATED, ServicesKind.SHOWS, hideOwned = true)
        assertEquals(f, ServicesFilter.decode(f.encode()))
        assertEquals(ServicesFilter(), ServicesFilter.decode(ServicesFilter().encode()))
    }

    @Test
    fun unknownOrMissingTextFallsBackToTheDefault() {
        assertEquals(ServicesFilter(), ServicesFilter.decode(null))
        assertEquals(ServicesFilter(), ServicesFilter.decode(""))
        assertEquals(ServicesFilter(), ServicesFilter.decode("junk"))
        // One part unknown: only that part falls back.
        assertEquals(ServicesFilter(ServicesSort.NEW, ServicesKind.ALL, hideOwned = true), ServicesFilter.decode("NEW,WHATEVER,1"))
    }

    @Test
    fun eachChoiceMapsToItsSortAndTypes() {
        assertEquals(ServiceSort.TRENDING, ServicesSort.TRENDING.sort)
        assertEquals(ServiceSort.NEWEST, ServicesSort.NEW.sort)
        assertEquals(ServiceSort.TOP_RATED, ServicesSort.TOP_RATED.sort)
        assertEquals(listOf(MediaType.SHOW, MediaType.MOVIE), ServicesKind.ALL.types)
        assertEquals(listOf(MediaType.MOVIE), ServicesKind.FILMS.types)
        assertEquals(listOf(MediaType.SHOW), ServicesKind.SHOWS.types)
    }

    @Test
    fun hidingOwnedTitlesDoesNotChangeWhatIsFetched() {
        val shown = ServicesFilter(ServicesSort.NEW, ServicesKind.FILMS, hideOwned = false)
        assertEquals(shown.fetchKey, shown.copy(hideOwned = true).fetchKey)
        assertTrue(shown.fetchKey != shown.copy(kind = ServicesKind.SHOWS).fetchKey)
    }
}
