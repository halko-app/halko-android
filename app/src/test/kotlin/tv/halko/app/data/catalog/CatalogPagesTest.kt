// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.SourceId

class CatalogPagesTest {
    private fun film(n: Int) = MediaItem(MediaRef(SourceId("a"), "$n"), MediaType.MOVIE, "Film $n")

    /** [total] films, [size] a page, the cursor being the next film's number. */
    private fun server(total: Int, size: Int): suspend (String?) -> Page<MediaItem> = { cursor ->
        val from = cursor?.toInt() ?: 0
        val to = minOf(from + size, total)
        Page((from until to).map(::film), if (to < total) "$to" else null)
    }

    @Test
    fun everyTitleOfAVeryLargeLibraryIsRead() = runTest {
        var read = 0
        CatalogPages.read(server(total = 45_000, size = 60)) { read += it.size }
        assertEquals(45_000, read)
    }

    @Test
    fun titlesAreHandedOverInBatchesNotHeldTogether() = runTest {
        val batches = ArrayList<Int>()
        CatalogPages.read(server(total = 1_500, size = 60), batch = 600) { batches += it.size }
        assertEquals(listOf(600, 600, 300), batches)
    }

    @Test
    fun aServerRepeatingItsCursorStopsTheRead() = runTest {
        var asked = 0
        val result = runCatching { CatalogPages.read({ asked++; Page(listOf(film(asked)), "same") }) {} }
        assertEquals(IllegalStateException::class.java, result.exceptionOrNull()?.javaClass)
        assertEquals(2, asked)
    }

    @Test
    fun aServerThatNeverFinishesFailsTheRead() = runTest {
        var asked = 0
        val result = runCatching {
            CatalogPages.read({ Page(emptyList(), (++asked).toString()) }) {}
        }
        assertEquals(IllegalStateException::class.java, result.exceptionOrNull()?.javaClass)
        assertEquals(20_000, asked)
    }
}
