// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.lists

import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaItem
import tv.halko.app.data.catalog.MergedTitle
import tv.halko.app.data.catalog.TitleKey

/** Finds a list's titles in the merged catalogue, keeping the list's order. */
object ListMatcher {
    /** [items] is the row (up to the limit); [matched] counts every title found; [missing] is what no server has. */
    data class Matched(val items: List<MediaItem>, val matched: Int, val total: Int, val missing: List<ListedTitle>)

    fun items(titles: List<ListedTitle>, catalogue: List<MergedTitle>, byTitle: Boolean, limit: Int = ROW_LIMIT): Matched {
        val byId = HashMap<String, MergedTitle>()
        val byName = HashMap<String, MutableList<MergedTitle>>()
        for (title in catalogue) {
            val type = title.primary.type
            for (copy in title.copies.ifEmpty { listOf(title.primary) }) {
                val ids = copy.externalIds
                ids.imdb?.let { byId.putIfAbsent("$type|i|$it", title) }
                ids.tmdb?.let { byId.putIfAbsent("$type|m|$it", title) }
                ids.tvdb?.let { byId.putIfAbsent("$type|v|$it", title) }
            }
            if (byTitle) byName.getOrPut("$type|${normalise(title.primary.title)}") { ArrayList() } += title
        }
        val used = HashSet<MergedTitle>()
        val found = ArrayList<MediaItem>()
        val missing = ArrayList<ListedTitle>()
        for (listed in titles) {
            val t = listed.type
            val hit = listed.ids.imdb?.let { byId["$t|i|$it"] }
                ?: listed.ids.tmdb?.let { byId["$t|m|$it"] }
                ?: listed.ids.tvdb?.let { byId["$t|v|$it"] }
                ?: if (byTitle) listed.title?.let { name -> byName["$t|${normalise(name)}"]?.firstOrNull { sameYear(listed.year, it.primary.year) } } else null
            when {
                hit == null -> missing += listed
                used.add(hit) -> found += hit.primary
            }
        }
        val distinct = missing.distinctBy(::missingKey)
        return Matched(found.take(limit), found.size, found.size + distinct.size, distinct)
    }

    internal fun missingKey(title: ListedTitle) =
        Triple(title.type, title.ids, if (title.ids.isEmpty) title.title?.lowercase() to title.year else null)

    private fun sameYear(listed: Int?, ours: Int?) = listed == null || ours == null || kotlin.math.abs(listed - ours) <= 1

    /** Lower case, "&" as "and", no leading "the", letters and digits only. */
    fun normalise(title: String): String = TitleKey.of(title)

    const val ROW_LIMIT = 50
}
