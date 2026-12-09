// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.home

import tv.halko.app.data.HomeRow
import tv.halko.app.data.settings.HomeRowType

/** What a row on Home can be asked to do from its menu. */
enum class RowAction { MOVE, HIDE, EDIT_LIST }

/**
 * Which row of the saved Home layout a section on screen belongs to, so a card can offer to move or hide its row.
 *
 * [key] is the layout's own name for the row (`HomeRowPref.key`). [shared] is true for the three kinds that share one switch
 * between several rows on screen (one row for each server, for each library, for each taste row): hiding one hides them all,
 * and the words say so.
 */
data class HomeRowContext(
    val key: String,
    val title: String,
    val shared: Boolean,
    val isList: Boolean,
    /** False when the row's titles can't play yet (Coming soon), so the remote's play button leaves them be. */
    val playable: Boolean = true,
) {
    /** The actions this row offers, in the order the menu shows them. */
    val actions: List<RowAction> get() = if (isList) listOf(RowAction.MOVE, RowAction.HIDE, RowAction.EDIT_LIST) else listOf(RowAction.MOVE, RowAction.HIDE)

    fun label(action: RowAction): String = when (action) {
        RowAction.MOVE -> if (shared) "Move these rows" else "Move this row"
        RowAction.HIDE -> when (key) {
            HomeRowType.SERVER_ROWS.name -> "Hide your servers' Home rows"
            HomeRowType.RECENTLY_ADDED.name -> "Hide the Recently added rows"
            else -> "Hide this row"
        }
        RowAction.EDIT_LIST -> "Edit this list"
    }

    companion object {
        /** The heading above a row's actions in a card's menu. */
        const val MENU_HEADING = "This row"

        /**
         * The pages to open in Settings › Appearance to reach a list's own page: the group of its kind, then the list.
         * Empty for rows that are not lists.
         */
        fun settingsPath(rowKey: String): List<String> = when {
            rowKey.startsWith(tv.halko.app.data.settings.HomeRowPref.LIST_PREFIX) -> listOf("Smart lists", rowKey)
            rowKey.startsWith(tv.halko.app.data.settings.HomeRowPref.ONLINE_PREFIX) -> listOf("Online lists", rowKey)
            else -> emptyList()
        }

        /** Said after a row is hidden from its menu: the one place to bring it back. */
        const val HIDDEN_MESSAGE = "Hidden. Bring it back in Settings › Appearance › Home screen rows."
    }
}

/** The layout row behind a section of Home. */
fun HomeSection.rowContext(): HomeRowContext = when (this) {
    is HomeSection.OnNow -> HomeRowContext(HomeRowType.ON_NOW.name, "On now", shared = false, isList = false)
    is HomeSection.Media -> row.rowContext()
}

fun HomeRow.rowContext(): HomeRowContext = when (kind) {
    HomeRow.Kind.CONTINUE_WATCHING -> HomeRowContext(HomeRowType.CONTINUE_WATCHING.name, title, shared = false, isList = false)
    HomeRow.Kind.WATCHLIST -> HomeRowContext(HomeRowType.WATCHLIST.name, title, shared = false, isList = false)
    HomeRow.Kind.COMING_SOON -> HomeRowContext(HomeRowType.COMING_SOON.name, title, shared = false, isList = false, playable = false)
    HomeRow.Kind.TRENDING -> HomeRowContext(HomeRowType.TRENDING.name, title, shared = false, isList = false)
    HomeRow.Kind.FAVOURITES -> HomeRowContext(HomeRowType.FAVOURITES.name, title, shared = false, isList = false)
    HomeRow.Kind.RECOMMENDED -> HomeRowContext(HomeRowType.RECOMMENDED.name, title, shared = false, isList = false)
    // Smart and online rows are named by their list in the layout, and carry that name as their id.
    HomeRow.Kind.SMART, HomeRow.Kind.ONLINE -> HomeRowContext(id, title, shared = false, isList = true)
    // Taste rows are on Discover, not in Home's layout; this key matches no Home row.
    HomeRow.Kind.FOR_YOU -> HomeRowContext("FOR_YOU", title, shared = true, isList = false)
    HomeRow.Kind.SERVER -> HomeRowContext(HomeRowType.SERVER_ROWS.name, title, shared = true, isList = false)
    HomeRow.Kind.RECENTLY_ADDED -> HomeRowContext(HomeRowType.RECENTLY_ADDED.name, title, shared = true, isList = false)
}
