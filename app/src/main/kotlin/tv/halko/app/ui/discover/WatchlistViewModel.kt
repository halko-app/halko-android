// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.data.sync.SyncManager
import tv.halko.app.data.watchlist.WatchlistEntry
import tv.halko.app.data.watchlist.WatchlistParts
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.provider.runCatchingCancellable

/** The watchlist page: what a server has, what isn't out yet and what is out elsewhere. */
sealed interface WatchlistState {
    data object Loading : WatchlistState
    data object Empty : WatchlistState
    data class Ready(
        val ready: List<DiscoverTitle>,
        val comingSoon: List<DiscoverTitle>,
        val elsewhere: List<DiscoverTitle>,
        /** The server copy of each title in [ready], by [DiscoverTitle.key]. */
        val local: Map<String, MediaRef>,
    ) : WatchlistState
}

class WatchlistViewModel(
    private val repository: DiscoverRepository,
    private val sync: SyncManager,
) : ViewModel() {
    private val dates = tv.halko.app.data.watchlist.WatchlistDates(repository)

    private val _state = MutableStateFlow<WatchlistState>(WatchlistState.Loading)
    val state: StateFlow<WatchlistState> = _state.asStateFlow()

    private var loading: kotlinx.coroutines.Job? = null

    init {
        load()
        // A title added or taken off elsewhere (its page, opened from here, or a sync) is shown on coming back. Only
        // which titles are on the list counts: the details this page fills in don't start it again.
        viewModelScope.launch {
            sync.local.data
                .map { d -> d.entries.map { Triple(it.type, it.tmdb, it.imdb to it.tvdb) }.toSet() }
                .distinctUntilChanged()
                .drop(1)
                .collect { load() }
        }
    }

    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch { _state.value = build() }
    }

    /** Takes [title] off the active profile's watchlist (and the services'); the page follows the list's change. */
    suspend fun remove(title: DiscoverTitle) {
        val entry = sync.local.read(sync.local.profileId).entries.firstOrNull { it.type == title.type && it.tmdb == title.tmdbId } ?: return
        sync.removeFromWatchlist(
            tv.halko.app.provider.SyncIdentity(entry.type, ExternalIds(imdb = entry.imdb, tmdb = entry.tmdb, tvdb = entry.tvdb)),
        )
    }

    private suspend fun build(): WatchlistState {
        runCatchingCancellable { sync.syncWatchlist() }
        val profileId = sync.local.profileId
        val now = System.currentTimeMillis()
        val today = java.time.LocalDate.now().toString()
        dates.refresh(sync.local, profileId, now, today, LOOKUPS)
        // A title with nothing to show it by (no TMDB id or name) can't be drawn; Home's row still has it once a server does.
        val entries = sync.local.read(profileId).entries.filter { it.tmdb != null && it.title != null }
        if (entries.isEmpty()) return WatchlistState.Empty
        val titles = entries.associateWith { it.toTitle() }
        val local = HashMap<String, MediaRef>()
        coroutineScope {
            titles.entries.chunked(PARALLEL).forEach { chunk ->
                chunk.map { (e, t) ->
                    async { t.key() to runCatchingCancellable { repository.findLocal(t, ExternalIds(imdb = e.imdb, tvdb = e.tvdb)) }.getOrNull() }
                }.awaitAll().forEach { (key, ref) -> if (ref != null) local[key] = ref }
            }
        }
        val parts = WatchlistParts.of(entries, today) { local.containsKey(titles.getValue(it).key()) }
        return WatchlistState.Ready(
            ready = parts.ready.map(titles::getValue),
            comingSoon = parts.comingSoon.map(titles::getValue),
            elsewhere = parts.elsewhere.map(titles::getValue),
            local = local,
        )
    }

    companion object {
        /** TMDB lookups on one opening of the page; the rest wait for the next. */
        private const val LOOKUPS = 40
        private const val PARALLEL = 6

        private fun WatchlistEntry.toTitle() = DiscoverTitle(
            tmdbId = tmdb ?: 0,
            type = type,
            title = title.orEmpty(),
            year = year,
            overview = null,
            poster = poster,
            backdrop = null,
            rating = null,
            released = released,
        )
    }
}
