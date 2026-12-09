// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.detail

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.data.SourceRegistry
import tv.halko.app.provider.MediaSource

@OptIn(ExperimentalCoroutinesApi::class)
class DetailLoadTest {
    private val dispatcher = StandardTestDispatcher()
    private val den = SourceId("den")
    private fun ref(id: String) = MediaRef(den, id)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** A server whose answers take as long as the test says, and which reads its watched flag when asked. */
    private class Slow(private val type: MediaType) : MediaSource {
        override val id = SourceId("den")
        override val capabilities = emptySet<MediaSource.Capability>()
        var watched = false
        /** How long each item() call takes, in order; later calls take the last value. */
        val itemDelays = ArrayDeque<Long>()
        var upNextDelay = 0L
        var itemCalls = 0
        var tmdb: Long? = null
        val tree = mutableMapOf<String, List<MediaItem>>()
        override suspend fun libraries() = emptyList<tv.halko.app.core.model.Library>()
        override suspend fun browse(library: MediaRef, query: tv.halko.app.provider.BrowseQuery, cursor: String?) =
            tv.halko.app.core.model.Page<MediaItem>(emptyList())
        override suspend fun item(ref: MediaRef): MediaItem {
            itemCalls++
            val seen = watched
            delay(if (itemDelays.size > 1) itemDelays.removeFirst() else itemDelays.firstOrNull() ?: 0L)
            return MediaItem(ref, type, "Title", watchState = WatchState(watched = seen), externalIds = tv.halko.app.core.model.ExternalIds(tmdb = tmdb))
        }
        override suspend fun children(ref: MediaRef): List<MediaItem> = tree[ref.itemId].orEmpty()
        override suspend fun upNext(show: MediaRef): MediaItem? {
            delay(upNextDelay)
            return tree["s1"]?.firstOrNull()
        }
        override suspend fun setWatched(ref: MediaRef, watched: Boolean) {
            delay(10)
            this.watched = watched
        }
        override suspend fun startPlayback(ref: MediaRef, request: tv.halko.app.provider.PlaybackRequest): tv.halko.app.provider.PlaybackSession = error("unused")
    }

    private fun model(source: Slow, id: String) =
        DetailViewModel(SourceRegistry().apply { register(source) }, ref(id))

    private fun DetailViewModel.loaded() = state.value as DetailState.Loaded

    private fun TestScope.settle() = advanceUntilIdle()

    @Test
    fun `a newer load wins over an older, slower one`() = runTest(dispatcher) {
        val source = Slow(MediaType.MOVIE).apply { itemDelays += listOf(1_000L, 10L) }
        val vm = model(source, "film")
        vm.load()
        runCurrent()
        source.watched = true
        vm.load()
        settle()
        assertEquals(true, vm.loaded().item.watchState.watched)
    }

    @Test
    fun `marking as watched isn't undone by a load that began before it`() = runTest(dispatcher) {
        val source = Slow(MediaType.MOVIE)
        val vm = model(source, "film")
        vm.load()
        settle()
        assertEquals(false, vm.loaded().item.watchState.watched)
        // A reload (back from the player, say) asks first and answers slowly; the mark's own reload answers quickly.
        source.itemDelays += listOf(300L, 10L)
        vm.load()
        runCurrent()
        vm.toggleWatched()
        settle()
        assertEquals(true, vm.loaded().item.watchState.watched)
    }

    private fun showSource() = Slow(MediaType.SHOW).apply {
        tree["show"] = listOf(
            MediaItem(ref("s1"), MediaType.SEASON, "Season 1", seasonNumber = 1),
            MediaItem(ref("s2"), MediaType.SEASON, "Season 2", seasonNumber = 2),
        )
        tree["s1"] = listOf(MediaItem(ref("e1"), MediaType.EPISODE, "One", seasonNumber = 1, episodeNumber = 1))
        tree["s2"] = listOf(MediaItem(ref("e2"), MediaType.EPISODE, "Two", seasonNumber = 2, episodeNumber = 1))
        upNextDelay = 500
    }

    @Test
    fun `a season picked while the page first loads stays picked`() = runTest(dispatcher) {
        val source = showSource()
        val vm = model(source, "show")
        vm.load()
        advanceTimeBy(100)
        vm.selectSeason(ref("s2"))
        settle()
        assertEquals(ref("s2"), vm.loaded().selectedSeason)
        assertEquals(listOf(ref("e2")), vm.loaded().seasonEpisodes.map { it.ref })
    }

    @Test
    fun `a season picked during a reload stays picked`() = runTest(dispatcher) {
        val source = showSource()
        val vm = model(source, "show")
        vm.load()
        settle()
        assertEquals(ref("s1"), vm.loaded().selectedSeason)
        vm.load()
        advanceTimeBy(100)
        vm.selectSeason(ref("s2"))
        settle()
        assertEquals(ref("s2"), vm.loaded().selectedSeason)
        assertEquals(listOf(ref("e2")), vm.loaded().seasonEpisodes.map { it.ref })
    }

    @Test
    fun `a film's request places are asked for with the servers that have it`() = runTest(dispatcher) {
        val source = Slow(MediaType.MOVIE).apply { tmdb = 42L }
        var asked: Triple<MediaType, Long, Set<SourceId>>? = null
        val attic = tv.halko.app.data.discover.RequestTarget.Seerr(
            tv.halko.app.data.discover.SeerrServer("s1", "http://attic.local:5055"), "Attic", setOf(SourceId("attic")),
        )
        val place = tv.halko.app.data.discover.TargetState(attic, tv.halko.app.discover.RequestStatus.NONE)
        val vm = DetailViewModel(
            SourceRegistry().apply { register(source) }, ref("film"),
            requestPlacesLookup = { type, id, have -> asked = Triple(type, id, have); listOf(place) },
        )
        vm.load()
        settle()
        assertEquals(Triple(MediaType.MOVIE, 42L, setOf(den)), asked)
        assertEquals(listOf(place), vm.loaded().requestPlaces)
    }

    @Test
    fun `a title with no TMDB id asks nowhere`() = runTest(dispatcher) {
        var calls = 0
        var scoreCalls = 0
        val vm = DetailViewModel(
            SourceRegistry().apply { register(Slow(MediaType.MOVIE)) }, ref("film"),
            requestPlacesLookup = { _, _, _ -> calls++; emptyList() },
        )
        vm.load()
        settle()
        assertEquals(0, calls)
        assertEquals(emptyList<Any>(), vm.loaded().requestPlaces)
    }

    @Test
    fun `a failed request lookup keeps the last answer, and a slow one holds nothing else back`() = runTest(dispatcher) {
        val source = Slow(MediaType.MOVIE).apply { tmdb = 42L }
        val attic = tv.halko.app.data.discover.RequestTarget.Seerr(
            tv.halko.app.data.discover.SeerrServer("s1", "http://attic.local:5055"), "Attic", setOf(SourceId("attic")),
        )
        val place = tv.halko.app.data.discover.TargetState(attic, tv.halko.app.discover.RequestStatus.NONE)
        var calls = 0
        var scoreCalls = 0
        val vm = DetailViewModel(
            SourceRegistry().apply { register(source) }, ref("film"),
            requestPlacesLookup = { _, _, _ ->
                calls++
                if (calls == 1) listOf(place) else { delay(60_000); error("Seerr is down") }
            },
            extraRatings = { scoreCalls++; emptyList() },
        )
        vm.load()
        settle()
        assertEquals(listOf(place), vm.loaded().requestPlaces)
        vm.load()
        advanceTimeBy(1_000)
        // The second load asked for the scores while the lookup still waits.
        assertEquals(2, scoreCalls)
        settle()
        assertEquals(listOf(place), vm.loaded().requestPlaces)
    }
}
