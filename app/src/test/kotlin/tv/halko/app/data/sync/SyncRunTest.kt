// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.LocalPlay
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SyncIdentity
import java.io.File
import java.io.IOException

/** A whole sync run against fake servers and a fake MDBList and Trakt, with no network. */
class SyncRunTest {
    @get:Rule val folder = TemporaryFolder()

    private class FakeSource(name: String, private val plays: suspend () -> List<LocalPlay>) : MediaSource {
        var read = false
        override val id = SourceId(name)
        override val capabilities = setOf(MediaSource.Capability.WATCH_SYNC)
        override suspend fun libraries(): List<Library> = emptyList()
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
        override suspend fun watchedSince(sinceEpochMs: Long): List<LocalPlay> = plays().also { read = true }
    }

    private fun play(source: String, imdb: String) =
        LocalPlay(MediaRef(SourceId(source), imdb), SyncIdentity(MediaType.MOVIE, ExternalIds(imdb = imdb)), System.currentTimeMillis())

    private fun config(source: MediaSource) = SourceConfig(source.id, "jellyfin", source.id.value, emptyMap())

    /** What MDBList's watchlist answers, when a test sets it. */
    @Volatile private var watchlistReply: (() -> String)? = null

    /** Requests the services received, as "host method path". */
    private val sent = ArrayList<String>()

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        synchronized(sent) { sent += "${request.url.host} ${request.method} ${request.url.encodedPath}" }
        val watchlist = request.method == "GET" && request.url.encodedPath.endsWith("watchlist/items")
        val body = watchlistReply?.takeIf { watchlist }?.invoke()
            ?: if (request.url.host.contains("mdblist")) """{"movies":[],"episodes":[]}""" else "[]"
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private val profile = MutableStateFlow("default")
    private val registry = SourceRegistry()
    private val configs = MutableStateFlow<List<SourceConfig>>(emptyList())

    private fun run(setUp: suspend (MutablePreferences) -> Unit = {}, test: suspend (SyncManager, androidx.datastore.core.DataStore<Preferences>) -> Unit) =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + Job())
            try {
                val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "sync.preferences_pb") }
                store.edit { p ->
                    p[stringPreferencesKey("mdblist_api_key")] = "test-key"
                    setUp(p)
                }
                test(SyncManager(store, profile, registry, configs, client, scope), store)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun aServerThatCannotBeReadFailsTheSyncSoItsPlaysAreReadAgainNextTime() = run { sync, store ->
        val down = FakeSource("down") { throw IOException("Server returned HTTP 503") }
        val up = FakeSource("up") { listOf(play("up", "tt1")) }
        listOf(down, up).forEach(registry::register)
        configs.value = listOf(config(down), config(up))

        sync.sync()

        val p = store.data.first()
        assertNull("the sync time moved past plays that were never sent", p[longPreferencesKey("sync_last")])
        assertTrue(p[stringPreferencesKey("sync_last_result")].orEmpty().startsWith("Failed"))
        assertFalse(sent.any { it.contains("POST") })
    }

    @Test
    fun aProfileSwitchDuringASyncDoesNotCarryTheNewProfilesServersIntoIt() = run(setUp = { p ->
        // Trakt is signed in too, so a second service runs after MDBList.
        p[stringPreferencesKey("trakt_client_id")] = "client"
        p[stringPreferencesKey("trakt_tokens")] = """{"access":"token"}"""
    }) { sync, _ ->
        val theirs = FakeSource("theirs") { listOf(play("theirs", "tt2")) }
        lateinit var mine: FakeSource
        mine = FakeSource("mine") {
            // The viewer switches profile while the first service is syncing: the registry now holds the other
            // profile's servers.
            profile.value = "other"
            registry.unregister(mine.id)
            registry.register(theirs)
            configs.value = listOf(config(theirs))
            listOf(play("mine", "tt1"))
        }
        registry.register(mine)
        configs.value = listOf(config(mine))

        sync.sync()

        assertFalse("the other profile's plays were read into this profile's sync", theirs.read)
        assertEquals(emptyList<String>(), sent.filter { it.contains("trakt") })
    }

    @Test
    fun forgettingAProfileDeletesOnlyItsOwnSignInsAndSettings() = run(setUp = { p ->
        p[stringPreferencesKey("trakt_client_id")] = "client"
        p[stringPreferencesKey("trakt_tokens")] = """{"access":"mine"}"""
        p[stringPreferencesKey("mdblist_api_key@gone")] = "their-key"
        p[stringPreferencesKey("sync_policy@gone")] = "TWO_WAY"
        p[stringPreferencesKey("trakt_tokens@gone")] = """{"access":"theirs"}"""
        p[stringPreferencesKey("simkl_account@gone")] = "Den"
        p[longPreferencesKey("sync_last_trakt@gone")] = 5L
    }) { sync, store ->
        sync.forget("gone")

        val p = store.data.first()
        val left = p.asMap().keys.map { it.name }.toSet()
        assertEquals(setOf("mdblist_api_key", "trakt_client_id", "trakt_tokens"), left)
    }

    @Test
    fun aProfileSwitchWhileAWatchlistIsReadKeepsItInTheProfileItWasReadFor() = run { sync, store ->
        watchlistReply = {
            // The viewer switches profile while MDBList answers.
            profile.value = "other"
            """{"movies":[{"ids":{"tmdb":101}}],"shows":[]}"""
        }

        sync.syncWatchlist(force = true)

        val p = store.data.first()
        val mine = tv.halko.app.data.watchlist.Watchlist.decode(p[stringPreferencesKey("watchlist")])
        val theirs = tv.halko.app.data.watchlist.Watchlist.decode(p[stringPreferencesKey("watchlist@other")])
        assertEquals(listOf(101L), mine.entries.map { it.tmdb })
        assertTrue("the other profile's list took this profile's titles", theirs.entries.isEmpty())
    }

    @Test
    fun eachProfileJoinsItsOwnWatchlistsOnItsOwnClock() = run { sync, store ->
        sync.syncWatchlist()
        profile.value = "other"
        store.edit { it[stringPreferencesKey("mdblist_api_key@other")] = "other-key" }
        watchlistReply = { """{"movies":[{"ids":{"tmdb":202}}],"shows":[]}""" }

        sync.syncWatchlist()

        val theirs = tv.halko.app.data.watchlist.Watchlist.decode(store.data.first()[stringPreferencesKey("watchlist@other")])
        assertEquals("the first profile's sync held back the second's", listOf(202L), theirs.entries.map { it.tmdb })
    }
}
