// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.SourceId

/**
 * Which servers have each catalogued title, matched as the merged library matches copies: the same type and a shared
 * IMDb, TMDB or TVDB id. Built from the catalogue so every poster can show all the servers a title is on.
 */
class ServerHosts private constructor(private val byId: Map<String, List<SourceId>>) {
    data class Row(val source: SourceId, val type: String, val ids: ExternalIds)

    /** The servers that have [item]: the one it comes from first, then the others in catalogue order. */
    fun of(item: MediaItem): List<SourceId> {
        val others = keys(item.type.name, item.externalIds).flatMap { byId[it].orEmpty() }
        return (listOf(item.ref.source) + others).distinct()
    }

    /** Takes titles one at a time. Ids on the same servers share one list: a few servers make only a few mixes. */
    class Builder {
        private val byId = HashMap<String, List<SourceId>>()
        private val mixes = HashMap<List<SourceId>, List<SourceId>>()

        fun add(source: SourceId, type: String, ids: ExternalIds) {
            for (key in keys(type, ids)) {
                val held = byId[key]
                if (held != null && source in held) continue
                val mix = held.orEmpty() + source
                byId[key] = mixes.getOrPut(mix) { mix }
            }
        }

        fun build(): ServerHosts = ServerHosts(byId)
    }

    companion object {
        val EMPTY = ServerHosts(emptyMap())

        fun of(rows: List<Row>): ServerHosts = Builder().apply { rows.forEach { add(it.source, it.type, it.ids) } }.build()

        private fun keys(type: String, ids: ExternalIds): List<String> = listOfNotNull(
            ids.imdb?.let { "$type:imdb:$it" },
            ids.tmdb?.let { "$type:tmdb:$it" },
            ids.tvdb?.let { "$type:tvdb:$it" },
        )
    }
}
