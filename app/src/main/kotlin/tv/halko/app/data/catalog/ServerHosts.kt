// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.SourceId

/**
 * Which servers have some titles, matched as copies are matched: the same type and a shared IMDb, TMDB or TVDB id.
 * Built from the copies [CatalogStore.hostRows] finds for a few titles at a time ([ServerBadges]), never the whole
 * catalogue.
 */
class ServerHosts private constructor(
    private val byId: Map<String, List<SourceId>>,
    /** Server priority: the order the other servers are named in (servers it doesn't name last, as found). */
    private val priority: List<SourceId> = emptyList(),
) {
    data class Row(val source: SourceId, val type: String, val ids: ExternalIds)

    /**
     * The servers that have [item]: the one it comes from first, then the others in server priority, so a card's badges
     * come in the same order however its title was looked up.
     */
    fun of(item: MediaItem): List<SourceId> {
        val others = keys(item.type.name, item.externalIds).flatMap { byId[it].orEmpty() }.distinct()
        val rank = priority.withIndex().associate { (i, id) -> id to i }
        return (listOf(item.ref.source) + others.sortedBy { rank[it] ?: Int.MAX_VALUE }).distinct()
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

        fun build(priority: List<SourceId> = emptyList()): ServerHosts = ServerHosts(byId, priority)
    }

    companion object {
        fun of(rows: List<Row>, priority: List<SourceId> = emptyList()): ServerHosts =
            Builder().apply { rows.forEach { add(it.source, it.type, it.ids) } }.build(priority)

        private fun keys(type: String, ids: ExternalIds): List<String> = listOfNotNull(
            ids.imdb?.let { "$type:imdb:$it" },
            ids.tmdb?.let { "$type:tmdb:$it" },
            ids.tvdb?.let { "$type:tvdb:$it" },
        )
    }
}
