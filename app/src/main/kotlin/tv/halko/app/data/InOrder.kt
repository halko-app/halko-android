// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

/**
 * The items named in [keys] put in that order, in the places they have between them. An item [keys] doesn't name keeps
 * its place: a list on screen may leave some out, or have been read before they were added.
 */
fun <T> List<T>.inOrder(keys: List<String>, key: (T) -> String): List<T> {
    val byKey = associateBy(key)
    val named = keys.distinct().mapNotNull { k -> byKey[k]?.let { k to it } }.toMap()
    val next = named.values.iterator()
    return map { if (key(it) in named) next.next() else it }
}
