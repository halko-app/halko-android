// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.SourceRegistry
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.SyncIdentity
import java.io.File

/** Marking a title watched takes it off the active profile's own watchlist only, and only when that profile wants it. */
class WatchedLeavesTest {
    @get:Rule val folder = TemporaryFolder()

    private val profile = MutableStateFlow("default")
    private val dune = SyncIdentity(MediaType.MOVIE, ExternalIds(tmdb = 438631))
    private val watchedDune = MediaItem(
        ref = MediaRef(SourceId("den"), "1"),
        type = MediaType.MOVIE,
        title = "Dune",
        externalIds = ExternalIds(tmdb = 438631),
        watchState = WatchState(watched = true),
    )

    private fun run(test: suspend (SyncManager) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "leave.preferences_pb") }
            test(SyncManager(store, profile, SourceRegistry(), MutableStateFlow<List<SourceConfig>>(emptyList()), OkHttpClient(), scope))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `marking watched takes the title off this profile's list, not another's`() = run { sync ->
        profile.value = "kids"
        sync.addToWatchlist(dune, title = "Dune")
        profile.value = "default"
        sync.addToWatchlist(dune, title = "Dune")
        sync.markedWatched(dune, watchedDune, profileId = "default")
        assertFalse(sync.local.read("default").contains(dune.type, dune.ids))
        assertTrue(sync.local.read("kids").contains(dune.type, dune.ids))
    }

    @Test
    fun `a title marked by one profile leaves that profile's list even after a switch`() = run { sync ->
        profile.value = "kids"
        sync.addToWatchlist(dune, title = "Dune")
        profile.value = "default"
        sync.addToWatchlist(dune, title = "Dune")
        // Marked as the first profile; the viewer switched while the servers answered.
        profile.value = "kids"
        sync.markedWatched(dune, watchedDune, profileId = "default")
        assertFalse(sync.local.read("default").contains(dune.type, dune.ids))
        assertTrue(sync.local.read("kids").contains(dune.type, dune.ids))
    }

    @Test
    fun `with the setting off the title stays`() = run { sync ->
        profile.value = "default"
        sync.addToWatchlist(dune, title = "Dune")
        sync.local.changeOptions("default") { it.copy(leaveWhenWatched = false) }
        sync.markedWatched(dune, watchedDune, profileId = "default")
        assertTrue(sync.local.read("default").contains(dune.type, dune.ids))
    }

    /** A server that has Dune watched; [onFind] runs while it looks the title up. */
    private class Server(private val onFind: () -> Unit) : MediaSource {
        override val id = SourceId("den")
        override val capabilities = setOf(MediaSource.Capability.WATCH_SYNC)
        override suspend fun libraries(): List<Library> = emptyList()
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?) = Page<MediaItem>(emptyList())
        override suspend fun children(ref: MediaRef): List<MediaItem> = emptyList()
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
        override suspend fun findLocal(identity: SyncIdentity): MediaRef? {
            onFind()
            return MediaRef(id, "1")
        }
        override suspend fun item(ref: MediaRef) = MediaItem(
            ref, MediaType.MOVIE, "Dune", externalIds = ExternalIds(tmdb = 438631),
            watchState = WatchState(watched = true, lastWatchedAtEpochMs = System.currentTimeMillis() + 60_000),
        )
    }

    @Test
    fun `a server's watched title leaves the list once it is watched after it was added`() = run { sync ->
        profile.value = "default"
        sync.addToWatchlist(dune, title = "Dune")
        sync.watchlistItems(listOf(Server {}))
        assertFalse(sync.local.read("default").contains(dune.type, dune.ids))
    }

    @Test
    fun `a profile switch while the servers answer leaves both lists alone`() = run { sync ->
        profile.value = "kids"
        sync.addToWatchlist(dune, title = "Dune")
        profile.value = "default"
        sync.addToWatchlist(dune, title = "Dune")
        sync.watchlistItems(listOf(Server { profile.value = "kids" }))
        assertTrue(sync.local.read("default").contains(dune.type, dune.ids))
        assertTrue(sync.local.read("kids").contains(dune.type, dune.ids))
    }
}
