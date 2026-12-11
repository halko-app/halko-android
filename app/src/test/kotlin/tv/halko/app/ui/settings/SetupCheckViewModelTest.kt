// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.ServerReach
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.data.setup.DeviceFacts
import tv.halko.app.player.AudioPassthrough
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.SourceConfig

@OptIn(ExperimentalCoroutinesApi::class)
class SetupCheckViewModelTest {
    private var asked = 0
    private var starting = CompletableDeferred(Unit)
    private val answers = ArrayDeque<CompletableDeferred<List<Library>>>()

    private val source = object : MediaSource {
        override val id = SourceId("den")
        override val capabilities = emptySet<MediaSource.Capability>()
        override suspend fun libraries(): List<Library> {
            asked++
            return CompletableDeferred<List<Library>>().also(answers::add).await()
        }
        override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> = error("unused")
        override suspend fun item(ref: MediaRef): MediaItem = error("unused")
        override suspend fun children(ref: MediaRef): List<MediaItem> = error("unused")
        override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession = error("unused")
    }

    private fun config(id: String, kind: String) = SourceConfig(SourceId(id), kind, id, emptyMap())
    private val servers = MutableStateFlow(listOf(config("den", "jellyfin")))
    private val refreshed = mutableListOf<SourceId>()

    private fun model() = SetupCheckViewModel(
        servers = servers,
        source = { id -> starting.await().let { source }.takeIf { it.id == id } },
        reach = ServerReach(),
        playlists = MutableStateFlow(listOf(config("tv", "m3u"))),
        playlistStatus = MutableStateFlow(mapOf(SourceId("tv") to PlaylistStatus(error = "No answer"))),
        refreshPlaylist = { refreshed += it },
        device = { DeviceFacts(null, null, setOf("h264"), emptySet(), emptySet(), AudioPassthrough.AUTO) },
        now = { 0 },
    )

    private fun SetupCheckViewModel.row(key: String) = rows.value.first { it.key == key }

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun reset() = Dispatchers.resetMain()

    @Test
    fun `opening the page asks the servers, and lists playlists and this device`() {
        val model = model()
        assertEquals("Checking…", model.row("den").value)
        assertEquals("Checking…", model.row("again").value)
        answers[0].complete(emptyList())
        assertEquals("Working", model.row("den").value)
        assertEquals("1 thing needs a look", model.row("again").value)
        assertEquals(listOf("", "Media servers", "Playlists", "This device"), model.rows.value.map { it.section.orEmpty() }.distinct())
        model.row("tv").onClick()
        assertEquals(listOf(SourceId("tv")), refreshed)
    }

    @Test
    fun `asking again drops the answer still on its way`() {
        val model = model()
        model.row("again").onClick()
        assertEquals(2, asked)
        answers[0].complete(emptyList())
        assertEquals("Checking…", model.row("den").value)
        answers[1].complete(emptyList())
        assertEquals("Working", model.row("den").value)
        model.row("den").onClick()
        assertEquals(3, asked)
    }

    @Test
    fun `a server added while the page is open is asked too, and only it`() {
        val model = model()
        servers.value += config("loft", "plex")
        assertEquals(1, asked)
        assertEquals("Needs a look", model.row("loft").value)
    }

    @Test
    fun `a server still starting is waited for, not failed`() {
        starting = CompletableDeferred()
        val model = model()
        assertEquals("Checking…", model.row("den").value)
        starting.complete(Unit)
        answers[0].complete(emptyList())
        assertEquals("Working", model.row("den").value)
    }

    @Test
    fun `rows are there from the first moment, for the remote to land on`() {
        Dispatchers.setMain(StandardTestDispatcher())
        assertEquals("again", model().rows.value.first().key)
    }
}
