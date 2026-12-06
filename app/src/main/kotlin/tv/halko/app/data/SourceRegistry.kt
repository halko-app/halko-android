// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.MediaSource

/** The media sources active for the current profile. Populated from saved configs. */
class SourceRegistry {
    private val _sources = MutableStateFlow<List<MediaSource>>(emptyList())
    val sources: StateFlow<List<MediaSource>> = _sources.asStateFlow()

    operator fun get(id: SourceId): MediaSource? = _sources.value.firstOrNull { it.id == id }

    fun register(source: MediaSource) {
        _sources.update { current -> current.filterNot { it.id == source.id } + source }
    }

    /** Sorts the live sources into [ids] order (server priority); others keep their order after them. */
    fun order(ids: List<SourceId>) {
        val rank = ids.withIndex().associate { (i, id) -> id to i }
        _sources.update { current -> current.sortedBy { rank[it.id] ?: Int.MAX_VALUE } }
    }

    fun unregister(id: SourceId) {
        _sources.update { current -> current.filterNot { it.id == id } }
    }
}
