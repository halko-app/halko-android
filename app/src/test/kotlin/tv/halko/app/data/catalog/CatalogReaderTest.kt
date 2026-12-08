// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.A
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.film
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.read
import tv.halko.app.data.sections.LibraryLoading
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import java.util.concurrent.ConcurrentLinkedQueue

/** The catalogue for a server whose user can change (a Plex Home user switched): lookups, and reading libraries again. */
class CatalogReaderTest {
    private val jdbc = JdbcCatalogSql()
    private val store = CatalogStores.fresh(jdbc)

    @After fun close() = jdbc.close()

    /** A server read as [reader], with a library for each of [libraries]; reading one in [failing] fails. */
    private class Server(
        override val reader: String?,
        private val libraries: List<String> = listOf("films"),
        private val titles: List<MediaItem> = emptyList(),
    ) : MediaSource {
        override val id = A
        override val capabilities = emptySet<MediaSource.Capability>()
        @Volatile var failing: Set<String> = emptySet()
        /** Libraries read in full, in order. */
        val read = ConcurrentLinkedQueue<String>()
        override suspend fun libraries() = libraries.map { Library(MediaRef(A, it), it, MediaType.MOVIE) }
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> {
            // The newest-first look for new titles isn't a full read.
            if (query.sort == BrowseQuery.Sort.ADDED) return Page(emptyList())
            read += library.itemId
            if (library.itemId in failing) error("server unreachable")
            return Page(titles)
        }
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    private fun <T> with(server: Server, loading: Flow<LibraryLoading> = flowOf(LibraryLoading()), start: Boolean = false, body: suspend (CatalogManager) -> T): T = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = CatalogManager(store, SourceRegistry().apply { register(server) }, scope, loading)
        try {
            if (start) manager.start()
            body(manager)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    private val ids = ExternalIds(imdb = "tt1")
    private val alpha = film(A, "1", "Alpha", ids)

    @Test
    fun `a title is found for watch history in a library read as another user`() {
        // As after the upgrade that started recording the user: no user recorded yet.
        store.read(A, "films", alpha)
        val found = with(Server(reader = "home:kids")) { it.find(A, MediaType.MOVIE, ids) }
        assertEquals(MediaRef(A, "1"), found)
    }

    @Test
    fun `libraries read as another user are named as waiting, and left out of All servers`() {
        store.read(A, "films", alpha, reader = "home:kids")
        store.read(A, "kids", film(A, "2", "Beta"), reader = "home:alex")
        val films = Library(MediaRef(A, "films"), "films", MediaType.MOVIE)
        val kids = Library(MediaRef(A, "kids"), "kids", MediaType.MOVIE)
        val (waiting, scope) = with(Server(reader = "home:kids")) { it.awaitingRead(listOf(films, kids)) to it.scopeOf(listOf(films, kids), merged = true) }
        assertEquals(listOf(kids), waiting)
        assertEquals(listOf(A to "films"), scope.libraries)
    }

    @Test
    fun `a server read lately reads again only its libraries read as another user`() {
        val now = System.currentTimeMillis()
        store.read(A, "films", alpha, at = now, reader = "home:kids")
        store.read(A, "kids", film(A, "2", "Beta"), at = now, reader = "home:alex")
        val server = Server(reader = "home:kids", libraries = listOf("films", "kids"))
        with(server, start = true) { it.refreshDue(); it.refreshDue() }
        assertEquals(listOf("kids"), server.read.toList())
    }

    @Test
    fun `a library whose read again fails isn't tried again in every round`() {
        val now = System.currentTimeMillis()
        store.read(A, "films", alpha, at = now)
        val server = Server(reader = "home:kids").apply { failing = setOf("films") }
        with(server, start = true) { it.refreshDue(); it.refreshDue(); it.refreshDue() }
        assertEquals(listOf("films"), server.read.toList())
    }

    @Test
    fun `a title is found for watch history in a library that is off`() {
        store.read(A, "films", alpha, at = System.currentTimeMillis(), reader = "home:kids")
        val found = with(Server(reader = "home:kids", titles = listOf(alpha)), flowOf(LibraryLoading(hidden = setOf("a/films"))), start = true) { manager ->
            // The Off choice is known once screens have been told of it.
            withTimeout(5_000) { while (manager.revision.value == 0) delay(10) }
            manager.find(A, MediaType.MOVIE, ids)
        }
        assertEquals(MediaRef(A, "1"), found)
    }
}
