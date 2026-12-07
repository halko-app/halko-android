// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.sync.SyncManager
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.SourceConfig

class ShuffleTest {
    /** A server that doesn't answer, or (with [episodes]) one that does. */
    private class Asleep(private val episodes: List<MediaItem>? = null) : MediaSource {
        override val id = SourceId("den")
        override val capabilities = emptySet<MediaSource.Capability>()
        override suspend fun libraries(): List<tv.halko.app.core.model.Library> = error("unused")
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> = error("unused")
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = episodes ?: throw java.io.IOException("timeout")
        override suspend fun groupItems(group: MediaGroup): List<MediaItem> = episodes ?: throw java.io.IOException("timeout")
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    private object NoSettings : DataStore<Preferences> {
        override val data = flowOf(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = emptyPreferences()
    }

    private fun actions(source: MediaSource): MediaActions {
        val registry = SourceRegistry().apply { register(source) }
        val sync = SyncManager(NoSettings, MutableStateFlow("p"), registry, MutableStateFlow(emptyList<SourceConfig>()), OkHttpClient(), TestScope())
        return MediaActions(registry, sync)
    }

    private val season = MediaItem(MediaRef(SourceId("den"), "s1"), MediaType.SEASON, "Season 1")
    private val collection = MediaGroup(MediaRef(SourceId("den"), "c1"), MediaGroup.Kind.COLLECTION, "Space")

    @Test
    fun `a server that doesn't answer gives nothing to play, without a throw`() = runTest {
        val actions = actions(Asleep())

        assertNull(actions.shuffle(season))
        assertNull(actions.shuffle(season.copy(type = MediaType.SHOW)))
        assertNull(actions.shuffle(collection))
    }

    @Test
    fun `a server that answers gives the first to play`() = runTest {
        val episode = MediaItem(MediaRef(SourceId("den"), "e1"), MediaType.EPISODE, "Pilot")

        assertEquals(episode.ref, actions(Asleep(listOf(episode))).shuffle(season))
    }
}
