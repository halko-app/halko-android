// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.episodePlayLabel
import tv.halko.app.data.MediaActions
import tv.halko.app.data.attempt
import tv.halko.app.player.PlayOptionsStore
import tv.halko.app.ui.common.MenuAction
import tv.halko.app.ui.common.MenuFacts
import tv.halko.app.ui.common.MenuFailure
import tv.halko.app.ui.common.MenuToggle
import tv.halko.app.ui.common.mediaMenuChoices
import tv.halko.app.ui.common.menuErrorText
import tv.halko.app.ui.common.playFromEntries
import tv.halko.app.ui.detail.formatTimestamp
import tv.halko.app.ui.home.HomeRowContext
import tv.halko.app.ui.home.RowAction
import tv.halko.app.ui.theme.ListItem
import kotlinx.coroutines.launch

/** Opens the hold-OK menu for a title. Provided once by the TV shell; cards reach it through [LocalMediaMenu]. */
@Stable
class MediaMenuController {
    internal var target by mutableStateOf<Target?>(null)

    /**
     * [continueRow]: the card is in Continue watching, so the menu can take it off the row.
     * [row]: the Home row the card sits in, which adds that row's own actions under the title's.
     * [okResumes]: OK on the card already resumes, so the menu leads with the title page instead of Resume.
     */
    fun open(item: MediaItem, continueRow: Boolean = false, row: HomeRowContext? = null, okResumes: Boolean = false) {
        target = Target(item, continueRow, row, okResumes)
    }

    internal data class Target(
        val item: MediaItem,
        val continueRow: Boolean,
        val row: HomeRowContext? = null,
        val okResumes: Boolean = false,
    )
}

/** The Home row the cards being drawn belong to; null away from Home, where a card's menu has title actions only. */
val LocalHomeRow = staticCompositionLocalOf<HomeRowContext?> { null }

val LocalMediaMenu = staticCompositionLocalOf<MediaMenuController?> { null }

/** Plays or resumes a title: what the remote's play button does on a focused film or episode card. */
val LocalPlayTitle = staticCompositionLocalOf<((MediaRef) -> Unit)?> { null }

/**
 * A menu opened by holding OK gets the rest of that press: the remote's repeats while it is still held, then the
 * release. The release would choose whichever entry has focus, so everything up to and including it is swallowed;
 * only a fresh press (a key-down that isn't a repeat) reaches the entries.
 */
internal class OpeningPressGuard {
    private var pressSeen = false

    /** True when this event belongs to the press that opened the menu and must not reach it. */
    fun swallow(isOk: Boolean, isDown: Boolean, repeatCount: Int): Boolean = when {
        !isOk || pressSeen -> false
        isDown && repeatCount == 0 -> { pressSeen = true; false }
        else -> true
    }
}

/**
 * The hold-OK menu over any poster, episode or Continue watching card (the remote's Menu key opens it too): the play
 * choices, go to the show, mark watched, the watchlist and favourites, and taking it off Continue watching. Its
 * entries come from [mediaMenuChoices]; "Play from…" turns it into a list of the film's copies, and Back returns.
 */
@Composable
fun TvMediaMenuHost(
    controller: MediaMenuController,
    actions: MediaActions,
    onOpenItem: (MediaRef) -> Unit,
    onPlay: (MediaRef) -> Unit,
    onRowAction: (HomeRowContext, RowAction) -> Unit = { _, _ -> },
    /** Every copy of a film the catalogue holds, across servers, for "Play from…". */
    copiesOf: suspend (MediaItem) -> List<MediaItem> = { emptyList() },
    serverName: (SourceId) -> String = { it.value },
    /** The server's type, whose logo tells apart servers with the same name. */
    serverKind: (SourceId) -> String? = { null },
    /** The viewer's streaming services that carry a film or show (empty unless chosen), for "Play from…". */
    servicesOf: suspend (MediaItem) -> List<tv.halko.app.data.discover.WatchOnOption> = { emptyList() },
    /** Opens a service's app. */
    onWatchOn: (tv.halko.app.data.discover.WatchOnOption) -> Unit = {},
) {
    val target = controller.target ?: return
    val item = target.item
    val scope = rememberCoroutineScope()
    // Watchlist and favourites hold their places from the start when they apply; Continue watching cards leave them out.
    var watchlist by remember(target) {
        mutableStateOf(if (!target.continueRow && actions.watchlistApplies(item)) MenuToggle.LOADING else MenuToggle.NONE)
    }
    var favourite by remember(target) {
        mutableStateOf(if (!target.continueRow && actions.favouritesApply(item)) MenuToggle.LOADING else MenuToggle.NONE)
    }
    var next by remember(target) { mutableStateOf<MediaItem?>(null) }
    var nextLoaded by remember(target) { mutableStateOf(false) }
    // One look-up per menu: choosing the entry before it finishes waits for it rather than asking the server again.
    val nextLookup = remember(target) {
        if (item.type == MediaType.SHOW || item.type == MediaType.SEASON) {
            scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) { actions.nextToPlay(item) }
        } else {
            null
        }
    }
    var copies by remember(target) { mutableStateOf<List<MediaItem>>(emptyList()) }
    // A film's copies come from the local catalogue (quick): the menu waits for them, so "Play from…" never arrives late.
    var copiesKnown by remember(target) { mutableStateOf(item.type != MediaType.MOVIE) }
    var services by remember(target) { mutableStateOf<List<tv.halko.app.data.discover.WatchOnOption>>(emptyList()) }
    // Asked only for films and shows; the menu waits a moment for them, so "Play from…" doesn't appear late.
    var servicesKnown by remember(target) { mutableStateOf(item.type != MediaType.MOVIE && item.type != MediaType.SHOW) }
    var busy by remember(target) { mutableStateOf(false) }
    var pickingCopy by remember(target) { mutableStateOf(false) }
    var backFromCopies by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    LaunchedEffect(target) {
        coroutineScope {
            if (item.type == MediaType.MOVIE) {
                launch {
                    copies = attempt { copiesOf(item) }.orEmpty()
                    copiesKnown = true
                    // A server's library listing may leave out the streams; each copy read on its own has them (Dolby
                    // Vision, Atmos), and its latest progress. Only when there's a choice to make.
                    if (copies.size > 1) copies = copies.map { c -> async { actions.reread(c) ?: c } }.awaitAll()
                }
            }
            if (!servicesKnown) {
                launch {
                    services = kotlinx.coroutines.withTimeoutOrNull(SERVICES_WAIT_MS) { attempt { servicesOf(item) } }.orEmpty()
                    servicesKnown = true
                }
            }
            if (item.type == MediaType.SHOW || item.type == MediaType.SEASON) {
                launch {
                    next = nextLookup?.await()
                    nextLoaded = true
                }
            }
            if (favourite == MenuToggle.LOADING) launch { favourite = toggleOf(actions.isFavourite(item)) }
            if (watchlist == MenuToggle.LOADING) launch { watchlist = toggleOf(actions.inWatchlist(item)) }
        }
    }
    fun close() {
        controller.target = null
    }

    val choices = mediaMenuChoices(
        MenuFacts(
            type = item.type,
            partWatched = item.watchState.positionMs > 0 && !item.watchState.watched,
            watched = item.watchState.watched,
            hasShow = item.showRef != null,
            continueRow = target.continueRow,
            canMarkWatched = actions.canMarkWatched(item),
            canHideFromContinue = target.continueRow && actions.canHideFromContinue(item),
            watchlist = watchlist,
            favourite = favourite,
            nextLabel = next?.episodePlayLabel(),
            nextLoaded = nextLoaded,
            okResumes = target.okResumes,
            // The catalogue's count, which re-reading the copies doesn't change.
            copies = copies.size,
            services = services.size,
        ),
    )

    suspend fun run(action: MenuAction) {
        when (action) {
            MenuAction.PLAY -> onPlay(item.ref)
            MenuAction.DETAILS -> onOpenItem(item.ref)
            MenuAction.PLAY_FROM_START -> {
                PlayOptionsStore.playFromStart(item.ref)
                onPlay(item.ref)
            }
            // Chosen before the lookup finished: wait for it here.
            MenuAction.PLAY_NEXT -> onPlay((next ?: nextLookup?.await() ?: throw MenuFailure(NOTHING_TO_PLAY)).ref)
            MenuAction.SHUFFLE -> onPlay(actions.shuffle(item) ?: throw MenuFailure(NOTHING_TO_PLAY))
            MenuAction.PLAY_FROM -> Unit
            MenuAction.GO_TO_SHOW -> item.showRef?.let(onOpenItem)
            MenuAction.WATCHED -> actions.setWatched(item, !item.watchState.watched)
            MenuAction.WATCHLIST -> actions.setInWatchlist(item, watchlist != MenuToggle.ON)
            MenuAction.FAVOURITE -> actions.setFavourite(item, favourite != MenuToggle.ON)
            MenuAction.REMOVE_CONTINUE -> actions.hideFromContinue(item)
            // Library titles list their services under "Play from…".
            MenuAction.WATCH_ON -> Unit
        }
    }

    // One action at a time: Shuffle and the next-episode lookup can take a few seconds, and a second press would
    // start the player twice.
    fun choose(action: MenuAction? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
                close()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = menuErrorText(action, e)
            } finally {
                busy = false
            }
        }
    }

    if (!copiesKnown || !servicesKnown) return
    val first = remember(target) { FocusRequester() }
    val playFrom = remember(target) { FocusRequester() }
    TvMenuDialog(
        target = target,
        heading = item.showTitle?.takeIf { item.type == MediaType.EPISODE }?.let { "$it · ${item.title}" } ?: item.title,
        subheading = if (pickingCopy) "Play from" else null,
        footer = if (pickingCopy && services.isNotEmpty()) tv.halko.app.ui.about.Notices.JUSTWATCH_SHORT else null,
        error = error,
        onDismiss = {
            if (pickingCopy) {
                pickingCopy = false
                backFromCopies = true
                error = null
            } else {
                close()
            }
        },
    ) {
        if (pickingCopy) {
            // Keyed by copy: re-reads can re-sort the list, and focus must stay on the copy it was on.
            playFromEntries(copies, serverName).forEachIndexed { i, (copy, name, chips) ->
              androidx.compose.runtime.key(copy.ref) {
                ListItem(
                    selected = false,
                    onClick = { choose { onPlay(copy.ref) } },
                    leadingContent = {
                        val kind = serverKind(copy.ref.source)
                        if (kind != null) {
                            tv.halko.app.ui.common.ServerKindLogo(kind, size = 22.dp)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                        }
                    },
                    headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = chips.takeIf { it.isNotEmpty() }?.let { list ->
                        {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                list.forEach { tv.halko.app.ui.common.PosterBadgeSamples.Format(it, 11f) }
                            }
                        }
                    },
                    supportingContent = copy.watchState.takeIf { it.positionMs > 0 && !it.watched }
                        ?.let { w -> { Text("Resume from ${formatTimestamp(w.positionMs)}") } },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                )
              }
            }
            if (services.isNotEmpty()) {
                // After the servers, under their own heading: these open another app.
                TvMenuHeading(tv.halko.app.ui.common.YOUR_SERVICES, divider = copies.isNotEmpty())
                services.forEachIndexed { i, option ->
                    TvWatchOnMenuItem(
                        option,
                        onClick = { choose { onWatchOn(option) } },
                        modifier = if (i == 0 && copies.isEmpty()) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        } else {
            choices.forEachIndexed { i, choice ->
                ListItem(
                    selected = false,
                    enabled = !choice.waiting,
                    onClick = {
                        if (choice.action == MenuAction.PLAY_FROM) {
                            error = null
                            pickingCopy = true
                        } else {
                            choose(choice.action) { run(choice.action) }
                        }
                    },
                    leadingContent = { Icon(menuIcon(choice.action, item.watchState.watched, watchlist, favourite), contentDescription = null, modifier = Modifier.size(22.dp)) },
                    headlineContent = { Text(choice.label) },
                    supportingContent = if (choice.playKeyHint) ({ Text(PLAY_KEY_HINT) }) else null,
                    modifier = when {
                        i == 0 -> Modifier.focusRequester(first)
                        choice.action == MenuAction.PLAY_FROM -> Modifier.focusRequester(playFrom)
                        else -> Modifier
                    },
                )
            }
            target.row?.let { row ->
                TvMenuHeading(HomeRowContext.MENU_HEADING)
                row.actions.forEach { action ->
                    ListItem(
                        selected = false,
                        onClick = {
                            close()
                            onRowAction(row, action)
                        },
                        leadingContent = { Icon(rowActionIcon(action), contentDescription = null, modifier = Modifier.size(22.dp)) },
                        headlineContent = { Text(row.label(action)) },
                    )
                }
            }
        }
    }
    // On opening, and when the first entry changes (a show with nothing to play loses its play entry), focus the top;
    // coming back from the copies, focus "Play from…" again.
    LaunchedEffect(target, pickingCopy, choices.firstOrNull()?.action) {
        focusSoon(if (!pickingCopy && backFromCopies) playFrom else first)
        if (!pickingCopy) backFromCopies = false
    }
}

/**
 * The frame every hold-OK menu shares: a [heading] (and an optional [subheading]), its entries in a scrolling column
 * with 4 dp of room so the focused first and last entries' rings aren't cut off, and an [error] line under them.
 * The press that opened it is swallowed ([OpeningPressGuard]), so letting go of a held OK chooses nothing.
 */
@Composable
internal fun TvMenuDialog(
    /** What the menu is open for: a new one starts a new opening press. */
    target: Any,
    heading: String,
    onDismiss: () -> Unit,
    subheading: String? = null,
    error: String? = null,
    /** A small line under the entries (a credit). */
    footer: String? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val openingPress = remember(target) { OpeningPressGuard() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .widthIn(min = 340.dp, max = 480.dp)
                .onPreviewKeyEvent { e ->
                    openingPress.swallow(
                        isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter,
                        isDown = e.type == KeyEventType.KeyDown,
                        repeatCount = e.nativeKeyEvent.repeatCount,
                    )
                },
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(
                    heading,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, bottom = if (subheading != null) 2.dp else 12.dp),
                )
                if (subheading != null) {
                    Text(
                        subheading,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, bottom = 10.dp),
                    )
                }
                // The entries can add up to more than the screen is tall: scroll, and focus follows.
                Column(
                    // Room inside the scroll for the focused first and last entries to grow (and, in the high-contrast
                    // theme, for their ring), so neither is cut off.
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(vertical = tv.halko.app.ui.theme.Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = content,
                )
                footer?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
                }
                error?.let {
                    Spacer(Modifier.width(0.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 8.dp, top = 10.dp))
                }
            }
        }
    }
}

/** The dialog's entries may be attached a frame or two after they are composed: try for a few frames. */
internal suspend fun focusSoon(requester: FocusRequester) {
    repeat(4) {
        if (runCatching { requester.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)) return
        androidx.compose.runtime.withFrameNanos { }
    }
}

private const val NOTHING_TO_PLAY = "There's nothing to play here yet."

/** How long a menu waits for the viewer's services before opening without them. */
private const val SERVICES_WAIT_MS = 1_500L

/** A divider and a small heading over a group of menu entries. */
@Composable
internal fun TvMenuHeading(text: String, divider: Boolean = true) {
    if (divider) androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
    )
}

/** A streaming service in a menu: its name, and an arrow because OK leaves Halko for the service's app. */
@Composable
internal fun TvWatchOnMenuItem(option: tv.halko.app.data.discover.WatchOnOption, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        selected = false,
        onClick = onClick,
        leadingContent = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(22.dp)) },
        headlineContent = { Text(option.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(opensApp(option.name)) },
        modifier = modifier,
    )
}

/** The second line of every "Watch on" action: say plainly that it leaves Halko. */
internal fun opensApp(service: String) = "Opens the $service app"

/** A read that failed keeps the entry in its place, greyed: nothing moves, and nothing wrong is offered. */
private fun toggleOf(value: Boolean?): MenuToggle = when (value) {
    null -> MenuToggle.FAILED
    true -> MenuToggle.ON
    false -> MenuToggle.OFF
}

private fun menuIcon(action: MenuAction, watched: Boolean, watchlist: MenuToggle, favourite: MenuToggle): ImageVector = when (action) {
    MenuAction.PLAY, MenuAction.PLAY_NEXT -> Icons.Rounded.PlayArrow
    MenuAction.DETAILS -> Icons.Rounded.Info
    MenuAction.PLAY_FROM_START -> Icons.Rounded.Replay
    MenuAction.SHUFFLE -> Icons.Rounded.Shuffle
    MenuAction.PLAY_FROM -> Icons.Rounded.Dns
    MenuAction.GO_TO_SHOW -> Icons.Rounded.Tv
    MenuAction.WATCHED -> if (watched) Icons.Rounded.RadioButtonUnchecked else Icons.Rounded.CheckCircle
    MenuAction.WATCHLIST -> if (watchlist == MenuToggle.ON) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd
    MenuAction.FAVOURITE -> if (favourite == MenuToggle.ON) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
    MenuAction.REMOVE_CONTINUE -> Icons.Rounded.RemoveCircleOutline
    MenuAction.WATCH_ON -> Icons.AutoMirrored.Rounded.OpenInNew
}

internal fun rowActionIcon(action: RowAction): ImageVector = when (action) {
    RowAction.MOVE -> Icons.Rounded.SwapVert
    RowAction.HIDE -> Icons.Rounded.VisibilityOff
    RowAction.EDIT_LIST -> Icons.Rounded.Edit
}

/** Under Resume on a Continue watching card: the one place the remote's play button is taught. */
internal const val PLAY_KEY_HINT = "Or press play on the remote"
