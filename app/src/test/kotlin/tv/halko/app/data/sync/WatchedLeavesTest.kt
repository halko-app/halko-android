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
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.SourceRegistry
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
        sync.markedWatched(dune, watchedDune)
        assertFalse(sync.local.read("default").contains(dune.type, dune.ids))
        assertTrue(sync.local.read("kids").contains(dune.type, dune.ids))
    }

    @Test
    fun `with the setting off the title stays`() = run { sync ->
        profile.value = "default"
        sync.addToWatchlist(dune, title = "Dune")
        sync.local.changeOptions("default") { it.copy(leaveWhenWatched = false) }
        sync.markedWatched(dune, watchedDune)
        assertTrue(sync.local.read("default").contains(dune.type, dune.ids))
    }
}
