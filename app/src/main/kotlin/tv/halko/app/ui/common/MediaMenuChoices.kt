// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import tv.halko.app.core.model.MediaType

/** What a title's menu can do. The screen showing the menu decides how each one is carried out. */
enum class MenuAction { PLAY, DETAILS, PLAY_FROM_START, PLAY_NEXT, SHUFFLE, PLAY_FROM, GO_TO_SHOW, WATCHED, UNWATCHED, WATCHLIST, FAVOURITE, REMOVE_CONTINUE, WATCH_ON }

/**
 * A yes-or-no fact the menu reads from a server: whether it applies at all, and its value once read. [FAILED]: it
 * applies but couldn't be read; the entry keeps its place, greyed, rather than offer what may be the wrong action.
 */
enum class MenuToggle { NONE, LOADING, ON, OFF, FAILED }

/**
 * What the menu knows about a title when it lists its entries.
 * [nextLabel]: for a show or season, what its play entry says once the episode is known ("Play S2 E5"); null while it
 * is looked up ([nextLoaded] false) or when there is nothing to play.
 * [copies]: how many copies of a film the catalogue holds, across every server.
 * [services]: how many of the viewer's streaming services carry a film or show and can be opened now; they are listed
 * under "Play from…", after the servers' copies.
 */
data class MenuFacts(
    val type: MediaType,
    val partWatched: Boolean = false,
    val watched: Boolean = false,
    val hasShow: Boolean = false,
    val continueRow: Boolean = false,
    val canMarkWatched: Boolean = false,
    val canHideFromContinue: Boolean = false,
    val watchlist: MenuToggle = MenuToggle.NONE,
    val favourite: MenuToggle = MenuToggle.NONE,
    val nextLabel: String? = null,
    val nextLoaded: Boolean = false,
    val copies: Int = 0,
    /** OK on the card resumes already (a Home setting), so the menu leads with the title page in place of Resume. */
    val okResumes: Boolean = false,
    val services: Int = 0,
    /** "Mark as unwatched" was chosen once on a show, which asks again: it clears every episode. */
    val confirmUnwatched: Boolean = false,
)

/**
 * One entry. [waiting]: shown in its place but not yet usable, while its state is read. [playKeyHint]: Resume on a
 * Continue watching card, the one place the remote's play button is taught.
 */
data class MenuChoice(val action: MenuAction, val label: String, val waiting: Boolean = false, val playKeyHint: Boolean = false)

/** The most title entries a menu shows, so it stays short enough to read at a glance. */
const val MENU_MOST = 7

/**
 * A title menu's entries, in one order everywhere: play, go, state, remove. Entries that don't apply are left out,
 * never greyed; ones still being read hold their places, so nothing moves under the focus when they arrive.
 */
fun mediaMenuChoices(f: MenuFacts): List<MenuChoice> {
    val playable = f.type == MediaType.MOVIE || f.type == MediaType.EPISODE
    val play = buildList {
        if (playable) {
            if (f.continueRow && f.okResumes) {
                add(MenuChoice(MenuAction.DETAILS, "Details"))
            } else {
                add(MenuChoice(MenuAction.PLAY, if (f.partWatched) "Resume" else "Play", playKeyHint = f.continueRow))
            }
            if (f.partWatched) add(MenuChoice(MenuAction.PLAY_FROM_START, "Play from start"))
        }
        if (f.type == MediaType.SHOW || f.type == MediaType.SEASON) {
            if (!f.nextLoaded || f.nextLabel != null) add(MenuChoice(MenuAction.PLAY_NEXT, f.nextLabel ?: NEXT_EPISODE))
            add(MenuChoice(MenuAction.SHUFFLE, "Shuffle"))
        }
    }
    // One entry for every other way to watch, never one per service: the servers' own entries keep their places.
    val playFrom = MenuChoice(MenuAction.PLAY_FROM, PLAY_FROM).takeIf {
        when (f.type) {
            MediaType.MOVIE -> maxOf(f.copies, 1) + f.services > 1
            MediaType.SHOW -> f.services > 0
            else -> false
        }
    }
    val goToShow = MenuChoice(MenuAction.GO_TO_SHOW, "Go to show").takeIf { f.hasShow }
    val watched = MenuChoice(MenuAction.WATCHED, "Mark as watched").takeIf { f.canMarkWatched && !f.watched }
    // Anything started can be put back to the beginning. A show doesn't say whether any of it has been watched.
    val unwatched = MenuChoice(MenuAction.UNWATCHED, if (f.confirmUnwatched) CONFIRM_UNWATCHED else "Mark as unwatched")
        .takeIf { f.canMarkWatched && (f.watched || f.partWatched || f.type == MediaType.SHOW) }
    val entries = if (f.continueRow) {
        // Finishing something: what people open this menu for is near the top; watchlist and favourites stay on the page.
        play + listOfNotNull(
            MenuChoice(MenuAction.REMOVE_CONTINUE, "Remove from Continue watching").takeIf { f.canHideFromContinue },
            goToShow,
            watched,
            unwatched,
            playFrom,
        )
    } else {
        play + listOfNotNull(
            playFrom,
            goToShow,
            watched,
            unwatched,
            toggle(MenuAction.WATCHLIST, f.watchlist, "Add to watchlist", "Remove from watchlist", "Couldn't check the watchlist"),
            toggle(MenuAction.FAVOURITE, f.favourite, "Add to favourites", "Remove from favourites", "Couldn't check favourites"),
        )
    }
    return entries.take(MENU_MOST)
}

/**
 * The menu of a title no server has: one "Watch on" entry first ("Watch on <service>", or "Watch on…" opening the list
 * when two or more of the viewer's [services] carry it), then the title page. On the watchlist page a film a server has
 * leads with Play ([playable]), and every title can be taken off the list ([onWatchlist]), last, as menus end with removals.
 */
fun offServerMenuChoices(services: List<String>, playable: Boolean = false, onWatchlist: Boolean = false): List<MenuChoice> = listOfNotNull(
    MenuChoice(MenuAction.PLAY, "Play").takeIf { playable },
    watchOnLabel(services)?.let { MenuChoice(MenuAction.WATCH_ON, it) },
    MenuChoice(MenuAction.DETAILS, "Details"),
    MenuChoice(MenuAction.WATCHLIST, "Remove from watchlist").takeIf { onWatchlist },
)

/** "Watch on <service>" for one service, "Watch on…" for several, null for none. */
fun watchOnLabel(services: List<String>): String? = when (services.size) {
    0 -> null
    1 -> "Watch on ${services.single()}"
    else -> WATCH_ON_MANY
}

/** Opens the list of the viewer's services that carry a title. */
const val WATCH_ON_MANY = "Watch on…"

/** The heading over the viewer's services in "Play from…". */
const val YOUR_SERVICES = "Your services"

private fun toggle(action: MenuAction, state: MenuToggle, add: String, remove: String, failed: String): MenuChoice? = when (state) {
    MenuToggle.NONE -> null
    MenuToggle.LOADING -> MenuChoice(action, add, waiting = true)
    MenuToggle.FAILED -> MenuChoice(action, failed, waiting = true)
    MenuToggle.OFF -> MenuChoice(action, add)
    MenuToggle.ON -> MenuChoice(action, remove)
}

/** A show or season's play entry while its next episode is looked up. */
const val NEXT_EPISODE = "Play next episode"

/** A show's "Mark as unwatched", chosen once. */
const val CONFIRM_UNWATCHED = "Choose again to clear every episode"

/** Opens the list of a film's copies to play one. */
const val PLAY_FROM = "Play from…"

/**
 * One entry in a film's "Play from…" list: the copy, its [name] (the server, then any edition) and [chips], the
 * picture and sound that set it apart: resolution, then HDR (Dolby Vision first among them), then audio (Atmos, DTS:X).
 */
data class CopyEntry(val copy: tv.halko.app.core.model.MediaItem, val name: String, val chips: List<String>)

/**
 * A film's copies as "Play from…" lists them: servers in the order given, each one's copies best first (picture,
 * HDR, then sound). Copies on one server that would read the same are one entry (the one with progress), since
 * nothing on screen would tell them apart.
 */
fun playFromEntries(
    copies: List<tv.halko.app.core.model.MediaItem>,
    serverName: (tv.halko.app.core.model.SourceId) -> String,
): List<CopyEntry> {
    val serverOrder = copies.map { it.ref.source }.distinct().withIndex().associate { (i, id) -> id to i }
    val sorted = copies.sortedWith(
        compareBy<tv.halko.app.core.model.MediaItem> { serverOrder[it.ref.source] }
            .thenByDescending { tv.halko.app.data.catalog.CopyChoice.resolutionScore(it.resolution, allow4k = true) }
            .thenByDescending { tv.halko.app.data.catalog.CopyChoice.hdrScore(it.hdr) }
            .thenByDescending { tv.halko.app.data.catalog.CopyChoice.audioScore(it.audio) },
    )
    // Only within a server: two servers that share a name still differ by their logos.
    return sorted.groupBy { Triple(it.ref.source, copyName(it, serverName), copyChips(it)) }.map { (key, same) ->
        CopyEntry(same.firstOrNull { it.watchState.positionMs > 0 && !it.watchState.watched } ?: same.first(), key.second, key.third)
    }
}

/** "Den" or "Den · Director's Cut". */
fun copyName(copy: tv.halko.app.core.model.MediaItem, serverName: (tv.halko.app.core.model.SourceId) -> String): String =
    listOfNotNull(serverName(copy.ref.source), copy.edition?.ifBlank { null }).joinToString(" · ")

/** What the catalogue or server knows of a copy's picture and sound: "4K", "DV", "Atmos". */
fun copyChips(copy: tv.halko.app.core.model.MediaItem): List<String> =
    listOfNotNull(copy.resolution, copy.hdr, copy.audio).map { it.trim() }.filter { it.isNotEmpty() }

/** A failure the menu explains in its own words. */
class MenuFailure(message: String) : Exception(message)

/** What the menu says when [action] fails: its own words, never a server's error text. */
fun menuErrorText(action: MenuAction?, e: Exception): String = when {
    e is MenuFailure && e.message != null -> e.message!!
    e is tv.halko.app.data.MediaActions.ActionUnavailable && e.message != null -> e.message!!
    action == MenuAction.REMOVE_CONTINUE -> "Couldn't remove it from Continue watching. Try again."
    else -> "That didn't work. Try again."
}
