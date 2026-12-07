// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.attempt

/** One collection or playlist: its titles, in the server's order. */
sealed interface GroupState {
    data object Loading : GroupState
    data object Failed : GroupState
    data class Loaded(val items: List<MediaItem>) : GroupState
}

/**
 * The grid key for the title at [index] of a collection or playlist. A playlist can hold one title more than once, on
 * purpose, so the place is part of the key.
 */
fun groupItemKey(index: Int, item: MediaItem): String = "$index/${item.ref.source.value}/${item.ref.itemId}"

class GroupViewModel(private val registry: SourceRegistry, val group: MediaGroup) : ViewModel() {
    private val _state = MutableStateFlow<GroupState>(GroupState.Loading)
    val state: StateFlow<GroupState> = _state.asStateFlow()

    init {
        reload()
    }

    fun reload() {
        _state.value = GroupState.Loading
        viewModelScope.launch {
            val items = registry[group.ref.source]?.let { src -> attempt { src.groupItems(group) } }
            _state.value = items?.let { GroupState.Loaded(it) } ?: GroupState.Failed
        }
    }
}
