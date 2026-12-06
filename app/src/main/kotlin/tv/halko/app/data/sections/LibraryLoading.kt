// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

/**
 * Which libraries are Off. Profiles have their own choices but share one catalogue, so a library is [hidden] from
 * the active profile's catalogue reads when it has it off, and left [unread] altogether only when every profile that
 * has its server does. Keys are "server/library".
 */
data class LibraryLoading(val hidden: Set<String> = emptySet(), val unread: Set<String> = emptySet()) {
    /** One profile's servers and the libraries it has off. */
    data class Profile(val servers: Set<String>, val off: Set<String>)

    companion object {
        fun of(profiles: List<Profile>, active: Int): LibraryLoading {
            val unread = profiles.flatMapTo(HashSet()) { it.off }.filterTo(HashSet()) { key ->
                val server = key.substringBeforeLast('/')
                val holders = profiles.filter { server in it.servers }
                holders.isNotEmpty() && holders.all { key in it.off }
            }
            return LibraryLoading(profiles.getOrNull(active)?.off.orEmpty(), unread)
        }
    }
}
