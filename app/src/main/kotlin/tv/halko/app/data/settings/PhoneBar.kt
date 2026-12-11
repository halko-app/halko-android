// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

/**
 * The phone's bottom bar as it was arranged: the [order] of its places after Home, by route, and which are [hidden]. An
 * empty order is the usual one. Saved as "discover,!livetv,services,library", where ! is a hidden place.
 */
data class PhoneBar(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
    /** [usual] in the saved order. A place the saved order doesn't know (from a later version) follows the one before it. */
    fun arranged(usual: List<String>): List<String> {
        val list = order.filter { it in usual }.distinct().toMutableList()
        usual.forEachIndexed { i, place ->
            if (place !in list) {
                val before = usual.take(i).lastOrNull { it in list }
                list.add(if (before == null) 0 else list.indexOf(before) + 1, place)
            }
        }
        return list
    }

    fun moved(place: String, delta: Int, usual: List<String>): PhoneBar {
        val list = arranged(usual).toMutableList()
        val from = list.indexOf(place)
        if (from < 0) return this
        list.removeAt(from)
        list.add((from + delta).coerceIn(0, list.size), place)
        return copy(order = list)
    }

    fun toggled(place: String): PhoneBar = copy(hidden = if (place in hidden) hidden - place else hidden + place)

    fun encode(usual: List<String>): String = arranged(usual).joinToString(",") { if (it in hidden) "!$it" else it }

    companion object {
        fun decode(saved: String?): PhoneBar {
            val places = saved.orEmpty().split(',').map { it.trim() }.filter { it.trimStart('!').isNotEmpty() }
            return PhoneBar(
                order = places.map { it.removePrefix("!") },
                hidden = places.filter { it.startsWith("!") }.map { it.removePrefix("!") }.toSet(),
            )
        }
    }
}
