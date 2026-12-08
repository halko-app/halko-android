// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.Programme
import tv.halko.app.data.HomeAggregator
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.attempt
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.data.iptv.IptvManager
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.provider.MediaSource

data class SearchResults(
    val query: String = "",
    val searching: Boolean = false,
    val library: List<MediaItem> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val programmes: List<Pair<Channel, Programme>> = emptyList(),
    val discover: List<DiscoverTitle> = emptyList(),
    /** Changes when a query is handed over (voice), so the search box takes it. */
    val presetId: Long = 0,
) {
    val isEmpty: Boolean get() = library.isEmpty() && channels.isEmpty() && programmes.isEmpty() && discover.isEmpty()
}

/** A guide result's key: its channel and start time. */
fun guideRowKey(row: Pair<Channel, Programme>): String = "${row.first.playlist.value}/${row.first.id}/${row.second.startEpochMs}"

/**
 * Guide results with each showing once: a programme the guide lists twice (two overlapping guides, say), or one channel
 * a playlist lists under several entries (the same name, in different groups), is one result, the first.
 */
fun distinctGuideRows(rows: List<Pair<Channel, Programme>>): List<Pair<Channel, Programme>> =
    rows.distinctBy(::guideRowKey).distinctBy { (channel, programme) ->
        Triple(channel.playlist.value, channel.name.trim().lowercase(), programme.startEpochMs)
    }

/** The Search screen: [tv.halko.app.data.search.HalkoSearch] as you type, and queries handed over by voice. */
@OptIn(FlowPreview::class)
class SearchViewModel(private val search: tv.halko.app.data.search.HalkoSearch) : ViewModel() {

    private val query = MutableStateFlow("")
    private val _results = MutableStateFlow(SearchResults())
    val results: StateFlow<SearchResults> = _results.asStateFlow()

    init {
        viewModelScope.launch {
            query.debounce(DEBOUNCE_MS).collectLatest { q -> search(q.trim()) }
        }
    }

    /** "Search for … on Halko": fill the box and search. */
    fun preset(q: String) {
        _results.value = SearchResults(query = q, searching = true, presetId = System.nanoTime())
        query.value = q
    }

    fun onQuery(text: String) {
        query.value = text
        if (text.isBlank()) _results.value = SearchResults(presetId = _results.value.presetId)
    }

    private suspend fun search(q: String) {
        if (q.length < MIN_LENGTH) {
            _results.value = _results.value.copy(query = q, searching = false, library = emptyList(), channels = emptyList(), programmes = emptyList(), discover = emptyList())
            return
        }
        _results.value = _results.value.copy(query = q, searching = true)
        _results.value = search.all(q).let { it.copy(programmes = distinctGuideRows(it.programmes), presetId = _results.value.presetId) }
    }

    private companion object {
        const val DEBOUNCE_MS = 400L
        const val MIN_LENGTH = 2
    }
}
