// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.PersonDetail
import tv.halko.app.provider.ProviderException

sealed interface PersonState {
    data object Loading : PersonState
    /** Discover (TMDB) isn't set up, so there's nowhere to look the person up. */
    data class NeedsTmdb(val name: String) : PersonState
    data class Failed(val message: String) : PersonState
    /** [local] maps a credit's [key] to the user's own copy. */
    data class Ready(
        val person: PersonDetail,
        val local: Map<String, MediaRef> = emptyMap(),
        val sort: CreditSort = CreditSort.POPULAR,
        /** Box office by film id, as far as it has been read. */
        val money: Map<Long, tv.halko.app.discover.BoxOffice> = emptyMap(),
        /** A money sort is reading films' figures. */
        val moneyLoading: Boolean = false,
        val today: String = java.time.LocalDate.now().toString(),
    ) : PersonState {
        /** Work not out yet, soonest first. */
        val upcoming: List<DiscoverTitle> get() = PersonCredits.upcoming(person.credits, today)
        private val sorted: List<DiscoverTitle> get() = PersonCredits.sorted(person.credits, sort, money, today)
        /** Titles on your server first, then everything else, each in the chosen order. */
        val onServer: List<DiscoverTitle> get() = sorted.filter { it.key() in local }
        val elsewhere: List<DiscoverTitle> get() = sorted.filterNot { it.key() in local }
    }
}

/** A cast member's page: their films and shows, with the ones on your servers first. */
class PersonViewModel(private val repository: DiscoverRepository, private val name: String, private val tmdbId: Long?) : ViewModel() {
    private val _state = MutableStateFlow<PersonState>(PersonState.Loading)
    val state: StateFlow<PersonState> = _state.asStateFlow()
    private var job: kotlinx.coroutines.Job? = null

    init { load() }

    fun load() {
        job?.cancel()
        _state.value = PersonState.Loading
        job = viewModelScope.launch {
            val person = try {
                repository.person(name, tmdbId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                _state.value = PersonState.Failed(e.message ?: "Couldn't load $name.")
                return@launch
            } catch (e: Exception) {
                _state.value = PersonState.Failed("Couldn't load $name. Check your connection.")
                return@launch
            }
            if (person == null) {
                _state.value = PersonState.NeedsTmdb(name)
                return@launch
            }
            _state.value = PersonState.Ready(person)
            // Check the servers in batches so the best-known titles get their ticks first.
            person.credits.chunked(LOCAL_BATCH).forEach { batch ->
                val matches = repository.localMatches(batch)
                if (matches.isNotEmpty()) _state.update { s -> if (s is PersonState.Ready) s.copy(local = s.local + matches) else s }
            }
        }
    }

    private var moneyJob: kotlinx.coroutines.Job? = null

    /** Orders the credits; a money sort reads the films' figures first, a few at a time, redrawing as they come. */
    fun sortBy(sort: CreditSort) {
        val ready = _state.value as? PersonState.Ready ?: return
        _state.value = ready.copy(sort = sort)
        if (!sort.needsMoney) return
        val wanted = PersonCredits.moneyLookups(ready.person.credits, ready.today).filterNot { it in ready.money }
        if (wanted.isEmpty() || moneyJob?.isActive == true) return
        _state.update { s -> if (s is PersonState.Ready) s.copy(moneyLoading = true) else s }
        moneyJob = viewModelScope.launch {
            val gate = kotlinx.coroutines.sync.Semaphore(MONEY_PARALLEL)
            kotlinx.coroutines.coroutineScope {
                wanted.forEach { id ->
                    launch {
                        gate.acquire()
                        try {
                            val figures = repository.boxOffice(id) ?: return@launch
                            _state.update { s -> if (s is PersonState.Ready) s.copy(money = s.money + (id to figures)) else s }
                        } finally {
                            gate.release()
                        }
                    }
                }
            }
            _state.update { s -> if (s is PersonState.Ready) s.copy(moneyLoading = false) else s }
        }
    }

    private companion object {
        const val LOCAL_BATCH = 20
        const val MONEY_PARALLEL = 6
    }
}
