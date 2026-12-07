// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.library

import tv.halko.app.core.model.MediaItem
import tv.halko.app.data.catalog.Spine

/**
 * What the Browse grid shows. From the catalogue: a [spine] of every title in order, and the [pages] of titles read so
 * far ([PAGE] titles each; a null title is one that went before its page was read). Browsed live from a server
 * (a library not in the catalogue yet): the [live] titles paged in so far.
 */
data class LibraryGrid(
    val spine: Spine? = null,
    val pages: Map<Int, List<MediaItem?>> = emptyMap(),
    val live: List<MediaItem> = emptyList(),
) {
    val size: Int get() = spine?.size ?: live.size

    fun isEmpty() = size == 0

    /** A key that stays with its title while the grid reloads: the spine's key, or the live title's server and id. */
    fun key(index: Int): Any = spine?.keys?.get(index) ?: live[index].let { "${it.ref.source.value}/${it.ref.itemId}" }

    /** The key [rememberFocus] knows a card by. */
    fun focusKey(index: Int): String = spine?.let { "g:${it.keys[index]}" } ?: live[index].let { "p:${it.ref.source.value}/${it.ref.itemId}" }

    /**
     * The grid with [page], the next page read from a server, added to the end of [live]. Titles already there are left
     * out: pages are read by position, so a title added or watched between two reads, or a tie in the sort, can come
     * back on the next page.
     */
    fun withLivePage(page: List<MediaItem>): LibraryGrid {
        val seen = live.mapTo(HashSet()) { "${it.ref.source.value}/${it.ref.itemId}" }
        return copy(live = live + page.filter { seen.add("${it.ref.source.value}/${it.ref.itemId}") })
    }

    /** The title at [index], or null while its page hasn't been read. */
    fun item(index: Int): MediaItem? = if (spine == null) live.getOrNull(index) else pages[index / PAGE]?.getOrNull(index % PAGE)

    /** Letters that have a title, for the jump bar. */
    val letters: Set<Char> get() = spine?.letters ?: JumpLetters.present(live)

    /** Where [letter] starts, for the jump bar. */
    fun indexOf(letter: Char): Int? = if (spine != null) spine.indexOf(letter) else JumpLetters.indexOf(live, letter)

    fun withItem(change: (MediaItem) -> MediaItem): LibraryGrid = copy(
        pages = pages.mapValues { (_, page) -> page.map { it?.let(change) } },
        live = live.map(change),
    )

    companion object {
        /** Titles read at a time: about ten rows of posters on a TV. */
        const val PAGE = 60
    }
}
