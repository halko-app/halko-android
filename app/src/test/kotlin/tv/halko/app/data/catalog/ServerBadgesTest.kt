// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId

class ServerBadgesTest {
    private val a = SourceId("a")
    private val b = SourceId("b")

    private fun film(id: String, tmdb: Long?, source: SourceId = a) =
        MediaItem(MediaRef(source, id), MediaType.MOVIE, "Film $id", externalIds = ExternalIds(tmdb = tmdb))

    /** Every film with an id is also on server b. */
    private val asked = mutableListOf<List<String>>()
    private fun look(items: List<MediaItem>): ServerHosts? {
        asked += items.map { it.ref.itemId }
        return ServerHosts.of(items.mapNotNull { it.externalIds.tmdb }.map { ServerHosts.Row(b, "MOVIE", ExternalIds(tmdb = it)) })
    }

    @Test
    fun `cards asked together are answered in one look-up, and remembered`() = runTest {
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val badges = ServerBadges(scope, { look(it) })
        val films = (1..5).map { film("$it", it.toLong()) }

        val answers = films.map { f -> scope.async { badges.of(f) } }
        testScheduler.advanceUntilIdle()

        assertEquals(List(5) { listOf(a, b) }, answers.awaitAll())
        assertEquals(1, asked.size)
        assertEquals(listOf(a, b), badges.cached(films[0]))
        scope.cancel()
    }

    @Test
    fun `a title without ids is on its own server, with nothing to look up`() = runTest {
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val badges = ServerBadges(scope, { look(it) })

        assertEquals(listOf(a), badges.cached(film("x", null)))
        assertEquals(listOf(a), badges.of(film("x", null)))
        assertEquals(0, asked.size)
        scope.cancel()
    }

    @Test
    fun `no answer, as in light mode, shows the card's own server and isn't kept`() = runTest {
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val badges = ServerBadges(scope, { null })
        val f = film("1", 1)

        val answer = scope.async { badges.of(f) }
        testScheduler.advanceUntilIdle()

        assertEquals(listOf(a), answer.await())
        assertNull(badges.cached(f))
        scope.cancel()
    }

    @Test
    fun `a change to the catalogue forgets what was known, and only the most recent titles are kept`() = runTest {
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val badges = ServerBadges(scope, { look(it) }, keep = 2)
        val films = (1..3).map { film("$it", it.toLong()) }

        films.map { f -> scope.async { badges.of(f) } }.also { testScheduler.advanceUntilIdle() }.awaitAll()
        assertNull(badges.cached(films[0]))
        assertEquals(listOf(a, b), badges.cached(films[2]))

        val before = badges.generation.value
        badges.clear()
        assertNull(badges.cached(films[2]))
        // Cards on screen see the change and ask again.
        assertEquals(before + 1, badges.generation.value)
        scope.cancel()
    }

    @Test
    fun `a card that leaves the screen before its turn isn't looked up`() = runTest {
        val scope = TestScope(StandardTestDispatcher(testScheduler))
        val badges = ServerBadges(scope, { look(it) })

        val gone = scope.async { badges.of(film("1", 1)) }
        val stays = scope.async { badges.of(film("2", 2)) }
        testScheduler.runCurrent()
        gone.cancel()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf(a, b), stays.await())
        assertEquals(listOf(listOf("2")), asked)
        scope.cancel()
    }
}
