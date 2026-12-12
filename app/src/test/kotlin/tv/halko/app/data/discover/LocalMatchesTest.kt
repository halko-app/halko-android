// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import tv.halko.app.provider.ProviderException
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import kotlinx.coroutines.async
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.SourceRegistry
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.StreamingService
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.SyncIdentity

class LocalMatchesTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    @After fun tearDown() = scope.cancel()

    private open class FakeSource(name: String) : MediaSource {
        override val id = SourceId(name)
        override val capabilities = setOf(MediaSource.Capability.WATCH_SYNC)
        override suspend fun findLocal(identity: SyncIdentity): MediaRef? = MediaRef(id, "film")
        override suspend fun libraries(): List<Library> = emptyList()
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    private val film = DiscoverTitle(7, MediaType.MOVIE, "A film", 2024, null, null, null, null)

    private fun repository(registry: SourceRegistry, owned: Map<Long, MediaRef>?, jobs: CoroutineScope = scope) = DiscoverRepository(
        PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("discover.preferences_pb") },
        OkHttpClient(),
        registry,
        jobs,
    ) { _, _ -> owned }

    @Test
    fun aRemovedServerIsNoLongerOffered() = runBlocking {
        val registry = SourceRegistry().apply { register(FakeSource("Den")) }
        val repo = repository(registry, owned = null)
        assertEquals(SourceId("Den"), repo.findLocal(film)?.source)

        registry.unregister(SourceId("Den"))
        assertNull(repo.findLocal(film))
        assertEquals(emptyMap<String, MediaRef>(), repo.localMatches(listOf(film)))
    }

    @Test
    fun theCatalogueSayingNoWinsAfterTheServersChange() = runBlocking {
        val registry = SourceRegistry().apply { register(FakeSource("Den")) }
        val repo = repository(registry, owned = emptyMap())
        repo.findLocal(film)

        // Another profile, with its own servers.
        registry.unregister(SourceId("Den"))
        registry.register(FakeSource("Media box"))
        assertEquals(emptyMap<String, MediaRef>(), repo.localMatches(listOf(film)))
    }

    // The Services page asks with the check a title page uses, so its "On your server" ticks agree with the pages.

    @Test
    fun theServicesPageFindsWhatATitlePageFindsWhenTheCatalogueCannotSay() = runBlocking {
        // Light mode: the catalogue gives no answer, and a title page asks the servers.
        val repo = repository(SourceRegistry().apply { register(FakeSource("Den")) }, owned = null)
        val onPage = repo.findLocal(film)
        assertEquals(mapOf("MOVIE:7" to onPage), repo.localMatches(listOf(film)))
    }

    @Test
    fun theCatalogueCanRemoveAnEarlierMatchOnTheSameServer() = runBlocking {
        var copy: MediaRef? = MediaRef(SourceId("Den"), "film")
        val source = object : FakeSource("Den") {
            override suspend fun findLocal(identity: SyncIdentity) = copy
        }
        val repo = repository(SourceRegistry().apply { register(source) }, owned = emptyMap())
        assertEquals(copy, repo.findLocal(film, ExternalIds(imdb = "tt0000007")))
        copy = null
        assertEquals(emptyMap<String, MediaRef>(), repo.localMatches(listOf(film)))
        assertNull(repo.findLocal(film))
    }

    @Test
    fun aFailedLookupIsTriedAgain() = runBlocking {
        var calls = 0
        val source = object : FakeSource("Den") {
            override suspend fun findLocal(identity: SyncIdentity): MediaRef {
                if (++calls == 1) error("offline")
                return MediaRef(id, "film")
            }
        }
        val repo = repository(SourceRegistry().apply { register(source) }, owned = null)
        assertNull(repo.findLocal(film))
        assertEquals(MediaRef(source.id, "film"), repo.findLocal(film))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun onlyFailedRequestChecksAreRetriedAfterAMinute() = runTest {
        var checks = 0
        var refusals = 0
        val registry = SourceRegistry()
        registry.register(object : FakeSource("Den") {
            override suspend fun canRequest(): Boolean {
                if (++checks == 1) error("offline")
                return true
            }
        })
        registry.register(object : FakeSource("Box") {
            override suspend fun canRequest(): Boolean {
                refusals++
                return false
            }
        })
        val repo = repository(registry, null, backgroundScope)
        runCurrent()
        assertEquals(emptyList<RequestTarget>(), repo.requestTargets())
        advanceTimeBy(60_000)
        assertEquals(1, checks)
        runCurrent()
        assertEquals(listOf("server:Den"), repo.requestTargets().map { it.key })
        assertEquals(1, refusals)
    }

    // A timeout, so a press that never ends fails the test rather than hanging the build.
    @Test(timeout = 10_000)
    fun aSecondPressWaitsForTheFirstAndSharesItsOutcome() = runBlocking {
        var finish = CompletableDeferred<Unit>()
        var calls = 0
        val source = object : FakeSource("Den") {
            override suspend fun request(type: MediaType, tmdbId: Long, title: String, year: Int?) {
                if (++calls != 2) finish.await()
            }
        }
        val repo = repository(SourceRegistry().apply { register(source) }, null)
        suspend fun send(id: Long) = repo.request(film.type, id, film.title, film.year, RequestTarget.Server(source, "Den"))
        val first = async(start = CoroutineStart.UNDISPATCHED) { runCatching { send(7) } }
        val second = async(start = CoroutineStart.UNDISPATCHED) { runCatching { send(7) } }
        assertEquals(1, calls)
        // Another title isn't held up.
        send(8)
        assertEquals(2, calls)
        assertFalse(second.isCompleted)
        finish.complete(Unit)
        assertTrue(first.await().isSuccess)
        assertTrue(second.await().isSuccess)
        assertEquals(2, calls)

        // A first press that fails fails the second too, rather than the second saying it was sent.
        finish = CompletableDeferred()
        val failing = async(start = CoroutineStart.UNDISPATCHED) { runCatching { send(7) } }
        val again = async(start = CoroutineStart.UNDISPATCHED) { runCatching { send(7) } }
        finish.completeExceptionally(ProviderException("Full"))
        assertEquals("Full", failing.await().exceptionOrNull()?.message)
        assertEquals("Full", again.await().exceptionOrNull()?.message)
        assertEquals(3, calls)
    }

    @Test
    fun serviceCachesSeparateCountriesAndForeignCatalogues() {
        val service = StreamingService(8, "Netflix", null)
        val keys = listOf(
            DiscoverRepository.serviceCacheKey("AU", service),
            DiscoverRepository.serviceCacheKey("NZ", service),
            DiscoverRepository.serviceCacheKey("AU", service.copy(region = "GB")),
        )
        assertEquals(3, keys.distinct().size)
    }
}
