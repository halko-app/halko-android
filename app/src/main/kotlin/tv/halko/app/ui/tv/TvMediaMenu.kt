// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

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
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import tv.halko.app.data.MediaActions
import tv.halko.app.ui.common.MenuAction
import tv.halko.app.ui.common.MediaMenuHandlers
import tv.halko.app.ui.common.menuIcon
import tv.halko.app.ui.common.rememberMediaMenuModel
import tv.halko.app.ui.common.playFromEntries
import tv.halko.app.ui.detail.formatTimestamp
import tv.halko.app.ui.home.HomeRowContext
import tv.halko.app.ui.home.RowAction
import tv.halko.app.ui.theme.ListItem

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
    val menu = rememberMediaMenuModel(
        key = target,
        item = item,
        continueRow = target.continueRow,
        okResumes = target.okResumes,
        actions = actions,
        handlers = MediaMenuHandlers(onOpenItem, onPlay, copiesOf, servicesOf, onWatchOn),
        close = { controller.target = null },
    )
    fun close() {
        controller.target = null
    }
    val choices = menu.choices
    val copies = menu.copies
    val services = menu.services
    val pickingCopy = menu.pickingCopy

    if (!menu.ready) return
    val first = remember(target) { FocusRequester() }
    val playFrom = remember(target) { FocusRequester() }
    TvMenuDialog(
        target = target,
        heading = item.showTitle?.takeIf { item.type == MediaType.EPISODE }?.let { "$it · ${item.title}" } ?: item.title,
        subheading = if (pickingCopy) "Play from" else null,
        footer = if (pickingCopy && services.isNotEmpty()) tv.halko.app.ui.about.Notices.JUSTWATCH_SHORT else null,
        error = menu.error,
        onDismiss = { menu.back() },
    ) {
        if (pickingCopy) {
            // Keyed by copy: re-reads can re-sort the list, and focus must stay on the copy it was on.
            playFromEntries(copies, serverName).forEachIndexed { i, (copy, name, chips) ->
              androidx.compose.runtime.key(copy.ref) {
                ListItem(
                    selected = false,
                    onClick = { menu.playCopy(copy) },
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
                        onClick = { menu.watchOn(option) },
                        modifier = if (i == 0 && copies.isEmpty()) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        } else {
            choices.forEachIndexed { i, choice ->
                ListItem(
                    selected = false,
                    enabled = !choice.waiting,
                    onClick = { menu.choose(choice) },
                    leadingContent = { Icon(menuIcon(choice.action, item.watchState.watched, menu.watchlist, menu.favourite), contentDescription = null, modifier = Modifier.size(22.dp)) },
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
        focusSoon(if (!pickingCopy && menu.backFromCopies) playFrom else first)
        if (!pickingCopy) menu.backFromCopies = false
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
                    // Takes what the heading and the lines under it leave, so neither is pushed off a full menu.
                    Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(vertical = tv.halko.app.ui.theme.Spacing.s),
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

/** The dialog's entries may be attached a frame or two after they are composed: try for a few frames. True once one took it. */
internal suspend fun focusSoon(requester: FocusRequester): Boolean {
    repeat(4) {
        if (runCatching { requester.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)) return true
        androidx.compose.runtime.withFrameNanos { }
    }
    return false
}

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

internal fun rowActionIcon(action: RowAction): ImageVector = when (action) {
    RowAction.MOVE -> Icons.Rounded.SwapVert
    RowAction.HIDE -> Icons.Rounded.VisibilityOff
    RowAction.EDIT_LIST -> Icons.Rounded.Edit
}

/** Under Resume on a Continue watching card: the one place the remote's play button is taught. */
internal const val PLAY_KEY_HINT = "Or press play on the remote"
