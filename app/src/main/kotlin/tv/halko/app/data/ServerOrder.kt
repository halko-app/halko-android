// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig

/** The servers' priority order is the order of the saved list: Priority 1 first. */
object ServerOrder {
    /** [incoming] servers added: one already saved keeps its place (signing in again), a new one joins at the end. */
    fun merged(saved: List<SourceConfig>, incoming: List<SourceConfig>): List<SourceConfig> {
        val byId = incoming.associateBy { it.id }
        val savedIds = saved.mapTo(HashSet()) { it.id }
        return saved.map { old -> byId[old.id]?.let { keepingSecond(old, it) } ?: old } + incoming.filter { it.id !in savedIds }
    }

    /** Signing in again keeps the server's second address, unless that is the one signed in at. */
    private fun keepingSecond(old: SourceConfig, new: SourceConfig): SourceConfig {
        val key = tv.halko.app.provider.SourceKeys.SECOND_URL
        val second = old.values[key]?.takeIf { it != new.values["url"] } ?: return new
        return new.copy(values = mapOf(key to second) + new.values)
    }

    /** The servers in the order of [ids] (unknown ids ignored), then any [ids] leaves out. */
    fun reordered(saved: List<SourceConfig>, ids: List<SourceId>): List<SourceConfig> {
        val byId = saved.associateBy { it.id }
        val first = ids.distinct().mapNotNull { byId[it] }
        return first + saved.filter { it !in first }
    }

    /** Server [id] moved [delta] places (negative is up), kept within the list; unchanged if it isn't there. */
    fun moved(saved: List<SourceConfig>, id: SourceId, delta: Int): List<SourceConfig> {
        val from = saved.indexOfFirst { it.id == id }
        if (from < 0) return saved
        val to = (from + delta).coerceIn(0, saved.lastIndex)
        return saved.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Server [id] swapped for [replacement] (another user on it, maybe under a new id), in the place it had. */
    fun replaced(saved: List<SourceConfig>, id: SourceId, replacement: List<SourceConfig>): List<SourceConfig> {
        val newIds = replacement.mapTo(HashSet()) { it.id }
        val at = saved.indexOfFirst { it.id == id }.let { if (it < 0) saved.size else it }
        val before = saved.take(at).filterNot { it.id in newIds }
        val after = saved.drop(at + 1).filterNot { it.id in newIds }
        return before + replacement + after
    }
}
