// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaType
import tv.halko.app.discover.DiscoverTitle
import java.io.IOException

class RowFetchesTest {

    private val film = DiscoverTitle(1, MediaType.MOVIE, "A film", 2024, null, null, null, null)

    @Test
    fun aFailedFetchGivesAnEmptyRowAndMarksThePageIncomplete() = runTest {
        val fetches = RowFetches()
        val ok = fetches.titles { listOf(film) }
        val failed = fetches.titles { throw IOException("offline") }

        assertEquals(listOf(film), ok)
        assertTrue(failed.isEmpty())
        assertFalse(fetches.complete)
    }

    @Test
    fun aPageWhoseFetchesAllWorkedIsComplete() = runTest {
        val fetches = RowFetches()
        fetches.titles { emptyList() }
        assertTrue(fetches.complete)
        assertNull(fetches.failure)
    }

    @Test
    fun nothingShownAfterAFailureRaisesThatFailure() = runTest {
        val fetches = RowFetches()
        val error = IOException("offline")
        val rows = listOf(DiscoverRow("Trending", fetches.titles { throw error }))

        val thrown = runCatching { shownRows(rows, listOf(fetches)) }.exceptionOrNull()
        assertSame(error, thrown)
    }

    @Test
    fun rowsThatCameBackAreShownEvenWhenAnotherFailed() = runTest {
        val fetches = RowFetches()
        val rows = listOf(
            DiscoverRow("Trending", fetches.titles { throw IOException("offline") }),
            DiscoverRow("Popular", fetches.titles { listOf(film) }),
        )
        assertEquals(listOf("Popular"), shownRows(rows, listOf(fetches)).map { it.title })
    }

    @Test
    fun nothingShownWithoutAFailureIsAnEmptyPage() {
        assertTrue(shownRows(listOf(DiscoverRow("Trending", emptyList())), listOf(RowFetches())).isEmpty())
    }
}
