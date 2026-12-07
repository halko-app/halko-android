// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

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
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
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
import androidx.compose.ui.Alignment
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
import tv.halko.app.data.MediaActions
import tv.halko.app.ui.home.HomeRowContext
import tv.halko.app.ui.home.RowAction
import tv.halko.app.ui.theme.ListItem
import kotlinx.coroutines.launch

/** Opens the hold-OK menu for a title. Provided once by the TV shell; cards reach it through [LocalMediaMenu]. */
@Stable
class MediaMenuController {
    internal var target by mutableStateOf<Target?>(null)

    /**
     * [continueRow]: the card is in Continue Watching, so the menu can take it off the row.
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

/** [hint]: a quieter second line, such as another way to do the same thing. */
private data class MenuEntry(val label: String, val icon: ImageVector, val hint: String? = null, val run: suspend () -> Unit)

/**
 * The hold-OK menu over any poster, episode or Continue Watching card: play or details, go to the show, mark
 * watched, add to or remove from the watchlist and favourites, and take it off Continue Watching.
 */
@Composable
fun TvMediaMenuHost(
    controller: MediaMenuController,
    actions: MediaActions,
    onOpenItem: (MediaRef) -> Unit,
    onPlay: (MediaRef) -> Unit,
    onRowAction: (HomeRowContext, RowAction) -> Unit = { _, _ -> },
) {
    val target = controller.target ?: return
    val item = target.item
    val scope = rememberCoroutineScope()
    var watchlist by remember(target) { mutableStateOf<Boolean?>(null) }
    var watchlistLoaded by remember(target) { mutableStateOf(false) }
    var favourite by remember(target) { mutableStateOf<Boolean?>(null) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    LaunchedEffect(target) {
        coroutineScope {
            launch { favourite = actions.isFavourite(item) }
            watchlist = actions.inWatchlist(item)
        }
        watchlistLoaded = true
    }
    fun close() {
        controller.target = null
    }

    val entries = buildList {
        if (target.okResumes) {
            // OK on the card resumes already; the menu leads with what OK no longer does.
            add(MenuEntry("Details", Icons.Rounded.Info) { onOpenItem(item.ref) })
        } else if (item.type == MediaType.MOVIE || item.type == MediaType.EPISODE) {
            val resume = item.watchState.positionMs > 0 && !item.watchState.watched
            add(
                MenuEntry(
                    if (resume) "Resume" else "Play",
                    Icons.Rounded.PlayArrow,
                    hint = PLAY_KEY_HINT.takeIf { target.continueRow },
                ) { onPlay(item.ref) },
            )
        }
        item.showRef?.let { show -> add(MenuEntry("Go to show", Icons.Rounded.Tv) { onOpenItem(show) }) }
        if (actions.canMarkWatched(item)) {
            val watched = item.watchState.watched
            add(
                MenuEntry(if (watched) "Mark as unwatched" else "Mark as watched", if (watched) Icons.Rounded.RadioButtonUnchecked else Icons.Rounded.CheckCircle) {
                    actions.setWatched(item, !watched)
                },
            )
        }
        watchlist?.let { on ->
            add(
                MenuEntry(if (on) "Remove from watchlist" else "Add to watchlist", if (on) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd) {
                    actions.setInWatchlist(item, !on)
                },
            )
        }
        favourite?.let { on ->
            add(
                MenuEntry(if (on) "Remove from favourites" else "Add to favourites", if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
                    actions.setFavourite(item, !on)
                },
            )
        }
        if (target.continueRow && actions.canHideFromContinue(item)) {
            add(MenuEntry("Remove from Continue Watching", Icons.Rounded.RemoveCircleOutline) { actions.hideFromContinue(item) })
        }
    }

    val first = remember(target) { FocusRequester() }
    val openingPress = remember(target) { OpeningPressGuard() }
    androidx.compose.ui.window.Dialog(onDismissRequest = ::close) {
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
                    item.showTitle?.takeIf { item.type == MediaType.EPISODE }?.let { "$it · ${item.title}" } ?: item.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, bottom = 12.dp),
                )
                // The title's actions and its row's can add up to more than the screen is tall: scroll, and focus follows.
                Column(
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    entries.forEachIndexed { i, entry ->
                        ListItem(
                            selected = false,
                            onClick = {
                                scope.launch {
                                    try {
                                        entry.run()
                                        close()
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        error = e.message ?: "That didn't work. Try again."
                                    }
                                }
                            },
                            leadingContent = { Icon(entry.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                            headlineContent = { Text(entry.label) },
                            supportingContent = entry.hint?.let { hint -> { Text(hint) } },
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                    target.row?.let { row ->
                        androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Text(
                            HomeRowContext.MENU_HEADING,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
                        )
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
                    if (!watchlistLoaded && (item.type == MediaType.MOVIE || item.type == MediaType.SHOW)) {
                        Row(Modifier.padding(start = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Checking the watchlist…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                error?.let {
                    Spacer(Modifier.width(0.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 8.dp, top = 10.dp))
                }
            }
        }
    }
    LaunchedEffect(target) { runCatching { first.requestFocus() } }
}

internal fun rowActionIcon(action: RowAction): ImageVector = when (action) {
    RowAction.MOVE -> Icons.Rounded.SwapVert
    RowAction.HIDE -> Icons.Rounded.VisibilityOff
    RowAction.EDIT_LIST -> Icons.Rounded.Edit
}

/** Under Resume on a Continue watching card: the one place the remote's play button is taught. */
internal const val PLAY_KEY_HINT = "Or press play on the remote"
