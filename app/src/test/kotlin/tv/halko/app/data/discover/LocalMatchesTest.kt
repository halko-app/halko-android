// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.discover

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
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
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.SyncIdentity

class LocalMatchesTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())

    @After fun tearDown() = scope.cancel()

    private class FakeSource(name: String) : MediaSource {
        override val id = SourceId(name)
        override val capabilities = setOf(MediaSource.Capability.WATCH_SYNC)
        override suspend fun findLocal(identity: SyncIdentity) = MediaRef(id, "film")
        override suspend fun libraries(): List<Library> = emptyList()
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    private val film = DiscoverTitle(7, MediaType.MOVIE, "A film", 2024, null, null, null, null)

    private fun repository(registry: SourceRegistry, owned: Map<Long, MediaRef>?) = DiscoverRepository(
        PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("discover.preferences_pb") },
        OkHttpClient(),
        registry,
        scope,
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
    fun theServicesPageKeepsWhatATitlePageFoundByAnotherId() = runBlocking {
        // The catalogue has no TMDB id for the server's copy; the title page found it by its IMDb id.
        val repo = repository(SourceRegistry().apply { register(FakeSource("Den")) }, owned = emptyMap())
        val onPage = repo.findLocal(film, ExternalIds(imdb = "tt0000007"))
        assertEquals(mapOf("MOVIE:7" to onPage), repo.localMatches(listOf(film)))
    }
}
