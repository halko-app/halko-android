// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Test

/** Continue watching's day limit on Emby: next episodes dated by the show's newest played episode. */
class EmbyNextUpAgeTest {
    private val since = 1_765_324_800_000L // 2025-12-10T00:00:00Z

    private fun next(series: String) = JfItem(id = "next-$series", type = "Episode", seriesId = series)
    private fun played(series: String, at: String?) = JfItem(id = "played-$series-$at", type = "Episode", seriesId = series, userData = JfUserData(lastPlayed = at))

    private fun kept(next: List<JfItem>, played: List<JfItem>, pageSize: Int = 3) =
        EmbyNextUpAge.kept(next, played, pageSize, since).map { it.seriesId }

    @Test
    fun `a show played since the limit stays and one played before it goes`() {
        val played = listOf(played("a", "2025-12-20T10:00:00.0000000Z"), played("b", "2025-11-01T10:00:00.0000000Z"))
        assertEquals(listOf("a"), kept(listOf(next("a"), next("b")), played))
    }

    @Test
    fun `the newest play of a show counts`() {
        val played = listOf(played("a", "2025-12-20T10:00:00Z"), played("a", "2025-01-01T10:00:00Z"))
        assertEquals(listOf("a"), kept(listOf(next("a")), played))
    }

    @Test
    fun `a show missing from a full page that already reaches past the limit goes`() {
        val played = listOf(
            played("a", "2025-12-20T10:00:00Z"),
            played("b", "2025-12-12T10:00:00Z"),
            played("c", "2025-11-01T10:00:00Z"),
        )
        assertEquals(listOf("a"), kept(listOf(next("a"), next("z")), played))
    }

    @Test
    fun `a show missing from a page that doesn't reach the limit stays, as nobody can tell`() {
        val full = listOf(played("a", "2025-12-20T10:00:00Z"), played("b", "2025-12-19T10:00:00Z"), played("c", "2025-12-18T10:00:00Z"))
        assertEquals(listOf("z"), kept(listOf(next("z")), full))
        val short = listOf(played("c", "2025-11-01T10:00:00Z"))
        assertEquals(listOf("z"), kept(listOf(next("z")), short))
    }

    @Test
    fun `plays that come back without their shows drop nothing`() {
        val bare = listOf("2025-12-20T10:00:00Z", "2025-11-02T10:00:00Z", "2025-11-01T10:00:00Z")
            .map { JfItem(id = "p-$it", type = "Episode", userData = JfUserData(lastPlayed = it)) }
        assertEquals(listOf("a", "b"), kept(listOf(next("a"), next("b")), bare))
    }

    @Test
    fun `a show whose plays have no date stays`() {
        val played = listOf(played("a", null), played("b", "2025-11-02T10:00:00Z"), played("c", "2025-11-01T10:00:00Z"))
        assertEquals(listOf("a"), kept(listOf(next("a")), played))
    }
}
