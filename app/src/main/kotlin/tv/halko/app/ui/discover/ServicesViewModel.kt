// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import tv.halko.app.data.inOrder
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.data.discover.ServicesFilter
import tv.halko.app.data.discover.ServicesKind
import tv.halko.app.data.discover.ServicesSort
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.StreamingService
import tv.halko.app.provider.runCatchingCancellable

/** The Services page as a whole: the viewer's services and the rest. Each row's titles are in [ServicesViewModel.rows]. */
sealed interface ServicesState {
    data object NotConfigured : ServicesState
    data object Loading : ServicesState
    data class Failed(val message: String) : ServicesState
    data class Ready(val mine: List<StreamingService>, val more: List<StreamingService>) : ServicesState
}

/** One service's row: still loading, its titles (possibly none), or TMDB couldn't be reached. */
sealed interface ServiceRowState {
    data object Loading : ServiceRowState
    data class Ready(val titles: List<DiscoverTitle>) : ServiceRowState
    data object Failed : ServiceRowState
}

/**
 * The Services page: one row per chosen service, each loaded when it first comes on screen ([load]), a few at a time,
 * and the filter every row shares.
 */
class ServicesViewModel(private val repository: DiscoverRepository) : ViewModel() {
    private val _state = MutableStateFlow<ServicesState>(ServicesState.Loading)
    val state: StateFlow<ServicesState> = _state.asStateFlow()

    val filter: StateFlow<ServicesFilter> = repository.servicesFilter

    private val _rows = MutableStateFlow<Map<String, ServiceRowState>>(emptyMap())
    /** Row contents by [rowKey]: a service under one filter. */
    val rows: StateFlow<Map<String, ServiceRowState>> = _rows.asStateFlow()

    private val _owned = MutableStateFlow<Set<String>>(emptySet())
    /** Titles a server has, by [key], as a title page would say. */
    val owned: StateFlow<Set<String>> = _owned.asStateFlow()

    private val gate = Semaphore(PARALLEL_ROWS)
    private val jobs = HashMap<String, Job>()

    init {
        viewModelScope.launch {
            // The key, the country and the chosen services: any change redraws the page (rows already loaded stay).
            combine(
                repository.settings.map { it.tmdbKey to it.region }.distinctUntilChanged(),
                repository.savedServices,
                repository.serviceUses,
            ) { setup, _, _ -> setup }.collectLatest { (key, _) -> loadPage(key) }
        }
        viewModelScope.launch {
            // Another country lists other titles: every row starts again.
            repository.settings.map { it.region }.distinctUntilChanged().drop(1).collect {
                jobs.values.forEach { it.cancel() }
                jobs.clear()
                _rows.value = emptyMap()
            }
        }
    }

    /** Asks again after a failure. */
    fun reload() {
        viewModelScope.launch { loadPage(repository.settings.value.tmdbKey) }
    }

    private suspend fun loadPage(key: String?) {
        if (key.isNullOrBlank()) {
            _state.value = ServicesState.NotConfigured
            return
        }
        if (_state.value !is ServicesState.Ready) _state.value = ServicesState.Loading
        _state.value = try {
            val split = splitServices(repository.serviceChoices(), repository.serviceUses.value::inRows)
            ServicesState.Ready(split.mine, split.more)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ServicesState.Failed(discoverFailureMessage(e, "your services"))
        }
    }

    /**
     * Moves [service]'s row [delta] places on the page, among the services with a row (see [withRowMoved]). Saved at
     * once; the page redraws in the new order when the saved choice comes back.
     */
    fun moveService(service: StreamingService, delta: Int) {
        if (delta == 0) return
        viewModelScope.launch {
            runCatching {
                val choices = repository.serviceChoices()
                repository.saveServiceChoices(withRowMoved(choices, service.id, delta, repository.serviceUses.value::inRows))
            }
        }
    }

    // One at a time, so the last order asked for is the one kept.
    private val ordering = Mutex()

    /** Puts [services]' rows in that order on the page, as [moveService] moves one. */
    fun orderServices(services: List<StreamingService>): Job = viewModelScope.launch {
        ordering.withLock {
            runCatchingCancellable {
                val order = services.map { it.id.toString() }
                repository.saveServiceChoices(repository.serviceChoices().inOrder(order) { it.service.id.toString() })
            }
        }
    }

    /** Fills [service]'s row for the current filter, unless it's loaded or loading. Called as the row comes on screen. */
    fun load(service: StreamingService) {
        val f = filter.value
        val key = rowKey(service, f)
        (_rows.value[key] as? ServiceRowState.Ready)?.let { loaded ->
            // Coming back to the page: a title page opened meanwhile may have found one of these on a server.
            viewModelScope.launch { matchOwned(loaded.titles) }
            return
        }
        if (jobs[key]?.isActive == true) return
        jobs[key] = viewModelScope.launch {
            gate.withPermit {
                val row = try {
                    ServiceRowState.Ready(repository.serviceRow(service, f))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ServiceRowState.Failed
                }
                _rows.update { it + (key to row) }
                if (row is ServiceRowState.Ready) matchOwned(row.titles)
            }
        }
    }

    /**
     * Marks which of [titles] a server has, with the check a title page uses ([DiscoverRepository.localMatches]): the
     * catalogue first, then what title pages have found, and the servers only when the catalogue can't say.
     */
    private suspend fun matchOwned(titles: List<DiscoverTitle>) {
        val unknown = titles.filter { it.key() !in _owned.value }
        if (unknown.isEmpty()) return
        val matches = repository.localMatches(unknown)
        if (matches.isNotEmpty()) _owned.update { it + matches.keys }
    }

    fun setSort(sort: ServicesSort) = save(filter.value.copy(sort = sort))

    fun setKind(kind: ServicesKind) = save(filter.value.copy(kind = kind))

    fun toggleHideOwned() = save(filter.value.copy(hideOwned = !filter.value.hideOwned))

    private fun save(next: ServicesFilter) {
        viewModelScope.launch { repository.saveServicesFilter(next) }
    }

    companion object {
        /** Rows asked of TMDB at once, so the first rows on screen come first. */
        const val PARALLEL_ROWS = 4

        fun rowKey(service: StreamingService, filter: ServicesFilter) = "${service.id}:${filter.fetchKey}"
    }
}
