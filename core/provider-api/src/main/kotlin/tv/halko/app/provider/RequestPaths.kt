// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

/**
 * Item ids go into request paths, and some arrive in links that any app on the device can send. An id must stay one
 * path segment: it mustn't add a query, climb to another path, or carry an escape that a server would read as either.
 */
object RequestPaths {
    private const val NEVER_IN_A_PATH = "\\?#%"

    /** True when [id] can only ever be one path segment. */
    fun isSafeId(id: String): Boolean =
        id.isNotEmpty() && id != "." && id != ".." && id.none { it == '/' || it in NEVER_IN_A_PATH || it.isISOControl() }

    /**
     * [path] unchanged, or a [ProviderException] when it holds a query, a fragment, an escape or a dot segment. Halko
     * builds request paths from fixed text and item ids and passes queries separately, so any of those came from an id.
     */
    fun checked(path: String): String {
        val bent = path.any { it in NEVER_IN_A_PATH || it.isISOControl() } || path.split('/').any { it == "." || it == ".." }
        if (bent) throw ProviderException("Halko can't open that item.")
        return path
    }
}
