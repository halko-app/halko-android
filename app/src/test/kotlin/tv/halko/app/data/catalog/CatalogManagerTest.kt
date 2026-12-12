// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import kotlinx.coroutines.CoroutineExceptionHandler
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
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.Trailer
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.A
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.film
import tv.halko.app.data.catalog.CatalogStoreTest.Companion.read
import tv.halko.app.data.sections.LibraryLoading
import tv.halko.app.data.smart.SmartList
import tv.halko.app.ui.library.LibraryFacets
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.LibrarySort
import tv.halko.app.ui.library.SortChoice
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * The catalogue's keeper when the database fails part-way (a full disk, a scratch table that couldn't be made): the
 * failure is logged and the round carries on, rather than closing Halko on every start.
 */
class CatalogManagerTest {
    private val jdbc = JdbcCatalogSql()
    private val sql = Failing(jdbc)
    private val store = CatalogStores.fresh(jdbc).let { CatalogStore { sql } }

    @After fun close() = jdbc.close()

    /** [CatalogSql] whose statements starting with any of [failing] throw [error], as SQLite does when the disk is full. */
    private class Failing(private val db: JdbcCatalogSql) : CatalogSql {
        @Volatile var failing: List<String> = emptyList()
        @Volatile var error: () -> Throwable = { RuntimeException("database or disk is full") }
        /** Statements that failed, in order. */
        val failed = ConcurrentLinkedQueue<String>()
        /** Told of each statement before it runs. */
        @Volatile var before: (String) -> Unit = {}

        private fun check(statement: String) {
            before(statement)
            if (failing.any { statement.startsWith(it) }) {
                failed += statement
                throw error()
            }
        }

        override fun exec(sql: String, args: List<Any?>) = check(sql).let { db.exec(sql, args) }
        override fun change(sql: String, args: List<Any?>): Int = check(sql).let { db.change(sql, args) }
        override fun <T> query(sql: String, args: List<String>, read: (CatalogSql.Rows) -> T): T = check(sql).let { db.query(sql, args, read) }
        override fun numbers(sql: String, args: List<String>): LongArray = check(sql).let { db.numbers(sql, args) }
        override fun <T> transaction(block: () -> T): T = db.transaction(block)
    }

    /** A server with one film library, which holds [titles]. */
    private class Server(
        private val titles: List<MediaItem> = listOf(film(A, "2", "New")),
        override val reader: String? = null,
        private val nextCursor: String? = null,
        private val answer: suspend (MediaRef) -> TitleDetails? = { null },
    ) : MediaSource {
        val requests = AtomicInteger()
        override suspend fun details(ref: MediaRef) = answer(ref)
        override val id = A
        override val capabilities = emptySet<MediaSource.Capability>()
        override suspend fun libraries(): List<Library> {
            requests.incrementAndGet()
            return listOf(Library(MediaRef(A, "films"), "Films", MediaType.MOVIE))
        }
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page(titles, nextCursor)
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    /**
     * Starts a manager over a server holding one new film, runs [body] with statements starting with any of [failing]
     * failing, and returns what reached the app's crash handler.
     */
    private fun crashes(
        failing: List<String>,
        safety: HeapSafety = HeapSafety.NONE,
        loading: Flow<LibraryLoading> = flowOf(LibraryLoading()),
        server: MediaSource = Server(),
        body: suspend (CatalogManager) -> Unit,
    ): List<Throwable> = runBlocking {
        val crashes = Collections.synchronizedList(ArrayList<Throwable>())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> crashes += e })
        val registry = SourceRegistry().apply { register(server) }
        val manager = CatalogManager(store, registry, scope, loading, safety)
        sql.failing = failing
        try {
            manager.start()
            body(manager)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
        crashes.toList()
    }

    /** A round of reads in which [steps] fail ends normally, and the next round reads the library. */
    private fun roundSurvives(vararg steps: String) {
        store.read(A, "films", film(A, "1", "Old"), at = 0L)
        val crashes = crashes(steps.toList()) { manager ->
            manager.refreshDue()
            assertTrue("${steps.toList()} not tried", sql.failed.isNotEmpty())
            assertEquals(false, manager.syncing.value)
            sql.failing = emptyList()
            manager.refreshDue()
        }
        assertEquals(emptyList<Throwable>(), crashes)
        assertEquals(listOf("2"), store.libraryRefs(A, "films").map { it.itemId })
    }

    @Test fun `a scratch table that can't be emptied or is missing`() = roundSurvives("DELETE FROM item_stage")

    @Test fun `a database that opened read-only, so nothing can be written`() = roundSurvives("INSERT", "UPDATE", "DELETE")

    @Test fun `a library that can't be swapped in`() = roundSurvives("INSERT OR REPLACE INTO item (")

    @Test fun `when a server was last read can't be found`() = roundSurvives("SELECT MIN(synced_at)")

    @Test fun `libraries a server dropped can't be looked up`() = roundSurvives("SELECT DISTINCT library FROM library_sync")

    @Test fun `the titles a library already holds can't be looked up`() = roundSurvives("SELECT id FROM item WHERE source = ? AND library = ? AND id IN")

    /** A server with a film library per name in [names], each holding one film, that counts each library's whole reads. */
    private class Libraries(private val names: List<String>) : MediaSource {
        val reads = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
        override val id = A
        override val capabilities = emptySet<MediaSource.Capability>()
        override suspend fun libraries() = names.map { Library(MediaRef(A, it), it, MediaType.MOVIE) }
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> {
            // A whole read, not the look for new titles (newest first).
            if (query.sort != BrowseQuery.Sort.ADDED) reads.getOrPut(library.itemId) { AtomicInteger() }.incrementAndGet()
            return Page(listOf(film(A, "${library.itemId}-1", "Film")))
        }
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    @Test
    fun `a round cut short carries on with the libraries it didn't reach`() = runBlocking {
        val now = System.currentTimeMillis()
        // The last round read the first library, then stopped (a time limit, Halko closing) before the second.
        store.read(A, "first", film(A, "first-1", "Film"), at = now - 60_000)
        val server = Libraries(listOf("first", "second"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = CatalogManager(store, SourceRegistry().apply { register(server) }, scope, flowOf(LibraryLoading()), HeapSafety.NONE)
        try {
            manager.start()
            manager.refreshDue()
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
        // Each read starts from the first library otherwise, so one that never fits the time limit is never finished.
        assertEquals(null, server.reads["first"]?.get())
        assertTrue((server.reads["second"]?.get() ?: 0) >= 1)
    }

    @Test
    fun `new titles that can't be added are added next time`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        val crashes = crashes(listOf("SELECT gid FROM item WHERE source = ? AND id = ?")) { manager ->
            manager.refreshDue()
            assertTrue(sql.failed.isNotEmpty())
            sql.failing = emptyList()
            manager.refreshDue()
        }
        assertEquals(emptyList<Throwable>(), crashes)
        assertEquals(setOf("1", "2"), store.libraryRefs(A, "films").map { it.itemId }.toSet())
    }

    @Test
    fun `running out of memory while a library is swapped in marks the next start for light mode`() {
        store.read(A, "films", film(A, "1", "Old"), at = 0L)
        var marked = false
        sql.error = { OutOfMemoryError("made up") }
        val crashes = crashes(listOf("INSERT OR REPLACE INTO item ("), HeapSafety(memoryError = { marked = true })) { it.refreshDue() }
        assertEquals(emptyList<Throwable>(), crashes)
        assertTrue(marked)
    }

    @Test
    fun `a library turned off that can't be dropped stays until next time`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        val crashes = crashes(listOf("DELETE FROM item WHERE source = ?"), loading = flowOf(LibraryLoading(unread = setOf("a/films")))) { manager ->
            withTimeout(5_000) { while (sql.failed.isEmpty()) delay(10) }
            // Waits for the drop to finish: rounds take turns.
            manager.refreshDue()
        }
        assertEquals(emptyList<Throwable>(), crashes)
        assertEquals(listOf("1"), store.libraryRefs(A, "films").map { it.itemId })
    }

    @Test
    fun `a rebuild that can't empty the catalogue leaves it, and light mode, as they were`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        var left = false
        val crashes = crashes(listOf("DELETE FROM item"), HeapSafety(tryAgain = { left = true })) { it.rebuild() }
        assertEquals(emptyList<Throwable>(), crashes)
        assertEquals(listOf("1"), store.libraryRefs(A, "films").map { it.itemId })
        assertEquals(false, left)
    }

    @Test
    fun `watching that can't be noted is left for the next read`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        val crashes = crashes(listOf("UPDATE item SET")) { manager ->
            manager.noteProgress(MediaRef(A, "1"), positionMs = 600_000, durationMs = 6_000_000)
            manager.noteProgress(MediaRef(A, "1"), positionMs = 5_900_000, durationMs = 6_000_000)
            manager.noteWatched(MediaRef(A, "1"), watched = false)
            assertEquals(3, sql.failed.count { it.startsWith("UPDATE item SET position") || it.startsWith("UPDATE item SET watched") })
        }
        assertEquals(emptyList<Throwable>(), crashes)
    }

    @Test
    fun `a short look is not noted as progress`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        val crashes = crashes(listOf("UPDATE item SET")) { manager ->
            // Under 5 % of a 100-minute film: the servers keep no resume point for it either.
            manager.noteProgress(MediaRef(A, "1"), positionMs = 200_000, durationMs = 6_000_000)
            // Only position and watched writes count: the manager's own start-up work may group titles meanwhile.
            assertEquals(0, sql.failed.count { it.startsWith("UPDATE item SET position") || it.startsWith("UPDATE item SET watched") })
            // Past 90 %: watched.
            manager.noteProgress(MediaRef(A, "1"), positionMs = 5_400_000, durationMs = 6_000_000)
            assertEquals(1, sql.failed.count { it.startsWith("UPDATE item SET watched") })
        }
        assertEquals(emptyList<Throwable>(), crashes)
    }

    @Test
    fun `a round stopped just after a library is written still tells the screens`() {
        // Numbered already, so nothing waits for a regroup that would move the screens on anyway.
        store.read(A, "films", film(A, "1", "Kept"), at = 0L)
        store.regroup()
        val crashes = crashes(failing = emptyList(), server = Server(listOf(film(A, "1", "Kept")))) { manager ->
            val told = AtomicInteger(-1)
            sql.before = { statement ->
                // The last step of the write: Halko leaves the screen at this moment, which stops the round.
                if (statement.startsWith("INSERT OR REPLACE INTO library_sync")) {
                    told.set(manager.revision.value)
                    manager.offScreen()
                }
            }
            manager.onScreen()
            withTimeout(5_000) { while (told.get() < 0) delay(10) }
            sql.before = {}
            // Waits for the stopped round to let go: rounds take turns. The library is fresh, so this one reads nothing.
            manager.refreshDue()
            assertTrue("the library's new row ids were never announced", manager.revision.value > told.get())
        }
        assertEquals(emptyList<Throwable>(), crashes)
    }

    @Test
    fun `reads that fail give an empty answer rather than closing the app`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        val library = Library(MediaRef(A, "films"), "Films", MediaType.MOVIE)
        val item = film(A, "1", "Old")
        val crashes = crashes(listOf("SELECT")) { manager ->
            val scope = manager.scopeOf(listOf(library), merged = false)
            assertEquals(0, manager.titleCount())
            assertEquals(0, manager.libraryCount(A, "films"))
            assertEquals(false, manager.synced(library))
            assertEquals(0, manager.spine(scope, LibraryFilters(), SortChoice(LibrarySort.TITLE)).size)
            assertEquals(emptyMap<Long, MergedTitle>(), manager.window(scope, listOf(1L)))
            assertEquals(LibraryFacets(), manager.facets(scope).first)
            assertEquals(emptyList<Any>(), manager.builtRows(scope, emptyList()))
            assertEquals(emptyList<Any>(), manager.smartRows(listOf(SmartList("1", "Mine"))))
            assertEquals(emptyList<String>() to emptyList<String>(), manager.smartChoices())
            assertEquals(emptyList<Any>(), manager.mergedFor(listOf(ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 1))), byTitle = true))
            assertEquals(listOf(item), manager.hydrate(listOf(item)))
            assertEquals(emptyList<Any>(), manager.libraryRefs(A, "films"))
            assertEquals(emptyList<Any>(), manager.cinemaTrailers(item, 3))
            assertEquals(emptyList<Any>(), manager.recentShows(setOf(A), since = 0L, limit = 5))
            assertEquals(null, manager.libraryContents(A, "films"))
            assertEquals(null, manager.find(A, MediaType.MOVIE, ExternalIds(tmdb = 1)))
            assertEquals(null, manager.owned(MediaType.MOVIE, listOf(1L)))
            assertEquals(emptyList<Any>(), manager.copiesOf(item.copy(externalIds = ExternalIds(tmdb = 1))))
        }
        assertEquals(emptyList<Throwable>(), crashes)
    }

    @Test
    fun `running out of memory in a pass over the catalogue marks the next start for light mode`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        var marked = false
        sql.error = { OutOfMemoryError("made up") }
        val crashes = crashes(listOf("SELECT source"), HeapSafety(memoryError = { marked = true })) { manager ->
            assertEquals(emptyList<Any>(), manager.smartRows(listOf(SmartList("1", "Mine"))))
        }
        assertEquals(emptyList<Throwable>(), crashes)
        assertTrue(marked)
    }

    @Test
    fun `smart rows and list matches leave out the libraries they're told to`() {
        val now = System.currentTimeMillis()
        store.read(A, "films", film(A, "1", "Harbour Lights", ExternalIds(tmdb = 1)), at = now)
        store.read(A, "late", film(A, "2", "Night Shift", ExternalIds(tmdb = 2)), at = now)
        val listed = listOf(ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 1)), ListedTitle(MediaType.MOVIE, ExternalIds(tmdb = 2)))
        val crashes = crashes(emptyList()) { manager ->
            val all = manager.smartRows(listOf(SmartList("1", "Mine"))).single().items.map { it.title }.toSet()
            assertEquals(setOf("Harbour Lights", "Night Shift"), all)
            val some = manager.smartRows(listOf(SmartList("1", "Mine")), leaveOut = setOf("a/late")).single().items.map { it.title }.toSet()
            assertEquals(setOf("Harbour Lights"), some)
            assertEquals(listOf("Harbour Lights"), manager.mergedFor(listed, byTitle = false, leaveOut = setOf("a/late")).map { it.primary.title })
        }
        assertEquals(emptyList<Throwable>(), crashes)
    }

    @Test
    fun `in light mode, smart rows don't read the whole catalogue`() {
        store.read(A, "films", film(A, "1", "Old"), at = System.currentTimeMillis())
        val crashes = crashes(listOf("SELECT source"), HeapSafety(light = { true })) { manager ->
            assertEquals(emptyList<Any>(), manager.smartRows(listOf(SmartList("1", "Mine"))))
            assertEquals(emptyList<String>(), sql.failed.toList())
        }
        assertEquals(emptyList<Throwable>(), crashes)
    }

    @Test
    fun `a repeated cursor leaves the old library in place even after a batch was staged`() {
        store.read(A, "films", film(A, "old", "Old"))
        val server = Server(List(600) { film(A, "$it", "Film $it") }, nextCursor = "same")
        crashes(emptyList(), server = server) { it.refreshDue() }
        assertEquals(listOf(MediaRef(A, "old")), store.libraryRefs(A, "films"))
        assertEquals(1000L, store.lastSync(A))
    }

    @Test
    fun `an empty library list keeps the server's libraries`() {
        store.read(A, "films", film(A, "1", "Old"))
        crashes(emptyList(), server = Libraries(emptyList())) { it.refreshDue() }
        assertEquals(1, store.count(A, "films"))
    }

    @Test
    fun `an empty read keeps a populated library and its last read time`() {
        store.read(A, "films", film(A, "1", "Old"))
        crashes(emptyList(), server = Server(emptyList())) { manager ->
            manager.refreshDue()
            assertEquals(1, store.count(A, "films"))
            assertEquals(1000L, store.lastSync(A))
            // Empty a second time in a row: the library really was emptied.
            manager.refreshDue()
            assertEquals(0, store.count(A, "films"))
        }
    }

    @Test
    fun `a failed reader check leaves the scope intact`() {
        val server = Server(reader = "home:kids")
        crashes(listOf("SELECT source, library, reader"), server = server) { manager ->
            assertEquals(listOf(A to "films"), manager.scopeOf(server.libraries(), merged = true).libraries)
            assertTrue(sql.failed.isNotEmpty())
        }
    }

    @Test
    fun `paused reads skip the new titles check`() {
        val server = Server()
        crashes(emptyList(), HeapSafety(paused = { true }), server = server) { it.refreshDue() }
        assertEquals(0, server.requests.get())
        assertEquals(0, store.count())
    }

    @Test
    fun `only a full check moves the timer`() {
        val server = Server()
        crashes(emptyList(), server = server) { manager ->
            manager.checkNew(server)
            assertEquals(null, manager.lastCheck)
            manager.checkNew()
            assertTrue(manager.lastCheck != null)
        }
    }

    @Test
    fun `both a part played and a finished episode make their shows recent`() {
        fun show(id: String) = MediaItem(MediaRef(A, id), MediaType.SHOW, id, externalIds = ExternalIds(tmdb = id.toLong()))
        store.read(A, "shows", show("1"), show("2"), at = System.currentTimeMillis())
        crashes(emptyList()) { manager ->
            manager.noteProgress(MediaRef(A, "ep1"), 600_000, 6_000_000, MediaRef(A, "1"))
            manager.noteProgress(MediaRef(A, "ep2"), 6_000_000, 6_000_000, MediaRef(A, "2"))
            val recent = store.recentShows(listOf(A), emptySet(), since = 0, limit = 5)
            assertEquals(setOf("1", "2"), recent.map { it.title }.toSet())
            assertTrue(recent.none { it.watchState.watched })
        }
    }

    private fun trailerFilms(count: Int) = List(count) { film(A, "$it", "Film $it").copy(contentRating = "G") }

    @Test
    fun `failed details requests leave the server eligible for trailers`() {
        val films = trailerFilms(CatalogManager.TRAILER_TRIES)
        store.read(A, "films", *films.toTypedArray(), at = System.currentTimeMillis())
        val trailer = MediaRef(A, "trailer")
        var fail = true
        val server = Server(films) {
            if (fail) error("offline")
            TitleDetails(trailer = Trailer(ref = trailer))
        }
        crashes(emptyList(), server = server) { manager ->
            val main = film(A, "main", "Main")
            assertTrue(manager.cinemaTrailers(main, 1).isEmpty())
            fail = false
            assertEquals(listOf(trailer), manager.cinemaTrailers(main, 1))
        }
    }

    @Test
    fun `a trailer survives another request timing out in the same batch`() {
        val films = trailerFilms(2)
        store.read(A, "films", *films.toTypedArray(), at = System.currentTimeMillis())
        val trailer = MediaRef(A, "trailer")
        val server = Server(films) { ref ->
            if (ref == films.first().ref) kotlinx.coroutines.awaitCancellation()
            TitleDetails(trailer = Trailer(ref = trailer))
        }
        crashes(emptyList(), server = server) { manager ->
            assertEquals(listOf(trailer), manager.cinemaTrailers(film(A, "main", "Main"), 2))
        }
    }
}
