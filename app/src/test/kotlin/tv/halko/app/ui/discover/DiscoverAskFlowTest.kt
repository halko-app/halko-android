// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.RequestState
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.data.sync.SyncManager
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.detail.ServerCopy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Request pressed on a library title page opens the Discover page with the place it named. The page must wait until it
 * knows where the title can be requested, then request only there, and never in some other place.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DiscoverAskFlowTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() {
        Dispatchers.resetMain()
        scope.cancel()
    }

    /** TMDB's answer is held until the test lets it go, so the request is asked for while the page is still loading. */
    private val tmdbGate = CountDownLatch(1)
    @Volatile private var tmdbCode = 200

    private val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val tmdb = chain.request().url.host == "api.themoviedb.org"
        if (tmdb) tmdbGate.await(5, TimeUnit.SECONDS)
        val (code, body) = if (tmdb) tmdbCode to """{"id":603,"title":"Example film"}""" else 404 to "{}"
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body(body.toResponseBody()).build()
    }).build()

    /** A server: [has] says it holds the film; [takes] says it takes requests, and in what state the film is there. */
    private class Server(name: String, private val has: Boolean, private val takes: RequestState?) : MediaSource {
        override val id = SourceId(name)
        override val capabilities = setOf(MediaSource.Capability.WATCH_SYNC)
        val requested = CopyOnWriteArrayList<Long>()
        override suspend fun libraries() = emptyList<tv.halko.app.core.model.Library>()
        override suspend fun browse(library: MediaRef, query: tv.halko.app.provider.BrowseQuery, cursor: String?) =
            tv.halko.app.core.model.Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: tv.halko.app.provider.PlaybackRequest): tv.halko.app.provider.PlaybackSession = error("unused")
        override suspend fun findLocal(identity: tv.halko.app.provider.SyncIdentity): MediaRef? = if (has) MediaRef(id, "m1") else null
        override suspend fun canRequest() = takes != null
        override suspend fun requestState(type: MediaType, tmdbId: Long) = takes
        override suspend fun request(type: MediaType, tmdbId: Long, title: String, year: Int?) { requested += tmdbId }
    }

    private val den = Server("den", has = true, takes = null)

    private fun model(vararg others: Server): DiscoverDetailViewModel {
        val store = PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("discover.preferences_pb").also { it.delete() } }
        runBlocking { store.edit { it[androidx.datastore.preferences.core.stringPreferencesKey("discover_tmdb_key")] = "key" } }
        val registry = SourceRegistry().apply { register(den); others.forEach { register(it) } }
        val configs = (listOf(den) + others).map { SourceConfig(it.id, "silo", it.id.value.replaceFirstChar(Char::uppercase), emptyMap()) }
        val repository = DiscoverRepository(store, client, registry, scope, profileServers = { configs })
        runBlocking {
            repository.settings.first { it.tmdbKey != null }
            // The servers that take requests are found in the background: wait for them, as the app has by the time a page opens.
            val taking = others.count { it.canRequestNow() }
            waitFor("request servers") { runBlocking { repository.requestTargets().size } == taking }
        }
        val sync = SyncManager(store, MutableStateFlow("default"), registry, MutableStateFlow(configs), client, scope)
        return DiscoverDetailViewModel(repository, sync, MediaType.MOVIE, 603, serversOf = { listOf(ServerCopy(MediaRef(den.id, "m1"), "Den", current = true)) })
    }

    private fun Server.canRequestNow() = runBlocking { canRequest() }

    private fun waitFor(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!done()) {
            check(System.currentTimeMillis() < end) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun DiscoverDetailViewModel.placesKnown() =
        (state.value as? DiscoverDetailState.Ready)?.requests?.isNotEmpty() == true

    @Test
    fun `a request asked for while loading goes to the place it named once the places are known`() {
        val lounge = Server("lounge", has = false, takes = RequestState.NONE)
        val attic = Server("attic", has = false, takes = RequestState.NONE)
        val vm = model(lounge, attic)
        vm.askWhenLoaded("server:lounge")
        assertTrue("nothing goes before the page has loaded", lounge.requested.isEmpty() && attic.requested.isEmpty())
        tmdbGate.countDown()
        waitFor("the request on Lounge") { lounge.requested.isNotEmpty() }
        assertEquals(listOf(603L), lounge.requested.toList())
        assertTrue("never in another place", attic.requested.isEmpty())
        assertNull(vm.choosing.value)
    }

    @Test
    fun `a named place that has it requested already opens the choice and requests nothing`() {
        val lounge = Server("lounge", has = false, takes = RequestState.PENDING)
        val attic = Server("attic", has = false, takes = RequestState.NONE)
        val vm = model(lounge, attic)
        vm.askWhenLoaded("server:lounge")
        tmdbGate.countDown()
        waitFor("the choice") { vm.choosing.value != null }
        Thread.sleep(100)
        assertTrue(lounge.requested.isEmpty() && attic.requested.isEmpty())
        assertEquals(setOf("server:lounge", "server:attic"), vm.choosing.value!!.map { it.target.key }.toSet())
    }

    @Test
    fun `a page that fails to load drops the waiting request, and Try again requests nothing`() {
        val lounge = Server("lounge", has = false, takes = RequestState.NONE)
        val vm = model(lounge)
        tmdbCode = 500
        vm.askWhenLoaded("server:lounge")
        tmdbGate.countDown()
        waitFor("the failure") { vm.state.value is DiscoverDetailState.Failed }
        tmdbCode = 200
        vm.load()
        waitFor("the places") { vm.placesKnown() }
        Thread.sleep(100)
        assertTrue(lounge.requested.isEmpty())
        assertNull(vm.choosing.value)
    }
}
