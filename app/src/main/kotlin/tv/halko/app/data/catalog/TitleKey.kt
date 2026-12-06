// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.catalog

/**
 * The form of a title that is compared when two lists name the same film: lower case, "&" as "and", no leading
 * "the", letters and digits only. The catalogue stores it with each title so a name can be looked up in an index.
 */
object TitleKey {
    fun of(title: String): String =
        title.lowercase().replace("&", "and").trim().removePrefix("the ").filter { it.isLetterOrDigit() }

    /** The key to store: null for a title with no letters or digits, which would otherwise match every other one. */
    fun stored(title: String): String? = of(title).takeIf { it.isNotEmpty() }
}
